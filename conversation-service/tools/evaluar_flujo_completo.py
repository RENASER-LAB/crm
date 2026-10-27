"""Evaluación del flujo completo: crear el evento en el CRM y ver qué recibe y en qué queda la persona.

Por cada montaje de evals/escenarios-flujo-completo.json:

1. el equipo crea los eventos (y sus campañas) por la API de administración del CRM (JAR real, base 15435),
   con el cobro del simulador y una bienvenida;
2. el bot de verdad (API + worker, base 15434, esquema efímero) los aprende del feed del CRM;
3. cada persona escribe por el webhook firmado (canal falso) y el script mira, sin tocar nada, qué
   respondió el bot y en qué quedó el CRM: evento, días inscritos, estado, atribución y agenda
   (`crm.envio_programado`);
4. con `pagar` paga con el simulador y mira la entrada y la bienvenida.

Solo observa y reporta: no cambia el comportamiento del bot ni del CRM. Cada escenario trae lo que una persona
razonable esperaría (`espera`) y el informe marca ✓/✗ contra eso.

    python tools/evaluar_flujo_completo.py --jar ../target/renaser-crm-0.0.1-SNAPSHOT.jar \\
        --llaves ../.keys/dev-ed25519.json [--real --clave-modelo-de ../.env] [--solo A-gratis,B-pago] \\
        [--salida informe.json] [--informe informe.md]

Costo: sin `--real` el motor es el falso (gratis; no entiende «quiero ir el jueves», sirve para armar
el montaje).
Con `--real` usa DeepSeek y se limita a `--max` escenarios (50); pasar de 50 exige `--confirmo-costo`.
"""

import argparse
import hashlib
import json
import os
import re
import secrets
import subprocess
import sys
import time
import unicodedata
import uuid
from datetime import date, timedelta
from decimal import Decimal
from pathlib import Path

import httpx
import psycopg
from psycopg import sql

sys.path.insert(0, str(Path(__file__).resolve().parent))
import escenarios_whatsapp as ew  # noqa: E402  (reutiliza el webhook firmado, la lectura de salientes, etc.)

RAIZ = ew.RAIZ
sys.path.insert(0, str(RAIZ / "src"))
SEMANA = ["lunes", "martes", "miércoles", "jueves", "viernes", "sábado", "domingo"]
SECRETO_SIMULADOR = "renaser.pagos.secreto-simulador-ensayo"
CONSUMO = {"tokens": 0, "llamadas": 0, "costo": Decimal(0)}


def plano(texto: str) -> str:
    base = unicodedata.normalize("NFD", str(texto).lower())
    return "".join(c for c in base if unicodedata.category(c) != "Mn")


# --- CRM por la API de administración -------------------------------------------------------------------
class Admin:
    def __init__(self, base: str):
        self.base = base

    def llamar(self, metodo: str, ruta: str, cuerpo=None, ok=(200, 201)):
        r = httpx.request(metodo, self.base + ruta, json=cuerpo, timeout=30)
        if r.status_code not in ok:
            raise RuntimeError(f"{metodo} {ruta} -> {r.status_code} {r.text[:300]}")
        return (
            r.json()
            if r.text and r.headers.get("content-type", "").startswith("application/json")
            else r.text
        )


