"""Ayudas de las pruebas de los flujos del recorrido (spec 039, R4)."""

from datetime import UTC, datetime, timedelta
from zoneinfo import ZoneInfo

from recorridos_util import gratuita

from renaser_conversacion.dominio.modelos import ahora, nuevo_id

LIMA = ZoneInfo("America/Lima")
MIN, H, DIA = timedelta(minutes=1), timedelta(hours=1), timedelta(days=1)
TEXTO = {"tipo": "ENVIAR_TEXTO", "variantes": ["{nombre}, gracias por escribirnos sobre {{evento}}."]}
GRACIAS = {"tipo": "ENVIAR_TEXTO", "variantes": ["¡Gracias por responder!"]}
PLANTILLA = {"tipo": "ENVIAR_PLANTILLA", "plantilla": "recordatorio_evento"}


def lima(dias=0, h=12, mi=0) -> datetime:
    """Hoy más `dias` a la hora h:mi de Lima, en UTC."""
    base = datetime.now(LIMA).replace(hour=h, minute=mi, second=0, microsecond=0) + timedelta(days=dias)
    return base.astimezone(UTC)


def flujo(pasos=None, disparador="FRASE_ENTRADA", activo=True, **extra) -> dict:
    if pasos is None:  # esperar 15 min; si respondió, gracias; si no, el recordatorio con plantilla
        pasos = [
            {"tipo": "ESPERAR", "minutos": 15},
            {"tipo": "CONDICION", "condicion": "RESPONDIO", "si": [GRACIAS], "no": [PLANTILLA]},
        ]
    return {
        "id": "gracias",
        "nombre": "Gracias y recordatorio",
        "activo": activo,
        "disparador": {"tipo": disparador},
        "pasos": pasos,
    } | extra


def con_flujos(definicion: dict, *flujos) -> dict:
    return definicion | {"flujos": list(flujos)}


def plantillas(almacen, cuenta, *nombres):
    with almacen.conexion() as conn:
        for nombre in nombres:
            conn.execute(
                """INSERT INTO plantilla_autorizada(id,ambito,cuenta_id,nombre,idioma,estado,finalidad,
                variables,fuente,valid_until) VALUES(%s,%s,%s,%s,'es','APROBADA','CAMPANA',%s,'meta',%s)""",
                (nuevo_id(), cuenta["ambito"], cuenta["id"], nombre, ["1", "2", "3"], ahora() + 400 * DIA),
            )


def calendario_abierto(almacen, cuenta):
    """Sin horario ni topes que estorben: la prueba mide el flujo, no el calendario."""
    with almacen.conexion() as conn:
        conn.execute(
            """INSERT INTO calendario_contacto(cuenta_id,hora_inicio,hora_fin,tope_comercial_dia,
            tope_comercial_semana,tope_transaccional_dia) VALUES(%s,'00:00','23:59',20,50,20)""",
            (cuenta["id"],),
        )


def filas(almacen, flujo_id=None):
    with almacen.conexion() as conn:
        return conn.execute(
            "SELECT * FROM seguimiento_envio WHERE flujo<>'seguimiento' ORDER BY programado_en, paso"
        ).fetchall()


def estados(almacen):
    return [(f["paso"], f["estado"], f["motivo"]) for f in filas(almacen)]


def salidas(almacen):
    with almacen.conexion() as conn:
        return conn.execute("SELECT * FROM envio WHERE origen='FLUJO' ORDER BY created_at").fetchall()


def definicion_gratuita(*flujos) -> dict:
    return con_flujos(gratuita(), *flujos)
