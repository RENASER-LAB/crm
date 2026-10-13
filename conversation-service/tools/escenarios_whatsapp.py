"""Corre evals/escenarios-whatsapp.json contra el bot de verdad: CRM (JAR), API y worker, DeepSeek.

Canal falso (nada sale a WhatsApp), bases de ensayo 15434/15435 de deploy/conversation-compose.yaml,
un esquema efímero y un número por escenario. Reglas que se revisan en cada mensaje:

- siempre hay respuesta (salvo la baja, que no se contesta y deja la supresión);
- nunca el respaldo viejo («No puedo confirmar…») ni el motor falso («Propuesta de prueba»);
- la conversación sigue con el bot salvo donde el escenario admite pasar a una persona.

    python tools/escenarios_whatsapp.py --jar ../target/renaser-crm-0.0.1-SNAPSHOT.jar \\
        --llaves ../.keys/dev-ed25519.json --clave-modelo-de ../.env [--con-evento] [--salida informe.json]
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
BOT_DB = "postgresql://conversation:solo-desarrollo@127.0.0.1:15434/renaser_conversation"
CRM_DB = "postgresql://conversation_crm:solo-desarrollo@127.0.0.1:15435/renaser_conversation_crm"
PNID, SECRETO, P_BOT, P_CRM = "100000000000077", "escenarios-firma", 18021, 18097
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
        ident = texto[7:-1]
        return base | {
            "type": "interactive",
            "interactive": {"type": "button_reply", "button_reply": {"id": ident, "title": ident}},
        }
    return base | {"type": "text", "text": {"body": texto}}


def enviar(tel: str, texto: str):
    raw = json.dumps({"object": "whatsapp_business_account", "entry": [{"id": "W", "changes": [{
        "field": "messages", "value": {
            "messaging_product": "whatsapp",
            "metadata": {"display_phone_number": "1", "phone_number_id": PNID},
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


def correr(store, escenario: dict, numero: int) -> dict:
    tel = f"519{numero:08d}"
    pasos, fallas = [], []
    for paso in escenario["pasos"]:
        antes = len(salientes(store, tel))
        enviar(tel, paso["mensaje"])
        limite = time.time() + (8 if paso.get("sin_respuesta") else 40)
        nuevos = []
        while time.time() < limite:
            time.sleep(0.4)
            nuevos = salientes(store, tel)[antes:]
            if nuevos and not paso.get("sin_respuesta"):
                time.sleep(0.6)  # por si el turno deja más de un mensaje
                nuevos = salientes(store, tel)[antes:]
                break
        textos = [n["texto"] or "" for n in nuevos]
        botones = [b.get("title") for n in nuevos for b in (n["contenido"] or {}).get("buttons") or []]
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
        pasos.append({"mensaje": paso["mensaje"], "respuesta": respuesta, "botones": botones})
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
            "pasos": pasos, "fallas": fallas}  # fmt: skip


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--jar", required=True)
    parser.add_argument("--llaves", required=True, help="JSON con privateKey/publicKey de los tickets")
    parser.add_argument("--clave-modelo-de", required=True, help=".env con DEEPSEEK_API_KEY")
    parser.add_argument("--con-evento", action="store_true", help="publica un evento ficticio en el CRM")
    parser.add_argument("--solo", help="categorías separadas por coma")
    parser.add_argument("--salida", default="")
    args = parser.parse_args()

    datos = json.loads((RAIZ / "evals/escenarios-whatsapp.json").read_text())["escenarios"]
    if args.solo:
        datos = [e for e in datos if e["categoria"] in args.solo.split(",")]
    clave = next(
        linea.split("=", 1)[1].strip().strip("'\"")
        for linea in Path(args.clave_modelo_de).read_text().splitlines()
        if linea.startswith("DEEPSEEK_API_KEY=")
    )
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
           "CONVERSATION_MODEL_MODE": "real", "CONVERSATION_MODEL_API_KEY": clave,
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
        for i, escenario in enumerate(datos):
            r = correr(store, escenario, 10_000 + i)
            resultados.append(r)
            marca = "✗" if r["fallas"] else "✓"
            ultima = (r["pasos"][-1]["respuesta"] or "(sin respuesta)").splitlines()[0][:70]
            print(
                f"{marca} {r['id']} {r['categoria']:<15} {r['pasos'][0]['mensaje'][:50]!r} → {ultima!r}",
                flush=True,
            )
    finally:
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
    if args.salida:
        Path(args.salida).write_text(json.dumps(resultados, ensure_ascii=False, indent=1, default=str))
    sys.exit(1 if malos else 0)


if __name__ == "__main__":
    main()