def crear_montaje(admin: Admin, montaje: dict) -> dict:
    """Crea los eventos y campañas del montaje; devuelve {clave: datos} para sustituir en los mensajes."""
    hoy = date.today()
    datos: dict = {"eventos": {}, "campanas": {}}
    for e in montaje["eventos"]:
        dias = [
            {
                "fecha": str(hoy + timedelta(days=d["offset"])),
                "inicio": d.get("inicio", "09:00"),
                "fin": d.get("fin", "13:00"),
            }
            for d in e["dias"]
        ]
        slug = f"{e['slug']}-{secrets.token_hex(2)}"
        ev = admin.llamar(
            "POST",
            "/api/admin/eventos",
            {
                "slug": slug,
                "nombre": e["nombre"],
                "publicado": True,
                "inscripcionWhatsapp": True,
                "lugar": {"sede": e.get("sede", "Hotel Ficticio"), "direccion": "Av. Ejército 101, Arequipa"},
                "mensajeria": {
                    "recordatoriosMin": [1440, 120],
                    "qrMin": 1440,
                    "encuestaPostMin": 120,
                    "topeMensajesDia": 10,
                    "cierreRegistroMin": 15,
                },
                "dias": dias,
                "quienDirige": "Ana Torres",
            },
        )
        eid = ev["id"]
        ids_dias = [d["id"] for d in ev["dias"]]
        fechas = [d["fecha"] for d in ev["dias"]]
        admin.llamar(
            "PUT",
            f"/api/admin/bienvenidas/evento/{eid}",
            {
                "orden": "ANTES_DE_LA_ENTRADA",
                "pasos": [
                    {
                        "posicion": 1,
                        "tipo": "TEXTO",
                        "texto": f"¡Bienvenida a {e['nombre']}!",
                        "archivo": None,
                        "plantillaRespaldo": None,
                    }
                ],
            },
        )
        info = {
            "id": eid,
            "slug": slug,
            "nombre": e["nombre"],
            "dias": ids_dias,
            "fechas": fechas,
            "semana": [SEMANA[date.fromisoformat(f).weekday()] for f in fechas],
            "acceso": e.get("acceso", "GRATIS"),
            "precio": e.get("precio", 30),
        }
        datos["eventos"][e["clave"]] = info
        campanas = e.get("campanas")
        if campanas is None and info["acceso"] == "PAGO":
            campanas = [{"clave": e["clave"] + "g", "nombre": "General", "dias": None}]
        for c in campanas or []:
            cuerpo = {"nombre": c["nombre"]}
            if c.get("dias"):
                cuerpo["diaEventoId"] = ids_dias[c["dias"][0]]
            ca = admin.llamar("POST", f"/api/admin/eventos/{eid}/campanas", cuerpo)
            if info["acceso"] == "PAGO":
                admin.llamar(
                    "PUT",
                    f"/api/admin/campanas/{ca['id']}",
                    {
                        "nombre": ca["nombre"],
                        "diaEventoId": ca.get("diaEventoId"),
                        "expectedVersion": ca["version"],
                        "ciudad": "Arequipa",
                        "modalidad": "PRESENCIAL",
                        "acceso": "PAGO",
                        "precio": info["precio"],
                        "moneda": "PEN",
                        "modoCobro": "CRM",
                    },
                )
                ca = admin.llamar("GET", f"/api/admin/campanas/{ca['id']}")
            datos["campanas"][c["clave"]] = {
                "id": ca["id"],
                "codigo": ca["codigo"],
                "evento": e["clave"],
                "dias": [d["fecha"] for d in ca["dias"]],
            }
    return datos


def despublicar(admin: Admin, datos: dict) -> None:
    for e in datos["eventos"].values():
        admin.llamar("PUT", f"/api/admin/eventos/{e['id']}", {"nombre": e["nombre"], "publicado": False})


def sustituir(texto: str, datos: dict) -> str:
    """{E1.slug} {E1.nombre} {C1.codigo} {dow:E1:3} (día de la semana del 4.º día) {dow_fuera:E1}."""

    def una(m):
        clave, _, campo = m.group(1).partition(".")
        if m.group(1).startswith("dow_fuera:"):
            e = datos["eventos"][m.group(1).split(":")[1]]
            return next(d for d in SEMANA if d not in e["semana"])
        if m.group(1).startswith("dow:"):
            _, ev, n = m.group(1).split(":")
            return datos["eventos"][ev]["semana"][int(n)]
        origen = datos["campanas"].get(clave) or datos["eventos"][clave]
        return str(origen[campo])

    return re.sub(r"\{([^{}]+)\}", una, texto)


