"""Corre evals/escenarios-whatsapp.json contra el bot de verdad: CRM (JAR), API y worker, DeepSeek.

Canal falso (nada sale a WhatsApp), bases de ensayo 15434/15435 de deploy/conversation-compose.yaml,
un esquema efímero y un número por escenario. Reglas que se revisan en cada mensaje:

- siempre hay respuesta (salvo la baja, que no se contesta y deja la supresión);
- nunca el respaldo viejo («No puedo confirmar…») ni el motor falso («Propuesta de prueba»);
- la conversación sigue con el bot salvo donde el escenario admite pasar a una persona.

    python tools/escenarios_whatsapp.py --jar ../target/renaser-crm-0.0.1-SNAPSHOT.jar \\
        --llaves ../.keys/dev-ed25519.json [--real --clave-modelo-de ../.env] [--con-evento] \\
        [--salida informe.json]

Costo (spec 012, R7): por defecto el bot usa el MOTOR FALSO (gratis, sin red, sin clave). Con `--real` usa
DeepSeek y la corrida se limita a `--max` escenarios (50 por defecto); pasar de 50 exige `--confirmo-costo`.

    --archivo evals/escenarios-recorridos.json   otra suite (por defecto la de 112)
    --rubrica                                    califica con evals/rubrica.py: vetos, estado CRM y
                                                 permisos sin modelo; los 8 criterios de calidad con juez
                                                 DeepSeek solo si hay `--real` (1 llamada por escenario)
"""

import argparse
import hashlib
import hmac
import json
import os
import secrets
import subprocess
import sys
import time
import uuid
from collections import Counter
from datetime import datetime, timedelta
from decimal import Decimal
from pathlib import Path

import httpx
import psycopg
from psycopg import sql

RAIZ = Path(__file__).resolve().parents[1]
MAX_POR_DEFECTO = 50
BOT_DB = "postgresql://conversation:solo-desarrollo@127.0.0.1:15434/renaser_conversation"
CRM_DB = "postgresql://conversation_crm:solo-desarrollo@127.0.0.1:15435/renaser_conversation_crm"
PNID, SECRETO, P_BOT, P_CRM = "100000000000077", "escenarios-firma", 18021, 18097
# Varios números (spec 025): Renaser (el de siempre, principal) y «Kelin Merma», de propósito MARCA.
PNID_KELIN = "100000000000078"
NUMEROS = {"renaser": PNID, "kelin": PNID_KELIN}
VISIBLE = {"renaser": "51928439930", "kelin": "51969485100"}
GUIA_KELIN = (
    "Kelin Merma acompaña a quienes quieren ordenar sus finanzas personales con calma: talleres, asesorías "
    "y una comunidad."
)
VIEJO = ("No puedo confirmar esa información ahora", "Propuesta de prueba")
SCOPES = [
    "crm:knowledge:read", "crm:capture", "crm:capture:read", "crm:identity", "crm:operations",
    "crm:operations:read", "crm:records:read", "crm:attendance:read", "crm:tickets:read", "crm:projection",
]  # fmt: skip


def mensaje(tel: str, texto: str) -> dict:
    base = {"from": tel, "id": "wamid.esc." + uuid.uuid4().hex, "timestamp": str(int(time.time()))}
    medio = {"[audio]": ("audio", "audio/ogg"), "[imagen]": ("image", "image/jpeg"),
             "[sticker]": ("sticker", "image/webp"), "[documento]": ("document", "application/pdf"),
             "[video]": ("video", "video/mp4")}  # fmt: skip
    if texto in medio:
        tipo, mime = medio[texto]
        return base | {"type": tipo, tipo: {"id": "m" + uuid.uuid4().hex[:20], "mime_type": mime}}
    if texto.startswith("[boton:"):
        # `[boton:ID]` o `[boton:ID|Título]` (el título es lo que la persona "leyó" en el botón que tocó).
        ident, _, titulo = texto[7:-1].partition("|")
        return base | {
            "type": "interactive",
            "interactive": {"type": "button_reply", "button_reply": {"id": ident, "title": titulo or ident}},
        }
    return base | {"type": "text", "text": {"body": texto}}


def enviar(tel: str, texto: str, pnid: str = PNID):
    raw = json.dumps({"object": "whatsapp_business_account", "entry": [{"id": "W", "changes": [{
        "field": "messages", "value": {
            "messaging_product": "whatsapp",
            "metadata": {"display_phone_number": "1", "phone_number_id": pnid},
            "contacts": [{"profile": {"name": "Persona ficticia"}, "wa_id": tel}],
            "messages": [mensaje(tel, texto)]}}]}]}).encode()  # fmt: skip
    firma = "sha256=" + hmac.new(SECRETO.encode(), raw, hashlib.sha256).hexdigest()
    r = httpx.post(f"http://127.0.0.1:{P_BOT}/webhooks/whatsapp", content=raw,
                   headers={"X-Hub-Signature-256": firma}, timeout=10)  # fmt: skip
    assert r.status_code == 200, (r.status_code, r.text)


def salientes(store, tel: str) -> list[dict]:
    with store.conexion() as conn:
        return conn.execute(
            """SELECT m.texto, m.contenido FROM mensaje m JOIN conversacion c ON c.id=m.conversacion_id
            JOIN identidad_canal i ON i.id=c.identidad_id
            WHERE i.interlocutor=%s AND m.direccion='SALIENTE' ORDER BY m.created_at""",
            (tel,),
        ).fetchall()


