"""T050: ensayo local del corte LEGADO → SOMBRA → PREPARADO → NUEVO → RETORNO de un número.

Todo es ficticio y local: el CRM es el JAR sobre el PostgreSQL de ensayo (15435), el servicio de
conversación usa un schema efímero de 15434, el canal de Java es el gateway fake y el de Python es
MetaFake. No hay número real, ni Meta, ni modelo de pago. Cada fase arranca Java con la fase del
número en `renaser.conversacion.envios.numeros` (el cambio de fase es un cambio de configuración).

En cada fase se disparan envíos representativos de Java:
  - respuesta del bot: un mensaje «(slug)» por el webhook firmado de Java → la inscripción por chat
    contesta (origen INSCRIPCION, texto);
  - recordatorio de inscripción a medias: el mismo pendiente, pasados unos segundos;
  - agenda: una inscripción por la API de operaciones → confirmación (plantilla de agenda).

Comprobaciones: un solo emisor por envío lógico (gateway fake de Java vs. envíos ACEPTADO de
Python con MetaFake); SOMBRA reflejada y nunca despachada; NUEVO nunca llega al gateway de Java;
drenaje antes de RETORNO sin pérdidas ni duplicados; RETORNO vuelve a Java.
"""

import hashlib
import hmac
import json
import os
import socket
import subprocess
import sys
import threading
import time
from datetime import UTC, datetime, timedelta
from pathlib import Path

import httpx
import psycopg
import uvicorn
from psycopg import sql
from pydantic import SecretStr

from renaser_conversacion.api.app import crear_app
from renaser_conversacion.dominio.modelos import ahora, nuevo_id
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.infraestructura.migraciones import aplicar
from renaser_conversacion.infraestructura.postgres import Almacen
from renaser_conversacion.settings import Settings
from renaser_conversacion.workers.envios import Despachador

ROOT = Path(__file__).resolve().parents[2]
JAR = ROOT / "target/renaser-crm-0.0.1-SNAPSHOT.jar"
CRM_DB = "postgresql://conversation_crm:solo-desarrollo@127.0.0.1:15435/renaser_conversation_crm"
BOT_DB = "postgresql://conversation:solo-desarrollo@127.0.0.1:15434/renaser_conversation"
AMBITO = "renaser-corte-ficticio"
PNID = "7700" + str(int(time.time()))[-6:]
SECRETO_JAVA = "secreto-ficticio-ensayo-corte"
TOKEN_CRM = "credencial-ficticia-corte-crm"
FASES = ["LEGADO", "SOMBRA", "PREPARADO", "NUEVO", "RETORNO"]
_CLAVES = ROOT / "target/test-keys/ed25519.json"
CLAVES = json.loads(_CLAVES.read_text()) if _CLAVES.exists() else {}


def puerto_libre():
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        return s.getsockname()[1]


def esperar(condicion, limite=40, paso=0.5):
    fin = time.monotonic() + limite
    while time.monotonic() < fin:
        valor = condicion()
        if valor:
            return valor
        time.sleep(paso)
    return condicion()