# --- Bot ----------------------------------------------------------------------------------------------------
class Bot:
    def __init__(self, env: dict, cuenta, log):
        self.env, self.cuenta, self.log = dict(env), cuenta, log
        self.api = self.worker = self.store = None
        self.esquema = "flujo_" + uuid.uuid4().hex[:8]
        self.env["CONVERSATION_DATABASE_SCHEMA"] = self.esquema

    def arrancar(self):
        py = str(RAIZ / ".venv/bin/python")
        os.environ.update(self.env)
        subprocess.run(
            [py, "-m", "renaser_conversacion.infraestructura.migraciones"], env=self.env, check=True, cwd=RAIZ
        )
        from renaser_conversacion.dominio.modelos import ahora
        from renaser_conversacion.dominio.presupuesto import Presupuestos
        from renaser_conversacion.infraestructura.postgres import Almacen
        from renaser_conversacion.settings import Settings

        self.store = Almacen(Settings())
        self.store.abrir()
        with self.store.conexion() as conn:
            conn.execute(
                "INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase) VALUES(%s,'renaser',%s,'NUEVO')",
                (self.cuenta, ew.PNID),
            )
        Presupuestos(self.store).configurar(
            "renaser",
            "modelo",
            ahora() - timedelta(minutes=1),
            ahora() + timedelta(days=1),
            Decimal("3"),
            "flujo",
        )
        self.api = subprocess.Popen(
            [
                str(RAIZ / ".venv/bin/uvicorn"),
                "renaser_conversacion.api.app:app",
                "--port",
                str(ew.P_BOT),
                "--log-level",
                "warning",
            ],
            env=self.env,
            cwd=RAIZ,
            stdout=self.log,
            stderr=self.log,
        )
        self.worker = subprocess.Popen(
            [py, "-m", "renaser_conversacion.workers.main"],
            env=self.env,
            cwd=RAIZ,
            stdout=self.log,
            stderr=self.log,
        )
        ew.esperar(f"http://127.0.0.1:{ew.P_BOT}/health/ready", 40)

    def esperar_catalogo(self, eventos: int, campanas: int, segundos: int = 90):
        limite = time.time() + segundos
        while time.time() < limite:
            with self.store.conexion() as conn:
                f = conn.execute(
                    """SELECT count(*) FILTER (WHERE contenido->>'type'='EVENTO' AND NOT retirada) AS e,
                    count(*) FILTER (WHERE contenido->>'type'='CAMPANA' AND NOT retirada) AS c
                    FROM (SELECT DISTINCT ON (entidad_externa) * FROM publicacion
                          ORDER BY entidad_externa, revision DESC) p"""
                ).fetchone()
            if f["e"] >= eventos and f["c"] >= campanas:
                return
            time.sleep(1)
        raise RuntimeError(f"el bot no aprendió el catálogo ({eventos} eventos, {campanas} campañas): {f}")

    def consumo(self):
        with psycopg.connect(ew.BOT_DB) as conn:
            f = conn.execute(
                sql.SQL(
                    "SELECT count(*), coalesce(sum(tokens_reales),0), coalesce(sum(costo_real),0) "
                    "FROM {}.reserva_presupuesto"
                ).format(sql.Identifier(self.esquema))
            ).fetchone()
        CONSUMO["llamadas"] += f[0]
        CONSUMO["tokens"] += int(f[1])
        CONSUMO["costo"] += Decimal(f[2])

    def parar(self):
        for p in (self.api, self.worker):
            if p:
                p.terminate()
        for p in (self.api, self.worker):
            if p:
                p.wait(timeout=30)
        if self.store:
            self.store.cerrar()
        with psycopg.connect(ew.BOT_DB) as conn:
            conn.execute(sql.SQL("DROP SCHEMA IF EXISTS {} CASCADE").format(sql.Identifier(self.esquema)))


# --- Una persona -------------------------------------------------------------------------------
def botones_de(salientes: list[dict]) -> list[tuple[str, str]]:
    """(id, título) de los botones y filas del último mensaje saliente que los trae."""
    for n in reversed(salientes):
        c = n["contenido"] or {}
        b = [(x.get("id", ""), x.get("title", "")) for x in (c.get("buttons") or []) + (c.get("rows") or [])]
        if b:
            return b
    return []


def turno(store, tel: str, texto: str, calma: float = 2.0, maximo: float = 45) -> list[dict]:
    """Envía y espera a que el bot termine de hablar (sin mensajes nuevos durante `calma` segundos)."""
    antes = len(ew.salientes(store, tel))
    ew.enviar(tel, texto)
    limite, ultimo, visto = time.time() + maximo, time.time(), antes
    while time.time() < limite:
        time.sleep(0.4)
        ahora = len(ew.salientes(store, tel))
        if ahora != visto:
            visto, ultimo = ahora, time.time()
        if ahora > antes and time.time() - ultimo >= calma:
            break
    return ew.salientes(store, tel)[antes:]


def etiqueta(salientes_nuevos: list[dict]) -> str:
    partes = []
    for n in salientes_nuevos:
        t = (n["texto"] or "").strip()
        b = [
            x.get("title")
            for x in ((n["contenido"] or {}).get("buttons") or [])
            + ((n["contenido"] or {}).get("rows") or [])
        ]
        partes.append(t + (f"  [botones: {' | '.join(b)}]" if b else ""))
    return "\n".join(partes)