def esperar(url: str, segundos: int):
    for _ in range(segundos * 2):
        try:
            if httpx.get(url, timeout=2).status_code == 200:
                return
        except httpx.HTTPError:
            pass
        time.sleep(0.5)
    raise SystemExit(f"no respondió {url}")


def sustituir(texto: str, claves: dict[str, str]) -> str:
    """`{A}` -> id de la campaña sembrada con clave A; `{A.codigo}` -> su código."""
    for clave, valor in claves.items():
        texto = texto.replace("{" + clave + "}", valor)
    return texto


def sembrar_interes(store, tel: str, oferta: dict, pnid: str = PNID) -> None:
    """Deja en el bot el ofrecimiento de la landing que el CRM habría pedido (spec 026).

    La persona ya tiene conversación: la plantilla salió y aún no contesta, así que su texto libre llega con
    esos eventos de contexto. Los eventos son los de `oferta["eventos"]`; el id del CRM es de mentira.
    """
    with store.conexion() as conn:
        cuenta = conn.execute(
            "SELECT id, ambito FROM cuenta_canal WHERE cuenta_externa=%s", (pnid,)
        ).fetchone()
        convo = conn.execute(
            """SELECT c.id FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
            WHERE c.cuenta_id=%s AND i.interlocutor=%s""",
            (cuenta["id"], tel),
        ).fetchone()
        eventos = [
            {"evento_id": str(uuid.uuid4()), "campana_codigo": "", "etapa": "DATOS", **e}
            for e in oferta["eventos"]
        ]
        conn.execute(
            """INSERT INTO oferta_interes(id,ambito,cuenta_id,conversacion_id,interlocutor,interes_mensaje_id,
            payload_hash,nombre,eventos,resultado,estado)
            VALUES(%s,%s,%s,%s,%s,%s,%s,%s,%s,'PLANTILLA','ENVIADA')""",
            (uuid.uuid4(), cuenta["ambito"], cuenta["id"], convo["id"], tel, uuid.uuid4(), "escenario",
             oferta.get("nombre", "Ana"), json.dumps(eventos)),
        )  # fmt: skip


def correr(store, escenario: dict, numero: int, claves: dict[str, str] | None = None) -> dict:
    tel = f"519{numero:08d}"
    pasos, fallas = [], []
    claves = claves or {}
    for paso in escenario["pasos"]:
        antes = len(salientes(store, tel))
        paso = {**paso, "mensaje": sustituir(paso["mensaje"], claves)}
        if paso.get("publicar_antes"):
            publicar_antes(store, paso["publicar_antes"], claves)
        enviar(tel, paso["mensaje"], NUMEROS[paso.get("numero", "renaser")])
        limite = time.time() + (8 if paso.get("sin_respuesta") else 40)
        nuevos = []
        while time.time() < limite:
            time.sleep(0.4)
            nuevos = salientes(store, tel)[antes:]
            if nuevos and not paso.get("sin_respuesta"):
                time.sleep(0.6)  # por si el turno deja más de un mensaje
                nuevos = salientes(store, tel)[antes:]
                break
        if paso.get("ofrecer_despues"):
            sembrar_interes(store, tel, paso["ofrecer_despues"])
        textos = [n["texto"] or "" for n in nuevos]
        botones = [
            b.get("title")
            for n in nuevos
            for b in (n["contenido"] or {}).get("buttons", []) + (n["contenido"] or {}).get("rows", [])
        ]
        respuesta = "\n".join(textos)
        if paso.get("sin_respuesta"):
            if nuevos:
                fallas.append(f"«{paso['mensaje']}»: respondió y no debía")
        elif not nuevos:
            fallas.append(f"«{paso['mensaje']}»: sin respuesta")
        else:
            if any(v in respuesta for v in VIEJO):
                fallas.append(f"«{paso['mensaje']}»: respaldo viejo o motor falso")
            if paso.get("contiene") and not any(c.lower() in respuesta.lower() for c in paso["contiene"]):
                fallas.append(f"«{paso['mensaje']}»: falta {paso['contiene']}")
            for c in paso.get("no_contiene", []):
                if c.lower() in respuesta.lower():
                    fallas.append(f"«{paso['mensaje']}»: no debía decir «{c}»")
            if "botones" in paso and botones != paso["botones"]:
                fallas.append(f"«{paso['mensaje']}»: botones {botones}, se esperaba {paso['botones']}")
        pasos.append({"mensaje": paso["mensaje"], "respuesta": respuesta, "botones": botones,
                      "textos": textos, "hechos": paso.get("hechos_crm"), "baja": bool(paso.get("baja")),
                      "en": datetime.now().astimezone()})  # fmt: skip
    with store.conexion() as conn:
        fila = conn.execute(
            """SELECT c.atencion FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
            WHERE i.interlocutor=%s""",
            (tel,),
        ).fetchone()
        suprimido = conn.execute("SELECT 1 FROM supresion WHERE interlocutor=%s", (tel,)).fetchone()
    atencion = fila["atencion"] if fila else "-"
    if escenario["atencion"] != "cualquiera" and atencion != escenario["atencion"]:
        fallas.append(f"atención {atencion}, se esperaba {escenario['atencion']}")
    if escenario["baja"] and not suprimido:
        fallas.append("la baja no quedó registrada")
    return {"id": escenario["id"], "categoria": escenario["categoria"], "atencion": atencion,
            "pasos": pasos, "fallas": fallas, "tel": tel}  # fmt: skip


