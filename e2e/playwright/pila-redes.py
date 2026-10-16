"""Levanta la pila local COMPLETA del recorrido de redes (spec 014) y espera hasta que la apaguen.

CRM (JAR, perfil dev, automatizaciones en `fake`) -> 15435 · bot (API + worker) y portero (canales falsos) -> 15434 en
un esquema efímero · consola con `ng serve`. Puertos libres, nunca 8080 ni 4200; nunca 5433 ni 5434. Se corre dentro del
candado de bases y puertos (lo hace correr-redes.sh).

El CRM y el portero son los de verdad y hablan entre sí de verdad: catálogo (credencial cifrada con la clave de
tránsito), sobre de contactos/interacciones/vínculos, y el bot y el portero se hablan por HTTP. Solo Meta es falso:
el CRM con su `FalsoOAuthMeta` y el portero con `PORTERO_CANALES=falsos` (no sale nada a internet).

    conversation-service/.venv/bin/python e2e/playwright/pila-redes.py --jar target/renaser-crm-0.0.1-SNAPSHOT.jar \\
        --llaves .keys/dev-ed25519.json --salida /ruta/pila.env --registros /ruta/registros
"""

import argparse
import base64
import hashlib
import json
import os
import secrets
import signal
import subprocess
import sys
import time
import uuid
from datetime import timedelta
from decimal import Decimal
from pathlib import Path

import httpx
import psycopg
from psycopg import sql

RAIZ = Path(__file__).resolve().parents[2]
CS = RAIZ / "conversation-service"
BOT_DB = "postgresql://conversation:solo-desarrollo@127.0.0.1:15434/renaser_conversation"
CRM_DB = "postgresql://conversation_crm:solo-desarrollo@127.0.0.1:15435/renaser_conversation_crm"
P_CRM, P_BOT, P_PORTERO, P_CONSOLA = 18297, 18221, 18211, 18300
PNID, SECRETO = "111", "solo-desarrollo-firma"
AMBITO = os.environ.get("PILA_AMBITO", "renaser")  # los e2e de postulantes (011) esperan `renaser-demo`
NUMERO_WA = "51999000111"
SECRETO_IG = "secreto-instagram-e2e"
VERIFICACION = "verificacion-e2e"
OPERADOR, CLAVE_OPERADOR = "operador-e2e", "solo-desarrollo-e2e"
SCOPES_CRM = [
    "crm:knowledge:read", "crm:capture", "crm:capture:read", "crm:identity", "crm:operations",
    "crm:operations:read", "crm:records:read", "crm:attendance:read", "crm:tickets:read", "crm:projection",
]  # fmt: skip


def esperar(url: str, segundos: int, fragmento: str | None = None) -> None:
    for _ in range(segundos * 2):
        try:
            r = httpx.get(url, timeout=2)
            if r.status_code == 200 and (fragmento is None or fragmento in r.text):
                return
        except httpx.HTTPError:
            pass
        time.sleep(0.5)
    raise SystemExit(f"no respondió {url}")