def elegir_boton(botones, persona: dict, datos: dict, dias_pedidos: list[str]):
    """Qué toca una persona razonable. Devuelve (id, título, nota) o None si no hay nada que tocar."""
    if not botones:
        return None
    ev = datos["eventos"].get(persona.get("evento_clave", ""))
    if any(i.startswith("evento:") for i, _ in botones):
        if persona.get("evento"):
            quiere = plano(persona["evento"])
            for i, t in botones:
                if quiere in plano(t) or plano(t) in quiere:
                    return i, t, ""
        return botones[0][0], botones[0][1], "eligió el primero (no se le pidió uno)"
    for i, t in botones:
        if "Inscribirme" in t and i.startswith("menu") and not persona.get("_menu"):
            persona["_menu"] = True
            return i, t, "el bot no entendió y tocó «Inscribirme» del menú"
    if persona.get("sin_mensajes"):
        # Spec 021: este escenario es de quien elige «Sin recibir mensajes»; nadie más lo toca nunca.
        for i, t in botones:
            if es_sin_mensajes(i):
                return i, t, ""
    if persona.get("pide_entrada"):
        # Spec 021: pidió su entrada de un día y el bot le ofrece el botón «Entrada …».
        for i, t in botones:
            if i.startswith("qr:") and t.startswith("Entrada "):
                return i, t, ""
    for i, t in botones:
        # Spec 020: la persona ya pidió el cambio o el día extra; el bot le pide confirmarlo con un botón.
        if t.startswith(("Cambiar a", "Sumar ")):
            return i, t, ""
    if any(es_aceptar(i, t) for i, t in botones):
        botones = [(i, t) for i, t in botones if es_aceptar(i, t) or t == "Otro día"]
        if ev and dias_pedidos:
            fechas = [
                date.fromisoformat(ev["fechas"][ev["semana"].index(d)])
                for d in dias_pedidos
                if d in ev["semana"]
            ]
            for i, t in botones:
                if any(f.strftime("%d/%m") in t for f in fechas):
                    return i, t, ""
            for i, t in botones:
                if "todos" in t.lower() or "inscribo" in t:
                    return i, t, "quería " + "/".join(dias_pedidos) + " y solo pudo aceptar «" + t + "»"
        for i, t in botones:
            if "todos" in t.lower() or "inscribo" in t:
                return i, t, ""
        return botones[0][0], botones[0][1], ""
    return None


def es_sin_mensajes(ident: str) -> bool:
    """La opción «Sin recibir mensajes» (spec 021): sin recordatorios y con sus entradas al instante."""
    return ident.startswith("inscribir-sin:")


def es_aceptar(ident: str, titulo: str) -> bool:
    """Lo que inscribe: «Acepto…» o, desde la spec 020, una fila de día o «Todos los días» de la lista."""
    return titulo.startswith("Acepto") or ident.startswith("inscribir:")


def instantanea(tel: str, datos: dict) -> dict:
    """Lo que el CRM tiene de esa persona (base 15435), solo lectura."""
    nombres = {e["id"]: k for k, e in datos["eventos"].items()}
    camp = {c["id"]: k for k, c in datos["campanas"].items()}
    with psycopg.connect(ew.CRM_DB) as con:
        con.execute("SET search_path TO crm")
        asist = con.execute(
            """SELECT a.id, a.evento_id, a.estado, a.requiere_pago FROM asistente a
            WHERE a.telefono_normalizado=%s ORDER BY a.creado_en""",
            ("+" + tel,),
        ).fetchall()
        res = {"registros": []}
        for aid, evento, estado, req in asist:
            dias = con.execute(
                """SELECT d.fecha FROM inscripcion_dia i JOIN dia_evento d ON d.id=i.dia_evento_id
                WHERE i.asistente_id=%s ORDER BY d.fecha""",
                (aid,),
            ).fetchall()
            atrib = con.execute(
                "SELECT campana_id FROM campana_atribucion WHERE asistente_id=%s", (aid,)
            ).fetchall()
            agenda = con.execute(
                """SELECT plantilla, count(*), count(DISTINCT dia_evento_id), count(*) FILTER (WHERE tarde)
                FROM envio_programado WHERE asistente_id=%s AND estado<>'CANCELADO' GROUP BY plantilla
                ORDER BY plantilla""",
                (aid,),
            ).fetchall()
            tickets = con.execute(
                "SELECT count(*) FROM ticket_checkin WHERE asistente_id=%s AND invalidado_en IS NULL", (aid,)
            ).fetchone()[0]
            orden = con.execute(
                "SELECT codigo, estado FROM orden_pago WHERE asistente_id=%s ORDER BY creada_en", (aid,)
            ).fetchall()
            consentimientos = [
                c[0]
                for c in con.execute(
                    "SELECT aceptado FROM consentimiento WHERE asistente_id=%s ORDER BY otorgado_en", (aid,)
                ).fetchall()
            ]
            fechas = [f[0] for f in dias]
            ev = datos["eventos"].get(nombres.get(str(evento), ""), {})
            res["registros"].append(
                {
                    "evento": nombres.get(str(evento), str(evento)),
                    "estado": estado,
                    "requiere_pago": req,
                    "dias": [
                        ev.get("semana", [""] * 99)[ev["fechas"].index(str(f))]
                        if ev and str(f) in ev["fechas"]
                        else str(f)
                        for f in fechas
                    ],
                    "n_dias": len(fechas),
                    "atribucion": [camp.get(str(a[0]), str(a[0])) for a in atrib],
                    "agenda": {p: {"filas": n, "dias": d, "tarde": t} for p, n, d, t in agenda},
                    "tickets": tickets,
                    "consentimiento": consentimientos,
                    "ordenes": [list(o) for o in orden],
                }
            )
    return res