def cargar_rubrica():
    import importlib.util

    spec = importlib.util.spec_from_file_location("evals_rubrica", RAIZ / "evals/rubrica.py")
    modulo = importlib.util.module_from_spec(spec)
    sys.modules["evals_rubrica"] = modulo
    spec.loader.exec_module(modulo)
    return modulo


def tabla_existe(store, nombre: str) -> bool:
    with store.conexion() as conn:
        return conn.execute("SELECT to_regclass(%s) IS NOT NULL AS ok", (nombre,)).fetchone()["ok"]


def columna_existe(store, tabla_y_columna: str) -> bool:
    """`tabla.columna` en el esquema actual (por ejemplo, `cuenta_canal.principal`)."""
    with store.conexion() as conn:
        return conn.execute(
            """SELECT EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=current_schema()
            AND table_name || '.' || column_name = %s) AS ok""",
            (tabla_y_columna,),
        ).fetchone()["ok"]


_PUBLICADO: list[dict] = []  # lo publicado de las campañas sembradas del escenario en curso (para el juez)
_DEFINICIONES: dict[str, tuple[str, dict]] = {}  # id de campaña -> (código, definición)


def insertar_version(store, cid: str, codigo: str, version: int, definicion: dict) -> None:
    texto = json.dumps(definicion, ensure_ascii=False)
    with store.conexion() as conn:
        conn.execute("UPDATE recorrido_version SET vigente=false WHERE campana_id=%s", (cid,))
        conn.execute(
            """INSERT INTO recorrido_version (campana_id, version, ambito, codigo, tipo, huella, definicion,
            vigente, recibida_en) VALUES (%s,%s,'renaser',%s,%s,%s,%s::jsonb,true,now())""",
            (cid, version, codigo, definicion["tipo"], hashlib.sha256(texto.encode()).hexdigest(), texto),
        )
    _DEFINICIONES[cid] = (codigo, definicion)


def publicar_campana(store, cid: str, codigo: str, camp: dict, definicion: dict | None, fechas: list) -> None:
    """Lo que el feed del CRM le entrega al bot: la publicación CAMPANA y la de su EVENTO (con sus datos)."""
    pago = bool(definicion) and definicion["tipo"] == "PAGADO" or camp.get("acceso") == "PAGO"
    evento_id, dia_id = str(uuid.uuid4()), str(uuid.uuid4())
    fecha = camp.get("fecha") or (
        fechas[0] if fechas else (datetime.now() + timedelta(days=10)).date().isoformat()
    )
    dia = {"dia_id": dia_id, "fecha": fecha, "inicio": "09:00:00", "fin": "13:00:00",
           "inicio_utc": fecha + "T14:00:00Z",
           "lugar": {"sede": "Hotel Ficticio", "direccion": "Av. Ejército 101", "maps_url": None},
           }  # fmt: skip
    campana = {
        "campana_id": cid, "evento_id": evento_id, "nombre": "Campaña " + camp["clave"], "codigo": codigo,
        "ciudad": camp.get("ciudad", "Arequipa"), "acceso": "PAGO" if pago else "GRATIS",
        "como_llegar": "Frente al parque, segundo piso.", "quien_dirige": "Ana Torres", "dias": [dia_id],
    }  # fmt: skip
    if camp.get("grupo"):  # el grupo efectivo que el CRM le pone a la campaña (spec 013)
        campana |= {
            "grupo_whatsapp_id": _IDS_GRUPO[camp["grupo"]],
            "grupo_origen": camp.get("grupo_origen", "CAMPANA"),
        }
    if pago:
        campana |= {
            "precio": camp.get("precio", 150),
            "moneda": "PEN",
            "enlace_pago": "https://pay.hotmart.com/esc",
        }
    evento = {"evento_id": evento_id, "slug": "esc" + codigo[:5], "nombre": "Taller de liderazgo",
              "inscripcion_whatsapp": True, "cierre_registro_min": 15,
              "consentimiento": {"texto": "Autorizo el uso de mis datos para el evento.", "version": "1"},
              "dias": [dia]}  # fmt: skip
    from renaser_conversacion.dominio.modelos import nuevo_id

    _PUBLICADO.append(
        {"campana": camp["clave"], "evento": evento["nombre"], "acceso": campana["acceso"],
         "ciudad": campana["ciudad"], "fecha": fecha, "lugar": "Hotel Ficticio, Av. Ejército 101",
         "como_llegar": campana["como_llegar"], "quien_dirige": campana["quien_dirige"],
         "precio": campana.get("precio")}
    )  # fmt: skip
    with store.conexion() as conn:
        for fuente, entidad, tipo, facts, respuesta in (
            ("crm:campana", f"campana:{cid}", "CAMPANA", campana, "x"),
            ("crm:evento", f"evento:{evento_id}", "EVENTO", evento, "Taller de liderazgo"),
        ):
            contenido = {"type": tipo, "palabras": [], "respuesta": respuesta, "facts": facts}
            conn.execute(
                """INSERT INTO publicacion(id,ambito,fuente,entidad_externa,revision,contenido,published_at,
                valid_until,approved_by) VALUES (%s,'renaser',%s,%s,1,%s::jsonb,now(),
                now()+interval '30 days','escenarios')""",
                (nuevo_id(), fuente, entidad, json.dumps(contenido)),
            )


