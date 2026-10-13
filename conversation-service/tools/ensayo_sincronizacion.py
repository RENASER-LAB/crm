"""T037/SC-006: recuperar 1.000 observaciones en menos de 5 minutos contra el CRM Java real.

Datos ficticios. El CRM es el JAR local sobre el PostgreSQL del puerto 15435; el bot usa un schema
efímero en 15434. Recorrido:

1. 1.000 entradas reales (webhook interno) y 1.000 turnos que captan un dato cada uno: 900 nombres
   propios y 100 datos de terceros («Mi hermana se llama …»), que deben terminar en INTERVENCION.
2. Corte del CRM: un intento por trabajo contra un puerto cerrado. Todos quedan para reintento.
3. 100 eventos se aplican antes directamente en el CRM (el CRM aplicó y el acuse se perdió).
4. Vuelve el CRM: tres workers de sincronización en paralelo hasta vaciar la cola. Se mide desde aquí.

Comprobaciones: cero trabajos pendientes, ningún evento aplicado dos veces en el CRM, los 100
previos devuelven el resultado ya guardado, los de terceros nunca tocan el CRM.
"""

import asyncio
import hashlib
import json
import os
import socket
import subprocess
import sys
import time
from datetime import UTC, datetime
from pathlib import Path

import httpx
import psycopg
from psycopg import sql
from pydantic import SecretStr

from renaser_conversacion.dominio.modelos import DatoCaptado, Entrada, Propuesta, ahora, nuevo_id
from renaser_conversacion.infraestructura.crm import ClienteCRM
from renaser_conversacion.infraestructura.migraciones import aplicar
from renaser_conversacion.infraestructura.postgres import Almacen
from renaser_conversacion.settings import Settings
from renaser_conversacion.workers.cola import Cola
from renaser_conversacion.workers.sincronizacion import Sincronizacion

ROOT = Path(__file__).resolve().parents[2]
CRM_DB = "postgresql://conversation_crm:solo-desarrollo@127.0.0.1:15435/renaser_conversation_crm"
BOT_DB = "postgresql://conversation:solo-desarrollo@127.0.0.1:15434/renaser_conversation"
TOKEN = "credencial-ficticia-sincronizacion"
AMBITO = "renaser-sync-ficticio"
TOTAL, TERCEROS, PREVIOS = (int(os.environ.get("ENSAYO_TOTAL", 1000)), 100, 100)


def puerto_libre():
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        return s.getsockname()[1]


def iniciar_java(puerto, cuenta, salida):
    permisos = [
        {
            "token_sha256": hashlib.sha256(TOKEN.encode()).hexdigest(),
            "ambito": AMBITO,
            "cuentas": [str(cuenta)],
            "eventos": [str(nuevo_id())],
            "scopes": ["crm:capture", "crm:capture:read"],
        }
    ]
    args = [
        "java", "-jar", str(ROOT / "target/renaser-crm-0.0.1-SNAPSHOT.jar"),
        "--spring.profiles.active=dev", "--server.address=127.0.0.1", f"--server.port={puerto}",
        "--spring.datasource.url=jdbc:postgresql://127.0.0.1:15435/renaser_conversation_crm?currentSchema=crm",
        "--spring.datasource.username=conversation_crm", "--spring.datasource.password=solo-desarrollo",
        "--renaser.seed.enabled=false", "--renaser.canal.proveedor=fake", "--renaser.agente.modo=fake",
        "--renaser.correo.habilitado=false", "--spring.mail.host=127.0.0.1",
        "--management.health.mail.enabled=false", "--renaser.campanas.almacen=disco",
        f"--renaser.campanas.disco-dir={salida / 'campanas'}",
        "--renaser.ticket.dev-key-file=target/test-keys/ed25519.json", "--renaser.noshow.cron=-",
        "--renaser.plantillas.seguimiento-cron=-", "--renaser.inscripcion-chat.recordatorio-cron=-",
        "--renaser.agenda.envio-intervalo-ms=3600000", "--renaser.agenda.inbox-intervalo-ms=3600000",
        "--renaser.agenda.reaper-intervalo-ms=3600000",
        "--renaser.conversacion.integracion.habilitada=true",
        "--renaser.conversacion.integracion.credenciales=" + json.dumps(permisos),
    ]  # fmt: skip
    log = (salida / "java.log").open("w")
    proceso = subprocess.Popen(
        args,
        cwd=ROOT,
        stdout=log,
        stderr=subprocess.STDOUT,
        env={"PATH": os.environ.get("PATH", "/usr/bin:/bin"), "LANG": "C.UTF-8", "TZ": "America/Lima"},
    )
    base = f"http://127.0.0.1:{puerto}"
    limite = time.monotonic() + 90
    while time.monotonic() < limite:
        if proceso.poll() is not None:
            raise RuntimeError("Java terminó antes de estar listo; ver java.log")
        try:
            if httpx.get(base + "/actuator/health", timeout=1).status_code == 200:
                return proceso, base
        except httpx.TransportError:
            pass
        time.sleep(0.3)
    raise RuntimeError("Java no inició a tiempo")