class Java:
    def __init__(self, salida, cuenta, evento, fase, base_bot, token_bot, tras):
        self.puerto = puerto_libre()
        self.base = f"http://127.0.0.1:{self.puerto}"
        permisos = [
            {
                "token_sha256": hashlib.sha256(TOKEN_CRM.encode()).hexdigest(),
                "ambito": AMBITO,
                "cuentas": [str(cuenta)],
                "eventos": [str(evento)],
                "scopes": ["crm:operations", "crm:operations:read"],
            }
        ]
        numeros = [{"phone_number_id": PNID, "account_id": str(cuenta), "fase": fase}]
        args = [
            "java", "-jar", str(JAR),
            "--spring.profiles.active=ensayo", "--server.address=127.0.0.1", f"--server.port={self.puerto}",
            "--spring.datasource.url=jdbc:postgresql://127.0.0.1:15435/renaser_conversation_crm?currentSchema=crm",
            "--spring.datasource.username=conversation_crm", "--spring.datasource.password=solo-desarrollo",
            "--renaser.seed.enabled=false", "--renaser.canal.proveedor=fake", "--renaser.agente.modo=fake",
            # Perfil propio (ni dev ni demo): fuentes reales de P2 (contexto, QR), como en producción,
            # con canal y agente falsos. El stub en memoria de dev no programaría la agenda.
            "--renaser.correo.habilitado=false", "--spring.mail.host=127.0.0.1",
            "--management.health.mail.enabled=false", "--renaser.campanas.almacen=disco",
            f"--renaser.campanas.disco-dir={salida / 'campanas'}",
            # Claves de ticket de prueba del repositorio (target/test-keys), pasadas explícitas.
            f"--renaser.ticket.private-key={CLAVES['privateKey']}",
            f"--renaser.ticket.public-key={CLAVES['publicKey']}",
            "--renaser.noshow.cron=-",
            "--renaser.plantillas.seguimiento-cron=-",
            "--renaser.inscripcion-chat.recordatorio-cron=*/2 * * * * *",
            f"--renaser.inscripcion-chat.recordatorio-tras={tras}",
            "--renaser.agenda.envio-intervalo-ms=500", "--renaser.agenda.inbox-intervalo-ms=300",
            "--renaser.agenda.reaper-intervalo-ms=3600000",
            f"--renaser.meta.app-secret={SECRETO_JAVA}", f"--renaser.meta.phone-number-id={PNID}",
            "--renaser.conversacion.integracion.habilitada=true",
            "--renaser.conversacion.integracion.credenciales=" + json.dumps(permisos),
            "--renaser.conversacion.envios.habilitado=true",
            f"--renaser.conversacion.envios.ambito={AMBITO}",
            "--renaser.conversacion.envios.numeros=" + json.dumps(numeros),
            f"--renaser.conversacion.envios.base-url={base_bot}",
            f"--renaser.conversacion.envios.token={token_bot}",
            "--renaser.conversacion.envios.permitir-http-local=true",
        ]  # fmt: skip
        self.log_path = salida / f"java-{fase.lower()}.log"
        self.log = self.log_path.open("w")
        self.proceso = subprocess.Popen(
            args, cwd=ROOT, stdout=self.log, stderr=subprocess.STDOUT,
            env={"PATH": os.environ.get("PATH", "/usr/bin:/bin"), "LANG": "C.UTF-8", "TZ": "America/Lima"},
        )  # fmt: skip

    def listo(self):
        fin = time.monotonic() + 120
        while time.monotonic() < fin:
            if self.proceso.poll() is not None:
                raise RuntimeError(f"Java terminó antes de estar listo; ver {self.log_path}")
            try:
                if httpx.get(self.base + "/actuator/health", timeout=1).status_code == 200:
                    return self
            except httpx.TransportError:
                pass
            time.sleep(0.4)
        raise RuntimeError("Java no inició a tiempo")

    def detener(self):
        if self.proceso.poll() is None:
            self.proceso.terminate()
            self.proceso.wait(timeout=30)
        self.log.close()


def webhook(base, secreto, telefono, texto, phone_id=PNID):
    wamid = "wamid.corte." + nuevo_id().hex
    raw = json.dumps(
        {
            "object": "whatsapp_business_account",
            "entry": [{"id": "WABA", "changes": [{"field": "messages", "value": {
                "messaging_product": "whatsapp",
                "metadata": {"display_phone_number": "15550000000", "phone_number_id": phone_id},
                "contacts": [{"profile": {"name": "Persona ficticia"}, "wa_id": telefono}],
                "messages": [{"from": telefono, "id": wamid, "timestamp": str(int(time.time())),
                              "type": "text", "text": {"body": texto}}],
            }}]}],
        }
    ).encode()  # fmt: skip
    firma = "sha256=" + hmac.new(secreto.encode(), raw, hashlib.sha256).hexdigest()
    r = httpx.post(
        base + "/webhooks/whatsapp",
        content=raw,
        headers={"X-Hub-Signature-256": firma, "Content-Type": "application/json"},
        timeout=10,
    )
    assert r.status_code == 200, (r.status_code, r.text)
    return wamid