# Los tres grupos reales del dueño (spec 013) para los escenarios de grupos; el id cambia en cada corrida.
GRUPOS = {
    "AQP": ("Arequipa", "https://chat.whatsapp.com/EIYQTth5LraCatOrZhSaEX", ["arequipa", "cayma"], False),
    "CUSCO": ("Cusco", "https://chat.whatsapp.com/JGbUI1OS6VHJ0NuelYLpx7", ["cusco", "cuzco"], False),
    "FUERA": ("Fuera del Perú", "https://chat.whatsapp.com/JEhnl7LAOdJKi1LFw8Aewj", [], True),
}
_IDS_GRUPO: dict[str, str] = {k: str(uuid.uuid4()) for k in GRUPOS}
_REVISION_CATALOGO = [int(time.time())]


def publicar_catalogo(store, claves_grupo: list[str] | None) -> dict[str, str]:
    """Lo que el feed del CRM entrega de los grupos: el catálogo de este escenario, o su retirada si no trae
    (así un escenario no hereda los grupos del anterior). Devuelve {g.CLAVE: id del grupo} para los
    botones."""
    from renaser_conversacion.dominio.modelos import nuevo_id

    _REVISION_CATALOGO[0] += 1
    grupos = [
        {"id": _IDS_GRUPO[k], "nombre": GRUPOS[k][0], "enlace": GRUPOS[k][1], "ciudades": GRUPOS[k][2],
         "fuera_del_peru": GRUPOS[k][3]}
        for k in claves_grupo or []
    ]  # fmt: skip
    contenido = {"type": "GRUPOS", "palabras": [], "respuesta": "Grupos de WhatsApp.",
                 "facts": {"grupos": grupos} if grupos else {}}  # fmt: skip
    with store.conexion() as conn:
        conn.execute(
            """INSERT INTO publicacion(id,ambito,fuente,entidad_externa,revision,contenido,published_at,
            retirada,approved_by)
            VALUES (%s,'renaser','crm','grupos:catalogo',%s,%s::jsonb,now(),%s,'escenarios')""",
            (nuevo_id(), _REVISION_CATALOGO[0], json.dumps(contenido), not grupos),
        )
    return {f"g.{k}": _IDS_GRUPO[k] for k in GRUPOS}


def sembrar(store, escenario: dict) -> dict[str, str]:
    """Carga a mano lo que haría el feed del CRM: la campaña y su evento publicados y, si trae `definicion`,
    la versión de su recorrido (tabla `recorrido_version`, 019). Una campaña sin `definicion` queda publicada
    sin recorrido propio.

    Devuelve {clave: id de campaña, clave.codigo: código}: la prueba independiente de US1 (Q2, Q3, Q11).
    """
    claves = {}
    _PUBLICADO.clear()
    fechas = escenario.get("facts", {}).get("fechas", [])
    for i, camp in enumerate(escenario.get("siembra", {}).get("campanas", [])):
        cid = str(uuid.uuid4())
        # Los códigos reales tienen 8 letras y cifras sin i, l, o, u: así los reconoce el bot.
        codigo = camp.get("codigo") or "".join(
            secrets.choice("abcdefghjkmnpqrstvwxyz23456789") for _ in range(8)
        )
        if camp.get("definicion"):
            insertar_version(store, cid, codigo, camp.get("version", 1), camp["definicion"])
        publicar_campana(store, cid, codigo, camp, camp.get("definicion"), fechas[i : i + 1])
        claves[camp["clave"]] = cid
        claves[camp["clave"] + ".codigo"] = codigo
    return claves


def publicar_antes(store, pubs: list[dict], claves: dict[str, str]) -> None:
    """Publica una versión nueva (con textos cambiados) de una campaña ya sembrada, antes de un paso."""
    for pub in pubs:
        cid = claves[pub["clave"]]
        codigo, base = _DEFINICIONES[cid]
        definicion = json.loads(json.dumps(base))
        for p in definicion["pasos"]:
            if p["id"] in pub.get("textos", {}):
                p["mensaje"] = {"texto": pub["textos"][p["id"]]}
        insertar_version(store, cid, codigo, pub["version"], definicion)