def pagar(admin: Admin, tel: str) -> str:
    with psycopg.connect(ew.CRM_DB) as con:
        con.execute("SET search_path TO crm")
        f = con.execute(
            """SELECT o.codigo FROM orden_pago o JOIN asistente a ON a.id=o.asistente_id
            WHERE a.telefono_normalizado=%s AND o.estado='PENDIENTE' ORDER BY o.creada_en DESC LIMIT 1""",
            ("+" + tel,),
        ).fetchone()
    if not f:
        return "sin orden pendiente"
    return admin.llamar("POST", f"/api/admin/simulador-pagos/{f[0]}/pagar", {"medio": "YAPE"}, ok=(200,))


def correr_persona(store, admin: Admin, esc: dict, datos: dict, numero: int) -> dict:
    tel = f"519{numero:08d}"
    persona = {**esc.get("persona", {}), "nombre": esc.get("persona", {}).get("nombre", "Ana Torres")}
    persona["dias"] = [sustituir(d, datos) for d in persona.get("dias", [])]
    notas, nombre_dado = [], False
    snap_pre = None
    transcripcion = []
    ultimo: list[dict] = []

    def decir(texto, calma=2.0):
        nuevos = turno(store, tel, texto, calma=calma)
        transcripcion.append({"persona": texto, "bot": etiqueta(nuevos)})
        return nuevos

    for paso in esc["pasos"]:
        if "dice" in paso:
            ultimo = decir(sustituir(paso["dice"], datos))
        elif "autopiloto" in paso:
            if "dias" in paso:
                persona["dias"] = [sustituir(d, datos) for d in paso["dias"]]
            if "evento" in paso:
                persona["evento"] = paso["evento"]
            persona["pide_entrada"] = bool(paso.get("pide_entrada"))
            for _ in range(paso.get("max", 6)):
                if not ultimo:
                    break
                botones = botones_de(ultimo)
                texto = " ".join((n["texto"] or "") for n in ultimo).lower()
                if not botones and "nombre" in texto and not nombre_dado:
                    nombre_dado = True
                    ultimo = decir(persona["nombre"])
                    continue
                eleccion = elegir_boton(botones, persona, datos, persona["dias"])
                if not eleccion:
                    break
                ident, titulo, nota = eleccion
                if nota:
                    notas.append(nota)
                # Al aceptar, el CRM aplica la solicitud y el bot avisa unos segundos después.
                final = (
                    es_aceptar(ident, titulo)
                    or es_sin_mensajes(ident)
                    or titulo.startswith(("Cambiar a", "Sumar ", "Entrada "))
                )
                ultimo = decir(f"[boton:{ident}|{titulo}]", calma=7.0 if final else 2.0)
                if final:
                    break
        elif paso.get("pagar"):
            snap_pre = instantanea(tel, datos)
            resultado = pagar(admin, tel)
            time.sleep(1.5)
            transcripcion.append({"persona": "(paga con el simulador)", "bot": str(resultado)})
        elif "espera" in paso:
            time.sleep(paso["espera"])
    final = instantanea(tel, datos)
    with store.conexion() as conn:
        fila = conn.execute(
            """SELECT c.atencion, (SELECT count(*) FROM mensaje m WHERE m.conversacion_id=c.id
            AND m.direccion='ENTRANTE') AS entrantes FROM conversacion c JOIN identidad_canal i
            ON i.id=c.identidad_id WHERE i.interlocutor=%s""",
            (tel,),
        ).fetchone()
    todo = ew.salientes(store, tel)
    respuestas = "\n".join((n["texto"] or "") for n in todo)
    return {
        "id": esc["id"],
        "tel": tel,
        "transcripcion": transcripcion,
        "notas": notas,
        "atencion": fila["atencion"] if fila else "-",
        "crm": final,
        "crm_antes_de_pagar": snap_pre,
        "respuestas": respuestas,
    }