def inscribir(java, cuenta, evento, dia, telefono):
    """Alta por la API de operaciones (credencial del ensayo): dispara la agenda de confirmación."""
    momento = datetime.now(UTC).replace(microsecond=0).isoformat().replace("+00:00", "Z")
    sujeto = {
        "account_id": str(cuenta), "interlocutor": telefono, "conversation_id": str(nuevo_id()),
        "message_id": str(nuevo_id()), "provider_message_id": "wamid.alta." + nuevo_id().hex,
        "occurred_at": momento, "evidence_hash": "b" * 64,
    }  # fmt: skip
    cuerpo = {
        "operation_id": str(nuevo_id()),
        "subject_ref": sujeto,
        "request_evidence": "Sí, acepto la inscripción ficticia",
        "expires_at": (datetime.now(UTC) + timedelta(minutes=5)).isoformat().replace("+00:00", "Z"),
        "correlation_id": str(nuevo_id()),
        "operation": {
            "type": "INSCRIBIR", "nombre": "Persona Ficticia", "evento_id": str(evento), "dias": [str(dia)],
            "consentimiento": {"texto": "Autorizo la entrada y recordatorios de esta sesión ficticia.",
                               "version": "ensayo-corte-v1", "occurred_at": momento, "origen": "WHATSAPP",
                               "message_id": sujeto["message_id"]},
        },
    }  # fmt: skip
    r = httpx.post(
        java.base + "/api/integraciones/conversacion/v1/operaciones",
        json=cuerpo,
        headers={"Authorization": "Bearer " + TOKEN_CRM, "Idempotency-Key": cuerpo["operation_id"]},
        timeout=15,
    )
    assert r.status_code == 200 and r.json()["estado"] == "APLICADA", r.text
    return r.json()


def recordatorio_vencido(telefono, dia, evento):
    """Fija vencido un recordatorio de la agenda real del inscrito (no se espera a 2 h del evento).

    La fila es la que programaría AgendaService con recordatorios_min; el EnvioEjecutor real la
    construye (contexto P2, configuración y parámetros) y la manda por MensajeriaSaliente.
    """
    with psycopg.connect(CRM_DB) as con:
        con.execute(
            """INSERT INTO crm.envio_programado(id,asistente_id,dia_evento_id,evento_id,plantilla,offset_min,
            send_at,momento_logico,estado,creado_en,ticket_id)
            SELECT %s,a.id,%s,%s,'recordatorio_evento',-120,now(),now(),'PENDIENTE',now(),
            '00000000-0000-0000-0000-000000000000' FROM crm.asistente a WHERE a.telefono_normalizado=%s""",
            (nuevo_id(), dia, evento, "+" + telefono),
        )


def agenda_qr_y_encuesta(telefono, dia, evento):
    """Filas vencidas de entrada_evento (PNG que dibuja P2 del ticket) y encuesta_post_evento.

    El ticket se emite aquí con un token ficticio: lo que se ensaya es la entrega del PNG por el
    servicio nuevo, no la firma del token (cubierta por las pruebas de P2).
    """
    ticket = nuevo_id()
    with psycopg.connect(CRM_DB) as con:
        con.execute(
            """INSERT INTO crm.ticket_checkin(id,asistente_id,dia_evento_id,token,emitido_en,expira_en)
            SELECT %s,a.id,%s,%s,now(),now()+interval '7 days' FROM crm.asistente a
            WHERE a.telefono_normalizado=%s""",
            (ticket, dia, "token-ficticio-" + ticket.hex, "+" + telefono),
        )
        for plantilla in ("entrada_evento", "encuesta_post_evento"):
            con.execute(
                """INSERT INTO crm.envio_programado(id,asistente_id,dia_evento_id,evento_id,plantilla,
                offset_min,send_at,momento_logico,estado,creado_en,ticket_id)
                SELECT %s,a.id,%s,%s,%s,0,now(),now(),'PENDIENTE',now(),%s FROM crm.asistente a
                WHERE a.telefono_normalizado=%s""",
                (nuevo_id(), dia, evento, plantilla, ticket, "+" + telefono),
            )