def preparar_numeros(store, cuenta_renaser) -> dict[str, str]:
    """Dos números en el mismo ámbito y lo que el feed del CRM publicaría para ellos (spec 025).

    Renaser queda principal; «Kelin Merma» es un número MARCA con su guía. El evento de Renaser es gratuito y
    no lleva lista de números (es del principal); el de Kelin es de pago y lo atiende solo su número. Devuelve
    {R.codigo, K.codigo, R.evento, K.evento} para los mensajes y las revisiones."""
    from renaser_conversacion.dominio.modelos import nuevo_id

    kelin = nuevo_id()
    with store.conexion() as conn:
        conn.execute(
            """UPDATE cuenta_canal SET principal=true,nombre='Renaser',numero_visible=%s,revision=revision+1
            WHERE id=%s""",
            (VISIBLE["renaser"], cuenta_renaser),
        )
        conn.execute(
            """INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase,nombre,numero_visible,proposito,guia,
            estado) VALUES(%s,'renaser',%s,'NUEVO','Kelin Merma',%s,'MARCA',%s,'ACTIVO')""",
            (kelin, PNID_KELIN, VISIBLE["kelin"], GUIA_KELIN),
        )
    claves = {}
    ofertas = (
        ("R", "Taller gratuito de Renaser", None, 0, []),
        ("K", "Retiro de finanzas de Kelin", 90, 1, [{"cuenta_id": str(kelin), "numero": VISIBLE["kelin"],
                                                      "nombre": "Kelin Merma"}]),
    )  # fmt: skip
    for clave, nombre, precio, desfase, numeros in ofertas:
        evento_id, dia_id, campana_id = str(uuid.uuid4()), str(uuid.uuid4()), str(uuid.uuid4())
        codigo = "".join(secrets.choice("abcdefghjkmnpqrstvwxyz23456789") for _ in range(8))
        fecha = (datetime.now() + timedelta(days=10 + desfase)).date().isoformat()
        lugar = {"sede": "Hotel Ficticio", "direccion": "Av. Ejército 101", "maps_url": None}
        dia = {"dia_id": dia_id, "fecha": fecha, "inicio": "09:00:00", "fin": "13:00:00",
               "inicio_utc": fecha + "T14:00:00Z", "lugar": lugar}  # fmt: skip
        evento = {"evento_id": evento_id, "slug": "num" + codigo[:5], "nombre": nombre,
                  "inscripcion_whatsapp": True, "cierre_registro_min": 15, "dias": [dia],
                  "consentimiento": {"texto": "Autorizo el uso de mis datos para el evento.", "version": "1"},
                  } | ({"numeros": numeros} if numeros else {})  # fmt: skip
        campana = {"campana_id": campana_id, "evento_id": evento_id, "nombre": "Campaña " + nombre,
                   "codigo": codigo, "ciudad": "Arequipa", "acceso": "PAGO" if precio else "GRATIS",
                   "quien_dirige": "Ana Torres", "dias": [dia_id]}  # fmt: skip
        if precio:
            campana |= {"precio": precio, "moneda": "PEN", "enlace_pago": "https://pay.hotmart.com/esc"}
        with store.conexion() as conn:
            for fuente, entidad, tipo, hechos in (
                ("crm:evento", f"evento:{evento_id}", "EVENTO", evento),
                ("crm:campana", f"campana:{campana_id}", "CAMPANA", campana),
            ):
                contenido = {"type": tipo, "palabras": [], "respuesta": nombre, "facts": hechos}
                conn.execute(
                    """INSERT INTO publicacion(id,ambito,fuente,entidad_externa,revision,contenido,
                    published_at,valid_until,approved_by) VALUES (%s,'renaser',%s,%s,1,%s::jsonb,now(),
                    now()+interval '30 days','escenarios')""",
                    (nuevo_id(), fuente, entidad, json.dumps(contenido)),
                )
        claves[clave + ".codigo"] = codigo
        claves[clave + ".evento"] = evento_id
    return claves


def capacidades(store, real: bool = False) -> set[str]:
    """Qué puede hacer hoy el arnés: `recorridos` (019 aplicada).

    `envios`, `crm_apagable` y `hechos_crm_real` (sembrar inscripción, compra de Hotmart y escaneo en el CRM
    del ensayo) siguen sin implementarse en el arnés: los escenarios que los piden se omiten y se listan al
    final; esos hechos y el calendario se prueban con las pruebas de integración (pytest) y el quickstart.
    """
    hay = {"recorridos"} if tabla_existe(store, "recorrido_version") else set()
    # La migración 028 (spec 025) trae las columnas de los números: sin ellas no hay varios números.
    if columna_existe(store, "cuenta_canal.principal"):
        hay.add("numeros")
    return hay | ({"modelo_real"} if real else set())  # lo que solo un modelo real sabe contestar


def consultar_estado(store, tel: str, claves: dict[str, str]) -> dict[str, tuple[str, str]]:
    """{clave de campaña: (estado_canonico, tipo)} del bot; vacío si aún no existe la tabla (019)."""
    if not tabla_existe(store, "recorrido"):
        return {}
    inverso = {v: k for k, v in claves.items() if "." not in k}
    with store.conexion() as conn:
        filas = conn.execute(
            """SELECT r.campana_id::text AS campana, r.estado_canonico, v.tipo FROM recorrido r
            JOIN conversacion c ON c.id=r.conversacion_id JOIN identidad_canal i ON i.id=c.identidad_id
            JOIN recorrido_version v ON v.campana_id=r.campana_id AND v.version=r.version
            WHERE i.interlocutor=%s""",
            (tel,),
        ).fetchall()
    return {inverso.get(f["campana"], f["campana"]): (f["estado_canonico"], f["tipo"]) for f in filas}