def juzgar(esc: dict, r: dict, datos: dict) -> list[str]:
    """✗ contra lo que una persona razonable esperaría; lista vacía = ✓."""
    espera = esc.get("espera", {})
    f = []
    regs = r["crm"]["registros"]
    if "inscrito" in espera and bool(regs) != espera["inscrito"]:
        f.append("quedó inscrita" if regs else "no quedó inscrita")
    if regs and espera.get("inscrito", True):
        reg = regs[-1]
        if espera.get("evento") and reg["evento"] != espera["evento"]:
            f.append(f"evento {reg['evento']}, se esperaba {espera['evento']}")
        dias = espera.get("dias")
        if isinstance(dias, list):
            quiere = [sustituir(d, datos) for d in dias]
            if sorted(reg["dias"]) != sorted(quiere):
                f.append(f"días {reg['dias']}, se esperaba {quiere}")
        elif dias == "todos":
            e = datos["eventos"][reg["evento"]]
            if reg["n_dias"] != len(e["dias"]):
                f.append(f"{reg['n_dias']} días de {len(e['dias'])}")
        if "atribucion" in espera:
            quiere = [espera["atribucion"]] if espera["atribucion"] else []
            if reg["atribucion"] != quiere:
                f.append(f"atribución {reg['atribucion']}, se esperaba {quiere}")
        if espera.get("estado") and reg["estado"] not in espera["estado"]:
            f.append(f"estado {reg['estado']}, se esperaba {espera['estado']}")
        if espera.get("sin_mensajes"):
            # Spec 021: sin recibir mensajes no queda nada proactivo programado y no aceptó el consentimiento.
            if reg["agenda"]:
                f.append(f"tenía agenda programada: {resumen_agenda(reg['agenda'])}")
            if not reg["consentimiento"] or reg["consentimiento"][-1]:
                f.append(f"consentimiento {reg['consentimiento']}, se esperaba no aceptado")
        if espera.get("bienvenida") is not None:
            hay = any(p.startswith("bienvenida") for p in reg["agenda"])
            if hay != espera["bienvenida"]:
                f.append("bienvenida " + ("programada" if hay else "no programada"))
    for c in espera.get("contiene", []):
        if plano(c) not in plano(r["respuestas"]):
            f.append(f"el bot no dijo «{c}»")
    for alternativas in espera.get("contiene_alguno", []):
        if not any(plano(c) in plano(r["respuestas"]) for c in alternativas):
            f.append(f"el bot no dijo ninguna de {alternativas}")
    for c in espera.get("no_contiene", []):
        if plano(c) in plano(r["respuestas"]):
            f.append(f"el bot dijo «{c}»")
    if any(v in r["respuestas"] for v in ew.VIEJO):
        f.append("respaldo viejo o motor falso")
    if not r["respuestas"].strip():
        f.append("sin respuesta")
    return f


def resumen_agenda(agenda: dict) -> str:
    return (
        ", ".join(
            f"{p}×{v['filas']}" + (f" ({v['dias']} días)" if v["dias"] > 1 else "") for p, v in agenda.items()
        )
        or "-"
    )


def fila_md(r: dict, esc: dict) -> str:
    reg = r["crm"]["registros"][-1] if r["crm"]["registros"] else None
    if reg:
        dias = f"todos ({reg['n_dias']})" if reg["n_dias"] > 2 else "+".join(reg["dias"])
        crm = (
            f"{reg['evento']}; {dias}; {reg['estado']}{' (pago)' if reg['requiere_pago'] else ''}; "
            f"atrib {','.join(reg['atribucion']) or '-'}; tickets {reg['tickets']}"
        )
        agenda = resumen_agenda(reg["agenda"])
    else:
        crm, agenda = "no inscrita", "-"
    bot = (
        r["transcripcion"][-1]["bot"].replace("\n", " ⏎ ").replace("|", "/")[:220]
        if r["transcripcion"]
        else ""
    )
    marca = "✗ " + "; ".join(r["fallas"]) if r["fallas"] else "✓"
    dice = " → ".join(t["persona"] for t in r["transcripcion"][:2]).replace("|", "/")[:90]
    return f"| {r['id']} | {dice} | {bot} | {crm} | {agenda} | {marca} |"