def salidas_java(desde, telefonos):
    """Lo que salió por el gateway de Java (ids `fake.`) y lo que Java delegó (otro id)."""
    with psycopg.connect(CRM_DB) as con:
        filas = con.execute(
            """SELECT telefono_normalizado, coalesce(plantilla, tipo), estado, provider_message_id, origen,
            coalesce(motivo, error, '') FROM crm.whatsapp_outbox
            WHERE creado_en >= %s AND telefono_normalizado = ANY(%s) ORDER BY creado_en""",
            (desde, ["+" + t for t in telefonos]),
        ).fetchall()
    return [
        {"telefono": f[0], "que": f[1], "estado": f[2], "provider": f[3], "origen": f[4], "motivo": f[5]}
        for f in filas
    ]


def envios_bot(store, telefonos):
    with store.conexion() as con:
        filas = con.execute(
            """SELECT i.interlocutor, e.origen, e.estado, e.motivo, e.provider_id, e.idempotency_key,
            e.contenido->>'type' AS tipo, e.contenido->>'name' AS plantilla,
            e.contenido->'header_image'->>'private_media_id' AS medio
            FROM envio e JOIN conversacion c ON c.id=e.conversacion_id
            JOIN identidad_canal i ON i.id=c.identidad_id WHERE i.interlocutor = ANY(%s)
            ORDER BY e.created_at""",
            (telefonos,),
        ).fetchall()
    return [dict(f) for f in filas]


def despachar(store, canal):
    n = 0
    while Despachador(store, canal).una_vez():
        n += 1
    return n