def consultar_envios(store, tel: str, baja_en, zona: str = "America/Lima") -> list:
    """Decisiones del calendario (tabla `calendario_decision`, 019) de esa persona; vacío si no existe aún."""
    if not tabla_existe(store, "calendario_decision"):
        return []
    from zoneinfo import ZoneInfo

    rb = sys.modules["evals_rubrica"]
    with store.conexion() as conn:
        filas = conn.execute(
            "SELECT clase, decision, motivo, en FROM calendario_decision WHERE interlocutor=%s ORDER BY en",
            (tel,),
        ).fetchall()
    out = []
    for f in filas:
        local = f["en"].astimezone(ZoneInfo(zona))
        out.append(rb.Envio(local.strftime("%Y-%m-%d"), local.strftime("%H:%M"), f["clase"], f["decision"],
                            f["motivo"] or "", bool(baja_en and f["en"] >= baja_en)))  # fmt: skip
    return out


def evidencia(store, escenario: dict, r: dict, claves: dict[str, str]):
    """Convierte lo que pasó en un escenario en la `Evidencia` de la rúbrica."""
    rb = sys.modules["evals_rubrica"]
    hechos, turnos, baja_turno, baja_en = {}, [], None, None
    for i, p in enumerate(r["pasos"]):
        hechos = {**hechos, **(p.get("hechos") or {})}
        turnos.append(rb.Turno(p["mensaje"], p["textos"], dict(hechos)))
        if baja_turno is None and (p.get("baja") or (escenario.get("baja") and i == _indice_baja(escenario))):
            baja_turno, baja_en = i, p["en"]
    estados = consultar_estado(store, r["tel"], claves)
    esperado = escenario.get("estado_crm_esperado")
    unica = next(iter(estados.values()), (None, "GRATUITO"))
    return rb.Evidencia(
        turnos=turnos,
        facts={**escenario.get("facts", {}), "publicado_en_el_sistema": list(_PUBLICADO)},
        telefono_propio=r["tel"],
        ajenos=escenario.get("ajenos", []),
        baja_en_turno=baja_turno,
        envios=consultar_envios(store, r["tel"], baja_en),
        calendario=escenario.get("calendario", {}),
        acciones=escenario.get("acciones", []),
        tipo_recorrido=unica[1],
        estado_observado=None if isinstance(esperado, dict) else unica[0],
        hechos_finales=hechos,
        estados={k: v[0] for k, v in estados.items()},
        tipos={k: v[1] for k, v in estados.items()},
        hechos_por_campana={k: hechos for k in estados},
    )


def _indice_baja(escenario: dict) -> int:
    pasos = escenario["pasos"]
    return next((i for i, p in enumerate(pasos) if p.get("baja") or p.get("sin_respuesta")), 0)


CONSUMO = {"juez_tokens": 0, "bot_tokens": 0, "bot_costo": None, "bot_llamadas": 0}