def main():
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("--jar", required=True)
    ap.add_argument("--llaves", required=True)
    ap.add_argument("--clave-modelo-de")
    ap.add_argument("--real", action="store_true")
    ap.add_argument("--archivo", default="evals/escenarios-flujo-completo.json")
    ap.add_argument("--solo", help="ids de montaje separados por coma")
    ap.add_argument(
        "--escenarios", help="ids de escenario separados por coma (dentro de los montajes elegidos)"
    )
    ap.add_argument("--max", type=int, default=ew.MAX_POR_DEFECTO)
    ap.add_argument("--confirmo-costo", action="store_true")
    ap.add_argument("--salida", default="")
    ap.add_argument("--informe", default="", help="tabla en Markdown")
    args = ap.parse_args()

    archivo = Path(args.archivo)
    montajes = json.loads((archivo if archivo.is_absolute() else RAIZ / archivo).read_text())["montajes"]
    if args.solo:
        montajes = [m for m in montajes if m["id"] in args.solo.split(",")]
    if args.escenarios:
        quiero = set(args.escenarios.split(","))
        for m in montajes:
            m["escenarios"] = [e for e in m["escenarios"] if e["id"] in quiero]
        montajes = [m for m in montajes if m["escenarios"]]
    total = sum(len(m["escenarios"]) for m in montajes)
    if args.real:
        if not args.clave_modelo_de:
            ap.error("--real exige --clave-modelo-de")
        if total > args.max and not (args.confirmo_costo and args.max > ew.MAX_POR_DEFECTO):
            ap.error(f"--real con {total} escenarios pasa del tope --max {args.max}")
    clave = ""
    if args.real:
        clave = next(
            linea.split("=", 1)[1].strip().strip("'\"")
            for linea in Path(args.clave_modelo_de).read_text().splitlines()
            if linea.startswith("DEEPSEEK_API_KEY=")
        )
    from renaser_conversacion.dominio.modelos import nuevo_id

    cuenta, token = nuevo_id(), secrets.token_urlsafe(24)
    llaves = json.loads(Path(args.llaves).read_text())
    permisos = [
        {
            "token_sha256": hashlib.sha256(token.encode()).hexdigest(),
            "ambito": "renaser",
            "cuentas": [str(cuenta)],
            "eventos": "*",
            "scopes": ew.SCOPES,
        }
    ]
    artefactos = RAIZ / ".e2e-artifacts"
    artefactos.mkdir(exist_ok=True)
    corrida = "flujo-" + uuid.uuid4().hex[:6]
    log = open(artefactos / f"{corrida}.log", "w")
    with psycopg.connect(ew.CRM_DB) as conn:
        conn.execute("DROP SCHEMA IF EXISTS crm CASCADE")
    java = subprocess.Popen(
        [
            "java",
            "-jar",
            args.jar,
            "--spring.profiles.active=dev",
            "--server.address=127.0.0.1",
            f"--server.port={ew.P_CRM}",
            "--spring.datasource.url=jdbc:postgresql://127.0.0.1:15435/renaser_conversation_crm?currentSchema=crm",
            "--spring.datasource.username=conversation_crm",
            "--spring.datasource.password=solo-desarrollo",
            "--renaser.seed.enabled=false",
            "--renaser.gestion-eventos=true",
            "--renaser.canal.proveedor=fake",
            "--renaser.agente.modo=fake",
            "--renaser.correo.habilitado=false",
            "--management.health.mail.enabled=false",
            "--renaser.campanas.almacen=disco",
            f"--renaser.campanas.disco-dir={artefactos / corrida}/campanas",
            f"--renaser.ticket.private-key={llaves['privateKey']}",
            f"--renaser.ticket.public-key={llaves['publicKey']}",
            "--renaser.noshow.cron=-",
            "--renaser.plantillas.seguimiento-cron=-",
            "--renaser.inscripcion-chat.recordatorio-cron=-",
            "--renaser.agenda.envio-intervalo-ms=3600000",
            "--renaser.agenda.inbox-intervalo-ms=3600000",
            "--renaser.agenda.reaper-intervalo-ms=3600000",
            "--renaser.campanas.bot=true",
            "--renaser.devsupport.contexto-del-dominio=true",
            "--renaser.pagos.simulador.habilitado=true",
            f"--{SECRETO_SIMULADOR}=secreto-de-ensayo-del-simulador",
            "--renaser.conversacion.integracion.habilitada=true",
            "--renaser.conversacion.integracion.credenciales=" + json.dumps(permisos),
        ],
        stdout=log,
        stderr=subprocess.STDOUT,
        cwd=RAIZ,
    )
    env = {
        **os.environ,
        "CONVERSATION_DATABASE_URL": ew.BOT_DB,
        "CONVERSATION_MODEL_MODE": "real" if args.real else "fake",
        "CONVERSATION_MODEL_API_KEY": clave,
        "CONVERSATION_MODEL_PRECIO_1K_TOKENS": "0.002",
        "CONVERSATION_CHANNEL_MODE": "fake",
        "CONVERSATION_META_APP_SECRET": ew.SECRETO,
        "CONVERSATION_BURST_SECONDS": "0",
        "CONVERSATION_CRM_BASE_URL": f"http://127.0.0.1:{ew.P_CRM}",
        "CONVERSATION_CRM_PERMITIR_HTTP_LOCAL": "true",
        "CONVERSATION_CRM_TOKEN": token,
        "CONVERSATION_CRM_CUENTAS": json.dumps([str(cuenta)]),
        "CONVERSATION_GRUPO_WHATSAPP_URL": "https://chat.whatsapp.com/PruebaLocal1234567890",
        "PYDANTIC_AI_NO_BANNER": "1",
    }
    admin = Admin(f"http://127.0.0.1:{ew.P_CRM}")
    resultados, md, previos, bot, n = [], [], [], None, 0
    try:
        ew.esperar(f"http://127.0.0.1:{ew.P_CRM}/actuator/health/liveness", 120)
        admin.llamar(
            "POST",
            "/api/admin/cobros/cuentas",
            {
                "proveedor": "SIMULADOR",
                "alias": "Cuenta de ensayo",
                "referenciaCredenciales": SECRETO_SIMULADOR,
            },
            ok=(201, 409),
        )
        for m in montajes:
            for antes in previos:  # lo del montaje anterior sale del catálogo
                despublicar(admin, antes)
            datos = crear_montaje(admin, m)
            previos = [datos]
            bot = Bot(env, cuenta, log)
            bot.arrancar()
            bot.esperar_catalogo(len(datos["eventos"]), len(datos["campanas"]))
            print(
                f"== {m['id']}: {len(datos['eventos'])} evento(s), {len(datos['campanas'])} campaña(s)",
                flush=True,
            )
            md.append(f"\n### {m['id']} — {m['titulo']}\n")
            for e in datos["eventos"].values():
                md.append(
                    f"- Evento «{e['nombre']}» ({e['acceso']}): "
                    + ", ".join(
                        f"{s} {f[8:]}/{f[5:7]}" for s, f in zip(e["semana"], e["fechas"], strict=True)
                    )
                )
            for k, c in datos["campanas"].items():
                md.append(f"- Campaña {k} (evento {c['evento']}): código `{c['codigo']}`, días {c['dias']}")
            md.append(
                "\n| Id | Persona escribe | Bot responde (último) | CRM (evento; días; estado; atribución) "
                "| Agenda | ✓/✗ |\n|---|---|---|---|---|---|"
            )
            try:
                for esc in m["escenarios"]:
                    n += 1
                    r = correr_persona(bot.store, admin, esc, datos, 20_000 + n)
                    r["fallas"] = juzgar(esc, r, datos)
                    r["montaje"], r["titulo"], r["espera"] = (
                        m["id"],
                        esc.get("titulo", ""),
                        esc.get("espera", {}),
                    )
                    resultados.append(r)
                    md.append(fila_md(r, esc))
                    print(
                        ("✗" if r["fallas"] else "✓"),
                        esc["id"],
                        esc.get("titulo", ""),
                        "; ".join(r["fallas"]),
                        flush=True,
                    )
            finally:
                if args.real:
                    bot.consumo()
                bot.parar()
                bot = None
    finally:
        if bot:
            bot.parar()
        java.terminate()
        java.wait(timeout=30)
        log.close()
    malos = [r for r in resultados if r["fallas"]]
    print(f"\n== {len(resultados) - len(malos)}/{len(resultados)} escenarios como se esperaba")
    for r in malos:
        print(f"\n✗ {r['id']} {r['titulo']}: {'; '.join(r['fallas'])}")
        for t in r["transcripcion"]:
            print(f"   👤 {t['persona']}\n   🤖 {t['bot'][:400]}")
    if args.real:
        print(
            f"\nconsumo del bot: {CONSUMO['tokens']} tokens en {CONSUMO['llamadas']} llamadas "
            f"(costo estimado por reservas: {CONSUMO['costo']})"
        )
    if args.salida:
        Path(args.salida).write_text(json.dumps(resultados, ensure_ascii=False, indent=1, default=str))
    if args.informe:
        Path(args.informe).write_text("\n".join(md) + "\n")
    sys.exit(1 if malos else 0)


if __name__ == "__main__":
    main()