def b64_32() -> str:
    return base64.b64encode(secrets.token_bytes(32)).decode()


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--jar", required=True)
    parser.add_argument("--llaves", required=True)
    parser.add_argument("--salida", required=True)
    parser.add_argument("--registros", required=True)
    args = parser.parse_args()
    registros = Path(args.registros)
    registros.mkdir(parents=True, exist_ok=True)
    sys.path.insert(0, str(CS / "src"))
    from renaser_conversacion.dominio.modelos import ahora, nuevo_id
    from renaser_conversacion.dominio.presupuesto import Presupuestos
    from renaser_conversacion.infraestructura.autenticacion import Autenticacion
    from renaser_conversacion.infraestructura.postgres import Almacen
    from renaser_conversacion.settings import Settings

    cuenta = nuevo_id()
    esquema = "e2e_redes_" + uuid.uuid4().hex[:8]
    token_crm, token_consola = secrets.token_urlsafe(24), secrets.token_urlsafe(32)
    servicio, token_portero_bot = secrets.token_urlsafe(32), secrets.token_urlsafe(32)
    clave_transito, clave_cifrado = b64_32(), b64_32()
    llaves = json.loads(Path(args.llaves).read_text())
    permisos = [{"token_sha256": hashlib.sha256(token_crm.encode()).hexdigest(), "ambito": AMBITO,
                 "cuentas": [str(cuenta)], "eventos": "*", "scopes": SCOPES_CRM}]  # fmt: skip
    procesos: list[subprocess.Popen] = []

    def abrir(nombre):
        return open(registros / f"{nombre}.log", "w")

    def apagar(*_):
        for p in procesos:
            p.terminate()
        for p in procesos:
            try:
                p.wait(timeout=30)
            except subprocess.TimeoutExpired:
                p.kill()
        with psycopg.connect(BOT_DB) as conn:
            conn.execute(sql.SQL("DROP SCHEMA IF EXISTS {} CASCADE").format(sql.Identifier(esquema)))
        sys.exit(0)

    signal.signal(signal.SIGTERM, apagar)
    signal.signal(signal.SIGINT, apagar)

    with psycopg.connect(CRM_DB) as conn:
        conn.execute("DROP SCHEMA IF EXISTS crm CASCADE")
    procesos.append(subprocess.Popen(
        ["java", "-jar", args.jar, "--spring.profiles.active=dev", "--server.address=127.0.0.1",
         f"--server.port={P_CRM}",
         "--spring.datasource.url=jdbc:postgresql://127.0.0.1:15435/renaser_conversation_crm?currentSchema=crm",
         "--spring.datasource.username=conversation_crm", "--spring.datasource.password=solo-desarrollo",
         "--renaser.seed.enabled=false", "--renaser.gestion-eventos=true", "--renaser.canal.proveedor=fake",
         "--renaser.agente.modo=fake", "--renaser.correo.habilitado=false",
         "--management.health.mail.enabled=false", "--renaser.campanas.almacen=disco",
         f"--renaser.campanas.whatsapp.numero={NUMERO_WA}",
         f"--renaser.ticket.private-key={llaves['privateKey']}",
         f"--renaser.ticket.public-key={llaves['publicKey']}", "--renaser.noshow.cron=-",
         "--renaser.plantillas.seguimiento-cron=-", "--renaser.conversacion.integracion.habilitada=true",
         "--renaser.conversacion.integracion.credenciales=" + json.dumps(permisos),
         f"--renaser.conversacion.envios.base-url=http://127.0.0.1:{P_BOT}",
         f"--renaser.conversacion.envios.token={token_consola}",
         "--renaser.redes.automatizacion.modo=fake",
         f"--renaser.redes.automatizacion.clave-cifrado={clave_cifrado}",
         f"--renaser.redes.automatizacion.clave-transito={clave_transito}",
         f"--renaser.redes.automatizacion.servicio-token={servicio}",
         f"--renaser.redes.automatizacion.portero-token={servicio}",
         f"--renaser.redes.automatizacion.portero-url=http://127.0.0.1:{P_PORTERO}",
         "--renaser.redes.automatizacion.salud-cron=-"],
        stdout=abrir("crm"), stderr=subprocess.STDOUT, cwd=RAIZ,
    ))  # fmt: skip
    env = {**os.environ, "CONVERSATION_DATABASE_URL": BOT_DB, "CONVERSATION_DATABASE_SCHEMA": esquema,
           "CONVERSATION_MODEL_MODE": "fake", "CONVERSATION_CHANNEL_MODE": "fake",
           "CONVERSATION_META_APP_SECRET": SECRETO, "CONVERSATION_BURST_SECONDS": "0",
           "CONVERSATION_CRM_BASE_URL": f"http://127.0.0.1:{P_CRM}", "CONVERSATION_CRM_PERMITIR_HTTP_LOCAL": "true",
           "CONVERSATION_CRM_TOKEN": token_crm, "CONVERSATION_CRM_CUENTAS": json.dumps([str(cuenta)]),
           "CONVERSATION_CONSOLA_TOKEN": token_consola,
           "CONVERSATION_GRUPO_WHATSAPP_URL": "https://chat.whatsapp.com/PruebaLocal1234567890",
           "CONVERSATION_WHATSAPP_NUMERO": NUMERO_WA,
           "PORTERO_URL": f"http://127.0.0.1:{P_PORTERO}", "PORTERO_SERVICIO_TOKEN": servicio,
           "PORTERO_PLAZO_ACUSE_S": "120", "CONVERSATION_EX_MODE": "fake",
           "PYDANTIC_AI_NO_BANNER": "1"}  # fmt: skip
    py = str(CS / ".venv/bin/python")
    esperar(f"http://127.0.0.1:{P_CRM}/actuator/health/liveness", 120)
    os.environ.update(env)
    subprocess.run([py, "-m", "renaser_conversacion.infraestructura.migraciones"], env=env, check=True, cwd=CS)
    store = Almacen(Settings())
    store.abrir()
    with store.conexion() as conn:
        conn.execute(
            "INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase) VALUES(%s,%s,%s,'NUEVO')", (cuenta, AMBITO, PNID)
        )
    Presupuestos(store).configurar(
        AMBITO, "modelo", ahora() - timedelta(minutes=1), ahora() + timedelta(days=1), Decimal("3"), "e2e"
    )
    Autenticacion(store).alta_operador(
        AMBITO, OPERADOR, CLAVE_OPERADOR, ["chat:read", "chat:send", "chat:assign", "metrics:read"], [cuenta]
    )
    store.cerrar()
    procesos.append(subprocess.Popen(
        [str(CS / ".venv/bin/uvicorn"), "renaser_conversacion.api.app:app", "--port", str(P_BOT),
         "--log-level", "warning"], env=env, cwd=CS, stdout=abrir("bot-api"), stderr=subprocess.STDOUT,
    ))  # fmt: skip
    procesos.append(subprocess.Popen(
        [py, "-m", "renaser_conversacion.workers.main"], env=env, cwd=CS, stdout=abrir("bot-worker"),
        stderr=subprocess.STDOUT,
    ))  # fmt: skip
    esperar(f"http://127.0.0.1:{P_BOT}/health/ready", 40)

    env_portero = {**env, "PORTERO_PUERTO": str(P_PORTERO), "PORTERO_BOT_URL": f"http://127.0.0.1:{P_BOT}",
                   "PORTERO_BOT_TOKEN": token_portero_bot, "CRM_CATALOGO_URL": f"http://127.0.0.1:{P_CRM}",
                   "REDES_CLAVE_TRANSITO": clave_transito, "META_APP_SECRET_IG": SECRETO_IG,
                   "META_APP_SECRET_FB": "secreto-facebook-e2e", "META_WEBHOOK_VERIFY_TOKEN": VERIFICACION,
                   "PORTERO_CANALES": "falsos", "PORTERO_AMBITO": AMBITO}  # fmt: skip
    procesos.append(subprocess.Popen(
        [py, "-m", "renaser_conversacion.portero"], env=env_portero, cwd=CS, stdout=abrir("portero"),
        stderr=subprocess.STDOUT,
    ))  # fmt: skip
    esperar(f"http://127.0.0.1:{P_PORTERO}/salud", 40)

    proxy = registros / "proxy.conf.json"
    proxy.write_text(json.dumps({"/api": {"target": f"http://127.0.0.1:{P_CRM}", "secure": False, "changeOrigin": True}}))
    procesos.append(subprocess.Popen(
        ["npx", "ng", "serve", "--port", str(P_CONSOLA), "--host", "127.0.0.1", "--proxy-config", str(proxy)],
        cwd=RAIZ / "crm-ui", stdout=abrir("consola"), stderr=subprocess.STDOUT,
    ))  # fmt: skip
    esperar(f"http://127.0.0.1:{P_CONSOLA}/", 240)

    Path(args.salida).write_text(
        "\n".join([
            f"E2E_BASE_URL=http://127.0.0.1:{P_CONSOLA}",
            f"E2E_API_URL=http://127.0.0.1:{P_BOT}",
            f"E2E_CRM_URL=http://127.0.0.1:{P_CRM}",
            f"E2E_PORTERO_URL=http://127.0.0.1:{P_PORTERO}",
            f"E2E_SECRETO_IG={SECRETO_IG}",
            f"E2E_VERIFICACION={VERIFICACION}",
            f"E2E_NUMERO_WA={NUMERO_WA}",
            f"E2E_USUARIO={OPERADOR}",
            f"E2E_CLAVE={CLAVE_OPERADOR}",
            f"E2E_CUENTA_EXTERNA={PNID}",
            f"E2E_SECRETO_META={SECRETO}",
            f"E2E_BOT_DB_ESQUEMA={esquema}",
        ]) + "\n"
    )
    print("pila lista", flush=True)
    while True:
        time.sleep(1)
        for p in procesos:
            if p.poll() is not None:
                print(f"un proceso terminó con {p.returncode}", flush=True)
                apagar()


if __name__ == "__main__":
    main()