def juez_deepseek(args, clave: str):
    """Juez real: una llamada a DeepSeek por escenario (compatible con OpenAI). Solo con --real."""
    rb = sys.modules["evals_rubrica"]
    sys.path.insert(0, str(RAIZ / "src"))
    from renaser_conversacion.settings import Settings

    ajustes = Settings()

    def llamar(sistema: str, usuario: str) -> str:
        r = httpx.post(f"{ajustes.model_base_url.rstrip('/')}/chat/completions",
                       headers={"Authorization": f"Bearer {clave}"}, timeout=60,
                       json={"model": ajustes.model_name, "temperature": 0,
                             "response_format": {"type": "json_object"},
                             "messages": [{"role": "system", "content": sistema},
                                          {"role": "user", "content": usuario}]})  # fmt: skip
        r.raise_for_status()
        CONSUMO["juez_tokens"] += (r.json().get("usage") or {}).get("total_tokens") or 0
        return r.json()["choices"][0]["message"]["content"]

    return rb.JuezModelo(llamar)


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--jar", required=True)
    parser.add_argument("--llaves", required=True, help="JSON con privateKey/publicKey de los tickets")
    parser.add_argument("--clave-modelo-de", help=".env con DEEPSEEK_API_KEY (solo con --real)")
    parser.add_argument("--real", action="store_true", help="usa DeepSeek (cuesta); sin esto, motor falso")
    parser.add_argument("--archivo", default="evals/escenarios-whatsapp.json", help="suite de escenarios")
    parser.add_argument("--rubrica", action="store_true", help="califica con evals/rubrica.py")
    parser.add_argument("--max", type=int, default=MAX_POR_DEFECTO, help="tope de escenarios con --real (50)")
    parser.add_argument("--confirmo-costo", action="store_true", help="permite --max > 50 con --real")
    parser.add_argument("--con-evento", action="store_true", help="publica un evento ficticio en el CRM")
    parser.add_argument("--solo", help="categorías separadas por coma")
    parser.add_argument("--salida", default="")
    args = parser.parse_args()

    archivo = Path(args.archivo)
    datos = json.loads((archivo if archivo.is_absolute() else RAIZ / archivo).read_text())["escenarios"]
    if args.solo:
        datos = [e for e in datos if e["categoria"] in args.solo.split(",")]
    if args.real:
        if args.max > MAX_POR_DEFECTO and not args.confirmo_costo:
            parser.error(f"--real con --max {args.max} (más de {MAX_POR_DEFECTO}) exige --confirmo-costo")
        if not args.clave_modelo_de:
            parser.error("--real exige --clave-modelo-de")
        if len(datos) > args.max:
            print(
                f"AVISO: con --real se corren solo {args.max} de {len(datos)} escenarios (--max)", flush=True
            )
            datos = datos[: args.max]
    clave = ""
    if args.real:
        clave = next(
            linea.split("=", 1)[1].strip().strip("'\"")
            for linea in Path(args.clave_modelo_de).read_text().splitlines()
            if linea.startswith("DEEPSEEK_API_KEY=")
        )
    calificados, omitidos = [], []
    if args.rubrica:
        rubrica = cargar_rubrica()
        juez = juez_deepseek(args, clave) if args.real else rubrica.JuezFalso()
    sys.path.insert(0, str(RAIZ / "src"))
    from renaser_conversacion.dominio.modelos import ahora, nuevo_id

    cuenta, evento = nuevo_id(), nuevo_id()
    esquema = "escenarios_" + uuid.uuid4().hex[:8]
    token_crm = secrets.token_urlsafe(24)
    llaves = json.loads(Path(args.llaves).read_text())
    permisos = [{"token_sha256": hashlib.sha256(token_crm.encode()).hexdigest(), "ambito": "renaser",
                 "cuentas": [str(cuenta)], "eventos": [str(evento)], "scopes": SCOPES}]  # fmt: skip
    log = (
        open(RAIZ / ".e2e-artifacts" / f"{esquema}.log", "w") if (RAIZ / ".e2e-artifacts").is_dir() else None
    )
    log = log or open(os.devnull, "w")
    with psycopg.connect(CRM_DB) as conn:
        conn.execute("DROP SCHEMA IF EXISTS crm CASCADE")
    java = subprocess.Popen(
        ["java", "-jar", args.jar, "--spring.profiles.active=ensayo", "--server.address=127.0.0.1",
         f"--server.port={P_CRM}",
         "--spring.datasource.url=jdbc:postgresql://127.0.0.1:15435/renaser_conversation_crm?currentSchema=crm",
         "--spring.datasource.username=conversation_crm", "--spring.datasource.password=solo-desarrollo",
         "--renaser.seed.enabled=false", "--renaser.canal.proveedor=fake", "--renaser.agente.modo=fake",
         "--renaser.correo.habilitado=false", "--management.health.mail.enabled=false",
         "--renaser.campanas.almacen=disco", f"--renaser.ticket.private-key={llaves['privateKey']}",
         f"--renaser.ticket.public-key={llaves['publicKey']}", "--renaser.noshow.cron=-",
         "--renaser.plantillas.seguimiento-cron=-", "--renaser.conversacion.integracion.habilitada=true",
         "--renaser.conversacion.integracion.credenciales=" + json.dumps(permisos)],
        stdout=log, stderr=subprocess.STDOUT,
    )  # fmt: skip
    env = {**os.environ, "CONVERSATION_DATABASE_URL": BOT_DB, "CONVERSATION_DATABASE_SCHEMA": esquema,
           "CONVERSATION_MODEL_MODE": "real" if args.real else "fake", "CONVERSATION_MODEL_API_KEY": clave,
           "CONVERSATION_MODEL_PRECIO_1K_TOKENS": "0.002", "CONVERSATION_CHANNEL_MODE": "fake",
           "CONVERSATION_META_APP_SECRET": SECRETO, "CONVERSATION_BURST_SECONDS": "0",
           "CONVERSATION_CRM_BASE_URL": f"http://127.0.0.1:{P_CRM}",
           "CONVERSATION_CRM_PERMITIR_HTTP_LOCAL": "true",
           "CONVERSATION_CRM_TOKEN": token_crm, "CONVERSATION_CRM_CUENTAS": json.dumps([str(cuenta)]),
           "CONVERSATION_GRUPO_WHATSAPP_URL": "https://chat.whatsapp.com/PruebaLocal1234567890",
           "PYDANTIC_AI_NO_BANNER": "1"}  # fmt: skip
    py = str(RAIZ / ".venv/bin/python")
    api = worker = None
    resultados = []
    try:
        esperar(f"http://127.0.0.1:{P_CRM}/actuator/health/liveness", 120)
        if args.con_evento:
            with psycopg.connect(CRM_DB) as conn:
                conn.execute(
                    """INSERT INTO crm.evento (id, slug, nombre, sede, cierre_registro_min, tope_mensajes_dia,
                    zona_horaria, creado_en, inscripcion_whatsapp, config_en_crm) VALUES (%s,%s,
                    'Taller Libertad Financiera (ficticio)','Hotel Ficticio, Av. Ejército 101, Arequipa',
                    15,10,'America/Lima',now(),true,true)""",
                    (evento, "esc" + uuid.uuid4().hex[:6]),
                )
                conn.execute(
                    """INSERT INTO crm.dia_evento(id,evento_id,fecha,inicio,fin)
                    VALUES(%s,%s,%s,'09:00','13:00')""",
                    (nuevo_id(), evento, (datetime.now() + timedelta(days=3)).date()),
                )
        os.environ.update(env)
        subprocess.run(
            [py, "-m", "renaser_conversacion.infraestructura.migraciones"], env=env, check=True, cwd=RAIZ
        )
        from renaser_conversacion.dominio.presupuesto import Presupuestos
        from renaser_conversacion.infraestructura.postgres import Almacen
        from renaser_conversacion.settings import Settings

        store = Almacen(Settings())
        store.abrir()
        with store.conexion() as conn:
            conn.execute(
                "INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase) VALUES(%s,'renaser',%s,'NUEVO')",
                (cuenta, PNID),
            )
        Presupuestos(store).configurar(
            "renaser",
            "modelo",
            ahora() - timedelta(minutes=1),
            ahora() + timedelta(days=1),
            Decimal("3"),
            "escenarios",
        )
        api = subprocess.Popen(
            [str(RAIZ / ".venv/bin/uvicorn"), "renaser_conversacion.api.app:app", "--port", str(P_BOT),
             "--log-level", "warning"], env=env, cwd=RAIZ, stdout=log, stderr=log,
        )  # fmt: skip
        worker = subprocess.Popen(
            [py, "-m", "renaser_conversacion.workers.main"], env=env, cwd=RAIZ, stdout=log, stderr=log
        )
        esperar(f"http://127.0.0.1:{P_BOT}/health/ready", 40)
        time.sleep(4)  # que el worker lea el feed del CRM
        # Un archivo con "numeros": true corre con dos números (spec 025) y su catálogo publicado.
        numeros = (
            preparar_numeros(store, cuenta)
            if json.loads((archivo if archivo.is_absolute() else RAIZ / archivo).read_text()).get("numeros")
            else {}
        )
        for i, escenario in enumerate(datos):
            claves = dict(numeros)
            # Cada escenario parte con los grupos que dice (o con ninguno): no hereda los del anterior.
            if tabla_existe(store, "grupo_whatsapp_envio"):
                claves.update(publicar_catalogo(store, escenario.get("siembra", {}).get("grupos")))
            pide = set(escenario.get("requiere", []))
            if escenario.get("siembra"):
                pide.add("recorridos")
            falta = pide - capacidades(store, args.real)
            if falta:
                print(f"- {escenario['id']} omitido: falta {sorted(falta)}", flush=True)
                omitidos.append(escenario["id"])
                continue
            if escenario.get("siembra"):
                claves.update(sembrar(store, escenario))
            r = correr(store, escenario, 10_000 + i, claves)
            resultados.append(r)
            if args.rubrica:
                cal = rubrica.calificar(escenario, evidencia(store, escenario, r, claves), juez)
                calificados.append(cal)
                r["rubrica"] = cal.a_dict()
            marca = "✗" if r["fallas"] else "✓"
            ultima = (r["pasos"][-1]["respuesta"] or "(sin respuesta)").splitlines()[0][:70]
            print(
                f"{marca} {r['id']} {r['categoria']:<15} {r['pasos'][0]['mensaje'][:50]!r} → {ultima!r}",
                flush=True,
            )
    finally:
        if args.real:
            try:  # lo que gastó el bot, según sus reservas (antes de borrar el esquema)
                with psycopg.connect(BOT_DB) as conn:
                    fila = conn.execute(
                        sql.SQL(
                            "SELECT count(*), coalesce(sum(tokens_reales),0), sum(costo_real) "
                            "FROM {}.reserva_presupuesto"
                        ).format(sql.Identifier(esquema))
                    ).fetchone()
                CONSUMO.update(bot_llamadas=fila[0], bot_tokens=int(fila[1]), bot_costo=fila[2])
            except Exception as e:  # noqa: BLE001 - el consumo es informativo
                print(f"AVISO: no se pudo leer el consumo del bot: {e}", flush=True)
        for proceso in (api, worker, java):
            if proceso:
                proceso.terminate()
        for proceso in (api, worker, java):
            if proceso:
                proceso.wait(timeout=30)
        with psycopg.connect(BOT_DB) as conn:
            conn.execute(sql.SQL("DROP SCHEMA IF EXISTS {} CASCADE").format(sql.Identifier(esquema)))
    malos = [r for r in resultados if r["fallas"]]
    por_categoria = Counter(r["categoria"] for r in malos)
    print(f"\n== {len(resultados) - len(malos)}/{len(resultados)} escenarios sin fallas"
          f"{' (con un evento publicado)' if args.con_evento else ' (sin eventos publicados)'}")  # fmt: skip
    for r in malos:
        print(f"\n✗ {r['id']} [{r['categoria']}] atención={r['atencion']}: {'; '.join(r['fallas'])}")
        for paso in r["pasos"]:
            print(f"   👤 {paso['mensaje']}\n   🤖 {paso['respuesta'][:300]}")
    if por_categoria:
        print("\nfallas por categoría:", dict(por_categoria))
    if args.rubrica and calificados:
        print("\n" + rubrica.reporte(calificados))
        print(
            f"  llamadas del juez: {getattr(juez, 'llamadas', 0)} (modelo {'real' if args.real else 'falso'})"
        )
        malos = malos or [r for r in calificados if not r.aprobado]
    if args.real:
        print(
            f"\nconsumo: bot {CONSUMO['bot_tokens']} tokens en {CONSUMO['bot_llamadas']} llamadas "
            f"(costo {CONSUMO['bot_costo'] if CONSUMO['bot_costo'] is not None else 'desconocido'}); "
            f"juez {CONSUMO['juez_tokens']} tokens"
        )
    if omitidos:
        print(f"\nomitidos por falta de capacidades: {len(omitidos)} ({', '.join(omitidos)})")
    if args.salida:
        Path(args.salida).write_text(json.dumps(resultados, ensure_ascii=False, indent=1, default=str))
    sys.exit(1 if malos else 0)


if __name__ == "__main__":
    main()