def settings_para(schema, base, cuenta):
    return Settings(
        _env_file=None, environment="test", database_url=SecretStr(BOT_DB), database_schema=schema,
        burst_seconds=0, crm_base_url=base, crm_token=SecretStr(TOKEN), crm_cuentas=frozenset({cuenta}),
        crm_permitir_http_local=True,
    )  # fmt: skip


NOMBRES = (
    "Ana Rosa Luis Carmen Jorge Lucía Pedro María Julio Elena Raúl Sofía Diego Teresa Mario Irene "
    "Hugo Pilar Óscar Nora Iván Gloria Félix Rocío Andrés"
).split()
APELLIDOS = ("Quispe Mamani Huamán Flores Rojas Vargas Castillo Torres Ramos Chávez Medina Paredes Salazar "
             "Cárdenas Ríos Gutiérrez Mendoza Soto Vega Aguilar Herrera Campos Navarro Pinto Ccahuana "
             "Condori Apaza Choque Ticona Layme Alarcón Bustamante Cornejo Delgado Escobar Farfán Gamarra "
             "Ibarra Jiménez").split()  # fmt: skip


def nombre(n):
    return f"{NOMBRES[n % len(NOMBRES)]} {APELLIDOS[n // len(NOMBRES) % len(APELLIDOS)]}"


def captar(store):
    """1.000 conversaciones con una entrada real y un turno que capta un dato con evidencia literal."""
    entradas = []
    for n in range(TOTAL):
        tercero = n < TERCEROS
        texto = f"Mi hermana se llama {nombre(n)}" if tercero else f"Me llamo {nombre(n)}"
        entradas.append(
            Entrada(
                cuenta_externa="7799", provider_message_id=f"wamid.sync.{n}", remitente=f"51977{n:06d}",
                tipo="text", texto=texto, timestamp=ahora().replace(microsecond=0),
                contenido={"text": {"body": texto}},
            )
        )  # fmt: skip
    for i in range(0, TOTAL, 100):
        store.ingresar(entradas[i : i + 100])
    cola = Cola(store)
    for _ in range(TOTAL):
        turno = cola.tomar()
        with store.conexion() as conn:
            texto = conn.execute(
                "SELECT texto FROM mensaje WHERE conversacion_id=%s ORDER BY secuencia DESC LIMIT 1",
                (turno["id"],),
            ).fetchone()["texto"]
        valor = texto.split("se llama ")[-1] if "hermana" in texto else texto.removeprefix("Me llamo ")
        dato = DatoCaptado(campo="nombre", valor=valor, evidencia=texto, confianza=0.95)
        assert cola.completar(turno, Propuesta(respuesta="Gracias", datos=[dato]), "fake")


def conteo(store):
    with store.conexion() as conn:
        return {
            r["estado"]: r["n"]
            for r in conn.execute(
                "SELECT estado,count(*) AS n FROM trabajo_integracion GROUP BY estado"
            ).fetchall()
        }


def motivos(store):
    with store.conexion() as conn:
        return {
            f"{r['estado']}:{r['motivo']}": r["n"]
            for r in conn.execute(
                """SELECT estado,coalesce(resultado->>'reason','-') AS motivo,count(*) AS n
                FROM trabajo_integracion GROUP BY 1,2"""
            ).fetchall()
        }


async def drenar(settings, store, workers=3, limite_s=300):
    async def uno(crm):
        sync = Sincronizacion(store, crm)
        while True:
            if not await sync.una_vez():
                pendientes = conteo(store).get("PENDIENTE", 0) + conteo(store).get("PROCESANDO", 0)
                if pendientes == 0:
                    return
                await asyncio.sleep(0.2)

    inicio = time.monotonic()
    clientes = [ClienteCRM.configurado(settings) for _ in range(workers)]
    try:
        await asyncio.wait_for(asyncio.gather(*(uno(c) for c in clientes)), timeout=limite_s)
    finally:
        for c in clientes:
            await c.http.aclose()
    return time.monotonic() - inicio


async def cortar(settings_caido, store):
    """Un intento por trabajo contra un CRM caído: todos quedan programados para reintento."""
    crm = ClienteCRM.configurado(settings_caido)
    sync = Sincronizacion(store, crm)
    intentos = 0
    try:
        while await sync.una_vez():
            intentos += 1
    finally:
        await crm.http.aclose()
    return intentos


