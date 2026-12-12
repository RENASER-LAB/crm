"""Levanta la pila local de la prueba e2e de los grupos de WhatsApp (spec 013) y espera hasta que la apaguen.

CRM (JAR, perfil dev) -> 15435 · bot (API + worker, canal falso y motor falso) -> 15434 en un esquema efímero ·
consola con `ng serve` y proxy al CRM. Puertos libres, nunca 8080 ni 4200; nunca 5433 ni 5434. Se corre dentro
del candado de bases y puertos (lo hace correr-grupos.sh).

    conversation-service/.venv/bin/python e2e/playwright/pila-grupos.py --jar target/renaser-crm-0.0.1-SNAPSHOT.jar \\
        --llaves .keys/dev-ed25519.json --salida /ruta/pila.env

Escribe en --salida las variables que usa grupos.spec.ts (E2E_BASE_URL, E2E_API_URL, …) cuando todo responde.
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
# Cada valor se puede cambiar con su variable de entorno (para correr en una base propia y en otros puertos sin
# tocar una pila que ya esté en uso); sin ellas valen los de siempre.
PG_BOT = os.environ.get("E2E_BOT_PUERTO_PG", "15434")
PG_CRM = os.environ.get("E2E_CRM_PUERTO_PG", "15435")
NOMBRE_BOT_DB = os.environ.get("E2E_BOT_DB", "renaser_conversation")
NOMBRE_CRM_DB = os.environ.get("E2E_CRM_DB", "renaser_conversation_crm")
BOT_DB = f"postgresql://conversation:solo-desarrollo@127.0.0.1:{PG_BOT}/{NOMBRE_BOT_DB}"
CRM_DB = f"postgresql://conversation_crm:solo-desarrollo@127.0.0.1:{PG_CRM}/{NOMBRE_CRM_DB}"
P_CRM = int(os.environ.get("E2E_PUERTO_CRM", "18197"))
P_BOT = int(os.environ.get("E2E_PUERTO_BOT", "18121"))
P_CONSOLA = int(os.environ.get("E2E_PUERTO_CONSOLA", "18200"))
PNID, SECRETO = "111", "solo-desarrollo-firma"
OPERADOR, CLAVE_OPERADOR = "operador-e2e", "solo-desarrollo-e2e"
SCOPES_CRM = [
    "crm:knowledge:read", "crm:capture", "crm:capture:read", "crm:identity", "crm:operations",
    "crm:operations:read", "crm:records:read", "crm:attendance:read", "crm:tickets:read", "crm:projection",
    "crm:agente:write",
]  # fmt: skip


def propiedades_seguimiento(cuenta) -> list[str]:
    """Con E2E_SEGUIMIENTO=1 (seguimiento.spec.ts, spec 031): el CRM envía por el bot a ese número, el analista es el falso y
    el diario de calificación corre cada 2 s (con su candado de 30 s); el de lectura queda apagado. Va aparte de
    E2E_CRM_EXTRA porque el cron lleva espacios."""
    if not os.environ.get("E2E_SEGUIMIENTO"):
        return []
    numeros = json.dumps([{"phone_number_id": PNID, "account_id": str(cuenta), "fase": "NUEVO"}])
    return [
        f"--renaser.meta.phone-number-id={PNID}", "--renaser.conversacion.envios.habilitado=true",
        "--renaser.conversacion.envios.ambito=renaser", "--renaser.conversacion.envios.numeros=" + numeros,
        "--renaser.conversacion.envios.permitir-http-local=true", "--renaser.seguimiento.habilitado=true",
        "--renaser.seguimiento.cron-calificacion=*/2 * * * * *", "--renaser.seguimiento.cron-lectura=-",
        "--renaser.seguimiento.intervalo=1s",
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


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--jar", required=True)
    parser.add_argument("--llaves", required=True)
    parser.add_argument("--salida", required=True, help="archivo donde se escriben las variables de la pila")
    parser.add_argument("--registros", required=True, help="carpeta de los registros de cada proceso")
    args = parser.parse_args()
    registros = Path(args.registros)
    registros.mkdir(parents=True, exist_ok=True)
    sys.path.insert(0, str(CS / "src"))
    from renaser_conversacion.dominio.modelos import ahora, nuevo_id
    from renaser_conversacion.infraestructura.autenticacion import Autenticacion
    from renaser_conversacion.dominio.presupuesto import Presupuestos
    from renaser_conversacion.infraestructura.postgres import Almacen
    from renaser_conversacion.settings import Settings

    cuenta = nuevo_id()
    esquema = "e2e_grupos_" + uuid.uuid4().hex[:8]
    token_crm, token_consola = secrets.token_urlsafe(24), secrets.token_urlsafe(32)
    llaves = json.loads(Path(args.llaves).read_text())
    permisos = [{"token_sha256": hashlib.sha256(token_crm.encode()).hexdigest(), "ambito": "renaser",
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
         f"--spring.datasource.url=jdbc:postgresql://127.0.0.1:{PG_CRM}/{NOMBRE_CRM_DB}?currentSchema=crm",
         "--spring.datasource.username=conversation_crm", "--spring.datasource.password=solo-desarrollo",
         "--renaser.seed.enabled=false", "--renaser.gestion-eventos=true", "--renaser.canal.proveedor=fake",
         # Modo del agente: fake salvo que la prueba pida http (correr-agentes.sh). Repetir la bandera en E2E_CRM_EXTRA no
         # sirve: Spring junta los dos valores («fake,http») y no arranca.
         f"--renaser.agente.modo={os.environ.get('E2E_AGENTE_MODO', 'fake')}", "--renaser.correo.habilitado=false",
         "--management.health.mail.enabled=false", "--renaser.campanas.almacen=disco",
         f"--renaser.ticket.private-key={llaves['privateKey']}",
         f"--renaser.ticket.public-key={llaves['publicKey']}", "--renaser.noshow.cron=-",
         "--renaser.plantillas.seguimiento-cron=-", "--renaser.conversacion.integracion.habilitada=true",
         # Núcleo de pagos (spec 018) con el simulador, para pago-con-crm.spec.ts. Nunca en producción.
         "--renaser.pagos.simulador.habilitado=true",
         "--renaser.pagos.secreto-simulador-e2e=secreto-de-ensayo-e2e",
         "--renaser.conversacion.integracion.credenciales=" + json.dumps(permisos),
         f"--renaser.conversacion.envios.base-url=http://127.0.0.1:{P_BOT}",
         f"--renaser.conversacion.envios.token={token_consola}",
         # Coach (spec 043, coach.spec.ts): habilitado, pero cada marca nace con sus interruptores apagados. El informe se programa y
         # la medición de las 48 h corre cada minuto (en producción: lunes a las 7:00 y cada hora).
         # El código (c:…) de una campaña solo se reconoce con renaser.campanas.bot, como en producción.
         # Difusión con plantilla (spec 046, difusiones.spec.ts): nace apagada en producción; en el ensayo, encendida.
         "--renaser.difusiones.habilitado=true",
         "--renaser.campanas.bot=true", "--renaser.coach.habilitado=true", "--renaser.coach.cron-informe=0 * * * * *", "--renaser.coach.intervalo=2s",
         "--renaser.experimentos.cron-medicion=0 * * * * *",
         # Propiedades extra del CRM que pide una prueba (p. ej. E2E_CRM_EXTRA="--renaser.campanas.bot=true").
         *propiedades_seguimiento(cuenta),
         *os.environ.get("E2E_CRM_EXTRA", "").split()],
        stdout=abrir("crm"), stderr=subprocess.STDOUT, cwd=RAIZ,
    ))  # fmt: skip
    env = {**os.environ, "CONVERSATION_DATABASE_URL": BOT_DB, "CONVERSATION_DATABASE_SCHEMA": esquema,
           "CONVERSATION_MODEL_MODE": "fake", "CONVERSATION_CHANNEL_MODE": "fake",
           "CONVERSATION_META_APP_SECRET": SECRETO, "CONVERSATION_BURST_SECONDS": "0",
           "CONVERSATION_CRM_BASE_URL": f"http://127.0.0.1:{P_CRM}", "CONVERSATION_CRM_PERMITIR_HTTP_LOCAL": "true",
           "CONVERSATION_CRM_TOKEN": token_crm, "CONVERSATION_CRM_CUENTAS": json.dumps([str(cuenta)]),
           "CONVERSATION_CONSOLA_TOKEN": token_consola,
           # Alertas al equipo (spec 042): en modo «falso» se registran sin enviar nada a ningún teléfono.
           "CONVERSATION_ALERTAS_MODO": "falso",
           # Coach (spec 043): el juez falso en proceso, sin red ni costo.
           "CONVERSATION_COACH_MODO": "falso",
           # Varios números (spec 025): la clave que cifra el token de cada número que se conecta.
           "CONVERSATION_CLAVE_TOKENS": base64.b64encode(os.urandom(32)).decode(),
           "CONVERSATION_GRUPO_WHATSAPP_URL": "https://chat.whatsapp.com/PruebaLocal1234567890",
           "PYDANTIC_AI_NO_BANNER": "1"}  # fmt: skip
    py = str(CS / ".venv/bin/python")
    esperar(f"http://127.0.0.1:{P_CRM}/actuator/health/liveness", 120)
    os.environ.update(env)
    subprocess.run([py, "-m", "renaser_conversacion.infraestructura.migraciones"], env=env, check=True, cwd=CS)
    store = Almacen(Settings())
    store.abrir()
    with store.conexion() as conn:
        conn.execute(
            "INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase,principal,nombre,numero_visible) "
            "VALUES(%s,'renaser',%s,'NUEVO',true,'Renaser','51928439930')",
            (cuenta, PNID),
        )
    if os.environ.get("E2E_PLANTILLAS"):
        # Spec 049: plantillas de trámite ya aprobadas en la cuenta, «nombre:variables» separadas por comas.
        with store.conexion() as conn:
            for nombre, cuantas in (p.split(":") for p in os.environ["E2E_PLANTILLAS"].split(",")):
                conn.execute(
                    "INSERT INTO plantilla_autorizada(id,ambito,cuenta_id,nombre,idioma,estado,finalidad,variables,"
                    "fuente,valid_until) VALUES(%s,'renaser',%s,%s,'es','APROBADA','TRAMITE',%s,'e2e',%s)",
                    (nuevo_id(), cuenta, nombre, [str(i + 1) for i in range(int(cuantas))], ahora() + timedelta(days=1)),
                )
    if os.environ.get("E2E_SEGUIMIENTO") or os.environ.get("E2E_PLANTILLAS"):
        # El calendario de contacto abierto todo el día: el envío del seguimiento no depende de la hora de la corrida.
        with store.conexion() as conn:
            conn.execute(
                "INSERT INTO calendario_contacto(cuenta_id,hora_inicio,hora_fin,tope_transaccional_dia) "
                "VALUES(%s,'00:00','23:59',20) ON CONFLICT (cuenta_id) DO UPDATE SET hora_inicio='00:00', "
                "hora_fin='23:59', tope_transaccional_dia=20",
                (cuenta,),
            )
    Presupuestos(store).configurar(
        "renaser", "modelo", ahora() - timedelta(minutes=1), ahora() + timedelta(days=1), Decimal("3"), "e2e"
    )
    Autenticacion(store).alta_operador(
        "renaser", OPERADOR, CLAVE_OPERADOR, ["chat:read", "chat:send", "chat:assign", "metrics:read"], [cuenta]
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
            f"E2E_USUARIO={OPERADOR}",
            f"E2E_CLAVE={CLAVE_OPERADOR}",
            f"E2E_CUENTA_EXTERNA={PNID}",
            f"E2E_SECRETO_META={SECRETO}",
            f"E2E_TOKEN_CRM={token_crm}",
            f"E2E_CUENTA_ID={cuenta}",
            # Para sembrar a mano lo que no se puede por HTTP (cierre.spec.ts: la elección de pago de una captura).
            f"E2E_BOT_DB_URL={BOT_DB}",
            f"E2E_BOT_ESQUEMA={esquema}",
            f"E2E_CRM_DB_URL={CRM_DB}",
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