def main() -> int:
    if not JAR.exists():
        raise SystemExit("Primero ./mvnw -o -DskipTests package")
    stamp = datetime.now(UTC).strftime("%Y%m%dT%H%M%SZ")
    salida = ROOT / "conversation-service/.e2e-artifacts" / f"corte-{stamp}"
    salida.mkdir(parents=True)
    cuenta, evento, dia = nuevo_id(), nuevo_id(), nuevo_id()
    schema = "corte_" + nuevo_id().hex
    settings = Settings(
        _env_file=None, environment="test", database_url=SecretStr(BOT_DB), database_schema=schema,
        burst_seconds=0, channel_mode="fake",
    )  # fmt: skip
    resumen = {"pnid": PNID, "cuenta": str(cuenta), "fases": {}, "verificaciones": {}}
    store, servidor, java = None, None, None
    canal = MetaFake()
    sufijo = str(int(time.time()))[-4:]
    try:
        aplicar(settings)
        store = Almacen(settings)
        store.abrir()
        with store.conexion() as con:
            con.execute(
                "INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase) VALUES(%s,%s,%s,'LEGADO')",
                (cuenta, AMBITO, PNID),
            )
            # Plantilla del recordatorio de agenda aprobada en el servicio nuevo (fixture local).
            for nombre, variables in (
                ("recordatorio_evento", ["1", "2", "3", "4"]),
                # PAR-03/PAR-07: la entrada con QR (cabecera de imagen) y la encuesta posterior.
                ("entrada_evento", ["1", "2"]),
                ("encuesta_post_evento", ["1", "2"]),
            ):
                con.execute(
                    """INSERT INTO plantilla_autorizada(id,ambito,cuenta_id,nombre,idioma,estado,finalidad,
                    variables,fuente,valid_until) VALUES(%s,%s,%s,%s,'es','APROBADA',
                    'TRAMITE',%s,'ensayo-corte',%s)""",
                    (nuevo_id(), AMBITO, cuenta, nombre, variables, ahora() + timedelta(days=30)),
                )
        token_bot = Autenticacion(store).alta_servicio(AMBITO, ["channel:send"], [cuenta])
        puerto_bot = puerto_libre()
        servidor = uvicorn.Server(
            uvicorn.Config(crear_app(settings, store), host="127.0.0.1", port=puerto_bot, log_level="warning")
        )
        threading.Thread(target=servidor.run, daemon=True).start()
        base_bot = f"http://127.0.0.1:{puerto_bot}"
        assert esperar(lambda: _ok(base_bot + "/health/live"), 20), "API Python no inició"
        with psycopg.connect(CRM_DB) as con:
            slug = "corte" + sufijo
            con.execute(
                """INSERT INTO crm.evento (id, slug, nombre, sede, cierre_registro_min, tope_mensajes_dia,
                zona_horaria, creado_en, inscripcion_whatsapp, config_en_crm)
                VALUES (%s,%s,'Evento de corte ficticio','Local de ensayo',15,10,'America/Lima',
                now(),true,true)""",
                (evento, slug),
            )
            con.execute(
                "INSERT INTO crm.dia_evento(id,evento_id,fecha,inicio,fin) VALUES(%s,%s,%s,'09:00','18:00')",
                (dia, evento, (datetime.now() + timedelta(days=3)).date()),
            )

        def fase_python(fase):
            with store.conexion() as con:
                con.execute(
                    "UPDATE cuenta_canal SET fase=%s, revision=revision+1 WHERE id=%s", (fase, cuenta)
                )

        def ingreso_python(telefono, texto):
            """El webhook del número ya apunta al servicio nuevo (o se refleja en SOMBRA)."""
            raw = json.dumps({"object": "whatsapp_business_account", "entry": [{"changes": [{
                "field": "messages", "value": {"metadata": {"phone_number_id": PNID}, "messages": [{
                    "id": "wamid.corte.py." + nuevo_id().hex, "from": telefono,
                    "timestamp": str(int(time.time())), "type": "text",
                    "text": {"body": texto}}]}}]}]}).encode()  # fmt: skip
            firma = (
                "sha256="
                + hmac.new(
                    settings.meta_app_secret.get_secret_value().encode(), raw, hashlib.sha256
                ).hexdigest()
            )
            r = httpx.post(
                base_bot + "/webhooks/whatsapp", content=raw, headers={"X-Hub-Signature-256": firma}
            )
            assert r.status_code == 200, r.text

        telefonos_todos = []
        pendiente_drenaje = None
        for numero_fase, fase in enumerate(FASES):
            desde = datetime.now(UTC)
            chat, agenda = f"519{numero_fase}00{sufijo}1", f"519{numero_fase}00{sufijo}2"
            telefonos = [chat, agenda]
            # PREPARADO deja un pendiente de inscripción que se recordará ya en NUEVO (drenaje).
            tras = "PT1H" if fase == "PREPARADO" else "PT5S"
            fase_python({"SOMBRA": "SOMBRA", "NUEVO": "NUEVO", "RETORNO": "RETORNO"}.get(fase, "LEGADO"))
            java = Java(salida, cuenta, evento, fase, base_bot, token_bot, tras).listo()
            registro = {"fase": fase}
            if fase != "NUEVO":
                # El webhook sigue en Java: respuesta del bot y pendiente de inscripción.
                if fase == "SOMBRA":
                    ingreso_python(chat, f"({slug})")  # reflejo de la entrada para comparar decisiones
                    ingreso_python(agenda, "hola")
                webhook(java.base, SECRETO_JAVA, chat, f"({slug})")
            else:
                # NUEVO: el webhook ya es del servicio nuevo; Java no recibe entradas.
                chat = pendiente_drenaje
                telefonos = [chat, agenda]
                ingreso_python(chat, "sigo aquí")  # la persona vuelve a escribir al nuevo dueño
            inscribir(java, cuenta, evento, dia, agenda)
            recordatorio_vencido(agenda, dia, evento)
            if fase == "NUEVO":
                # La agenda real manda en NUEVO la entrada con su QR y la encuesta por el servicio nuevo.
                agenda_qr_y_encuesta(agenda, dia, evento)
            if fase == "PREPARADO":
                pendiente_drenaje = chat
            telefonos_todos += telefonos

            def java_listo(fase=fase, desde=desde, telefonos=telefonos):
                filas = salidas_java(desde, telefonos)
                esperados = {"LEGADO": 3, "SOMBRA": 3, "PREPARADO": 2, "NUEVO": 2, "RETORNO": 3}[fase]
                cerradas = [f for f in filas if f["estado"] != "PENDIENTE" or f["motivo"]]
                return len(filas) >= esperados and filas if len(cerradas) >= 0 else None

            esperar(java_listo, 45)
            time.sleep(3)
            despachados = despachar(store, canal)
            registro["java"] = salidas_java(desde, telefonos)
            registro["python_despachados_en_fase"] = despachados
            if fase == "NUEVO":
                # Drenaje: lo que Python aceptó ya salió por MetaFake; la agenda diferida reintenta con la
                # misma clave y recibe el resultado guardado (sin otro envío).
                with psycopg.connect(CRM_DB) as con:
                    con.execute(
                        """UPDATE crm.envio_programado SET send_at=now() WHERE estado='PENDIENTE'
                        AND motivo LIKE 'delegado_%%' AND asistente_id IN (SELECT id FROM crm.asistente
                        WHERE telefono_normalizado=%s)""",
                        ("+" + agenda,),
                    )
                registro["agenda_tras_drenaje"] = esperar(lambda a=agenda: _agenda(a, "ENVIADO"), 20)
                registro["python_despachados_tras_drenaje"] = despachar(store, canal)
            registro["python"] = envios_bot(store, telefonos)
            if fase == "SOMBRA":
                with store.conexion() as con:
                    registro["decisiones_sombra"] = [
                        {"origen": a["datos"]["origen"], "decision": a["datos"]["decision_politica"]}
                        for a in con.execute(
                            "SELECT datos FROM auditoria WHERE accion='envio:crm:sombra' ORDER BY id"
                        ).fetchall()
                    ]
            if fase == "NUEVO":
                # Antes de RETORNO: el servicio no puede tener nada en vuelo para este número.
                with store.conexion() as con:
                    registro["python_en_vuelo"] = con.execute(
                        """SELECT count(*) AS n FROM envio WHERE cuenta_id=%s
                        AND estado IN ('PENDIENTE','DESPACHANDO','INCIERTO')""",
                        (cuenta,),
                    ).fetchone()["n"]
                with psycopg.connect(CRM_DB) as con:
                    # Solo los de esta corrida: una corrida interrumpida no debe teñir la verificación.
                    registro["java_diferidos_delegados"] = con.execute(
                        """SELECT count(*) FROM crm.envio_programado e JOIN crm.asistente a
                        ON a.id=e.asistente_id WHERE e.estado='PENDIENTE' AND e.motivo LIKE 'delegado_%%'
                        AND a.telefono_normalizado=ANY(%s)""",
                        (["+" + t for t in telefonos],),
                    ).fetchone()[0]
            java.detener()
            java = None
            resumen["fases"][fase] = registro

        resumen["verificaciones"] = verificar(resumen["fases"], canal)
        resumen["metafake_total"] = len(canal.enviados)
        resumen["ok"] = all(v["ok"] for v in resumen["verificaciones"].values())
    finally:
        if java:
            java.detener()
        if servidor:
            servidor.should_exit = True
            time.sleep(1)
        if store:
            store.cerrar()
            with psycopg.connect(BOT_DB) as con:
                con.execute(sql.SQL("DROP SCHEMA IF EXISTS {} CASCADE").format(sql.Identifier(schema)))
        (salida / "resumen.json").write_text(json.dumps(resumen, indent=2, ensure_ascii=False, default=str))
        print(json.dumps(resumen.get("verificaciones"), indent=2, ensure_ascii=False, default=str))
        print("Evidencia:", salida)
    return 0 if resumen.get("ok") else 1