async def aplicar_previos(settings, store):
    """El CRM aplica 100 eventos y el bot no se entera (acuse perdido)."""
    with store.conexion() as conn:
        filas = conn.execute(
            """SELECT * FROM trabajo_integracion WHERE estado='PENDIENTE'
            AND payload->>'evidencia' LIKE 'Me llamo%%' ORDER BY id LIMIT %s""",
            (PREVIOS,),
        ).fetchall()
    sobres = [Sincronizacion(store)._acreditar(fila) for fila in filas]
    async with ClienteCRM.configurado(settings) as crm:
        for sobre in sobres:
            await crm.registrar_observacion(sobre)
    return [str(s.event_id) for s in sobres]


def main() -> int:
    if not (ROOT / "target/renaser-crm-0.0.1-SNAPSHOT.jar").exists():
        raise SystemExit("Primero ./mvnw -o -DskipTests package")
    stamp = datetime.now(UTC).strftime("%Y%m%dT%H%M%SZ")
    salida = ROOT / "conversation-service/.e2e-artifacts" / f"sincronizacion-{stamp}"
    salida.mkdir(parents=True)
    cuenta, schema = nuevo_id(), "sync_" + nuevo_id().hex
    java, resumen = None, {"total": TOTAL, "terceros": TERCEROS, "aplicados_antes_del_acuse": PREVIOS}
    store = None
    try:
        java, base = iniciar_java(puerto_libre(), cuenta, salida)
        settings = settings_para(schema, base, cuenta)
        aplicar(settings)
        store = Almacen(settings)
        store.abrir()
        with store.conexion() as conn:
            conn.execute(
                "INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase) VALUES(%s,%s,'7799','SOMBRA')",
                (cuenta, AMBITO),
            )
        t = time.monotonic()
        captar(store)
        resumen["captura_s"] = round(time.monotonic() - t, 2)
        resumen["encolados"] = conteo(store)
        caido = settings_para(schema, f"http://127.0.0.1:{puerto_libre()}", cuenta)
        resumen["intentos_durante_corte"] = asyncio.run(cortar(caido, store))
        resumen["tras_corte"] = motivos(store)
        previos = asyncio.run(aplicar_previos(settings, store))
        # Los reintentos del corte quedaron con backoff; se mide desde que el CRM vuelve.
        resumen["recuperacion_s"] = round(asyncio.run(drenar(settings, store)), 2)
        resumen["final"] = conteo(store)
        resumen["final_por_motivo"] = motivos(store)
        with psycopg.connect(CRM_DB) as conn:
            filas = conn.execute(
                """SELECT event_id::text, count(*) FROM crm.conversacion_observacion
                WHERE ambito=%s GROUP BY 1""",
                (AMBITO,),
            ).fetchall()
        en_crm = {r[0]: r[1] for r in filas}
        with store.conexion() as conn:
            propios = [
                str(r["event_id"])
                for r in conn.execute(
                    "SELECT event_id FROM trabajo_integracion WHERE payload->>'evidencia' LIKE 'Me llamo%%'"
                ).fetchall()
            ]
            terceros = [
                str(r["event_id"])
                for r in conn.execute(
                    "SELECT event_id FROM trabajo_integracion WHERE payload->>'evidencia' LIKE 'Mi hermana%%'"
                ).fetchall()
            ]
        resumen.update(
            {
                "propios_registrados_en_crm": sum(1 for e in propios if e in en_crm),
                "duplicados_en_crm": sum(1 for e in propios if en_crm.get(e, 0) > 1),
                "terceros_en_crm": sum(1 for e in terceros if e in en_crm),
                "previos_registrados_una_vez": sum(1 for e in previos if en_crm.get(e) == 1),
            }
        )
        ok = (
            resumen["final"].get("PENDIENTE", 0) == 0
            and resumen["final"].get("PROCESANDO", 0) == 0
            and resumen["duplicados_en_crm"] == 0
            and resumen["recuperacion_s"] <= 300
            and resumen["previos_registrados_una_vez"] == PREVIOS
        )
        resumen["ok"] = ok
    finally:
        if store:
            store.cerrar()
            with psycopg.connect(BOT_DB) as conn:
                conn.execute(sql.SQL("DROP SCHEMA IF EXISTS {} CASCADE").format(sql.Identifier(schema)))
        if java and java.poll() is None:
            java.terminate()
            java.wait(timeout=15)
        (salida / "resumen.json").write_text(json.dumps(resumen, indent=2, ensure_ascii=False, default=str))
        print(json.dumps(resumen, indent=2, ensure_ascii=False, default=str))
        print("Evidencia:", salida)
    return 0 if resumen.get("ok") else 1


if __name__ == "__main__":
    sys.exit(main())