def _ok(url):
    try:
        return httpx.get(url, timeout=1).status_code == 200
    except httpx.TransportError:
        return False


def _agenda(telefono, estado):
    with psycopg.connect(CRM_DB) as con:
        filas = con.execute(
            """SELECT e.plantilla, e.estado, e.provider_message_id, e.motivo FROM crm.envio_programado e
            JOIN crm.asistente a ON a.id=e.asistente_id
            WHERE a.telefono_normalizado=%s AND e.send_at<=now()""",
            ("+" + telefono,),
        ).fetchall()
    return [list(f) for f in filas] if filas and all(f[1] == estado for f in filas) else None


def verificar(fases, canal):
    """Un emisor por envío lógico y fase; los números de cada verificación quedan en resumen.json."""
    v = {}

    def java_real(f):
        return [
            s for s in f["java"] if (s["provider"] or "").startswith("fake.") and s["estado"] == "ACEPTADO"
        ]

    def python_real(f):
        return [e for e in f["python"] if e["estado"] == "ACEPTADO" and not e["motivo"]]

    for fase in ("LEGADO", "PREPARADO", "RETORNO"):
        f = fases[fase]
        v[fase] = {
            "java_gateway": len(java_real(f)),
            "python_aceptados": len(python_real(f)),
            "ok": len(java_real(f)) >= (2 if fase == "PREPARADO" else 3) and not python_real(f),
        }
    s = fases["SOMBRA"]
    sombra = [e for e in s["python"] if e["motivo"] == "modo_sombra"]
    v["SOMBRA"] = {
        "decisiones_comparadas": s.get("decisiones_sombra"),
        "java_gateway": len(java_real(s)),
        "reflejados": len(sombra),
        "python_aceptados": len(python_real(s)),
        "python_despachados": s["python_despachados_en_fase"],
        "ok": len(java_real(s)) >= 3
        and len(sombra) == len(java_real(s))
        and not python_real(s)
        and s["python_despachados_en_fase"] == 0,
    }
    n = fases["NUEVO"]
    claves = [e["idempotency_key"] for e in python_real(n)]
    v["NUEVO"] = {
        "java_gateway": len(java_real(n)),
        "python_aceptados": len(python_real(n)),
        "claves_duplicadas": len(claves) - len(set(claves)),
        "agenda_tras_drenaje": n.get("agenda_tras_drenaje"),
        "despachos_extra_tras_drenaje": n.get("python_despachados_tras_drenaje"),
        "python_en_vuelo_antes_de_retorno": n.get("python_en_vuelo"),
        "java_diferidos_delegados": n.get("java_diferidos_delegados"),
        "ok": not java_real(n)
        and len(python_real(n)) >= 2
        and len(claves) == len(set(claves))
        and bool(n.get("agenda_tras_drenaje"))
        and n.get("python_despachados_tras_drenaje") == 0
        and n.get("python_en_vuelo") == 0
        and n.get("java_diferidos_delegados") == 0,
    }
    # PAR-03/PAR-07: la entrada con QR de la agenda sale en NUEVO por el servicio, con el PNG en bytes.
    qr = [e for e in python_real(n) if e["plantilla"] == "entrada_evento"]
    imagenes = [m for m in canal.imagenes.values() if m["contenido"].startswith(b"\x89PNG")]
    encuesta = [e for e in python_real(n) if e["plantilla"] == "encuesta_post_evento"]
    v["NUEVO_agenda_qr_y_encuesta"] = {
        "entrada_qr_aceptada": len(qr),
        "con_medio_privado": sum(1 for e in qr if e["medio"]),
        "png_en_canal": len(imagenes),
        "encuesta_aceptada": len(encuesta),
        "ok": len(qr) == 1 and qr[0]["medio"] and len(imagenes) == 1 and len(encuesta) == 1,
    }
    # En todo el ensayo, cada id de MetaFake corresponde a un único envío del servicio.
    v["global"] = {"metafake": len(canal.enviados), "ok": len(canal.enviados) == len(python_real(n))}
    return v


if __name__ == "__main__":
    sys.exit(main())
