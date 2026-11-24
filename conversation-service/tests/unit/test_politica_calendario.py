from datetime import UTC, datetime, timedelta
from zoneinfo import ZoneInfo

import pytest

from renaser_conversacion.dominio import calendario as cal
from renaser_conversacion.dominio.politica import decision_calendario, rechazar

LIMA = ZoneInfo("America/Lima")


def lima(h, mi=0):
    return datetime(2026, 10, 14, h, mi, tzinfo=LIMA).astimezone(UTC)


def contexto(t, origen="AGENDA", **extra):
    return {
        "fase": "NUEVO",
        "bot_pausado": False,
        "suprimido": False,
        "revision": 1,
        "expected_revision": 1,
        "valid_until": t + timedelta(minutes=5),
        "atencion": "AUTOMATICA",
        "derivacion": False,
        "ultima_entrada": t - timedelta(hours=1),
        "envios_hora": 0,
        "limite": 30,
        "origen": origen,
        "ambito": "demo",
        "cuenta_id": "cuenta-demo",
        "interlocutor": "51999999001",
        "contenido": {"type": "text", "body": "Recordatorio"},
        "autorizacion_ref": {"id": "aut-demo", "revision": 1},
        "autorizacion_local": {
            "id": "aut-demo",
            "revision": 1,
            "ambito": "demo",
            "cuenta_id": "cuenta-demo",
            "interlocutor": "51999999001",
            "estado": "VIGENTE",
            "finalidad": "TRAMITE",
            "evidencia": {"texto": "t", "version": "v", "origen": "CRM"},
            "valid_until": t + timedelta(hours=1),
        },
    } | extra


def test_sin_calendario_en_el_contexto_no_cambia_nada():
    t = lima(23)
    assert rechazar(contexto(t), t) is None


def test_fuera_de_horario_rechaza_con_motivo():
    t = lima(21, 30)
    c = contexto(t, calendario=cal.Configuracion())
    assert rechazar(c, t) == "calendario_fuera_de_horario"
    assert decision_calendario(c, t).retry_after == lima(8) + timedelta(days=1)


def test_en_horario_pasa():
    t = lima(10)
    assert rechazar(contexto(t, calendario=cal.Configuracion()), t) is None


def test_baja_va_antes_que_el_calendario():
    t = lima(21, 30)
    assert rechazar(contexto(t, calendario=cal.Configuracion(), suprimido=True), t) == "baja"


def test_el_calendario_va_antes_de_las_reglas_por_envio():
    t = lima(21, 30)
    c = contexto(t, calendario=cal.Configuracion(), envios_hora=99, atencion="TOMADA")
    assert rechazar(c, t) == "calendario_fuera_de_horario"


@pytest.mark.parametrize("origen", ["RESPUESTA", "MANUAL", "POSTULACION"])
def test_lo_no_proactivo_no_pasa_por_el_calendario(origen):
    t = lima(23)
    c = contexto(t, origen=origen, calendario=cal.Configuracion())
    assert decision_calendario(c, t) is None
    assert rechazar(c, t) != "calendario_fuera_de_horario"


def test_topes_con_conteos():
    t = lima(10)
    c = contexto(t, calendario=cal.Configuracion(), conteos=cal.Conteos(transaccional_dia=3))
    assert rechazar(c, t) == "calendario_tope_transaccional"


# ---- Spec 039 (B-04): el origen FLUJO se trata como el seguimiento -----------------------------------------
def de_flujo(t, finalidad="SERVICIO", contenido=None, **extra):
    base = contexto(t, origen="FLUJO", **extra)
    base["autorizacion_local"] = base["autorizacion_local"] | {"finalidad": finalidad}
    return base | ({"contenido": contenido} if contenido else {})


def test_un_flujo_es_comercial_y_pasa_por_el_horario():
    t = lima(21, 30)
    assert cal.clase("FLUJO") == cal.clase("SEGUIMIENTO") == cal.COMERCIAL
    assert rechazar(de_flujo(t, calendario=cal.Configuracion()), t) == "calendario_fuera_de_horario"
    t = lima(10)
    assert rechazar(de_flujo(t, calendario=cal.Configuracion()), t) is None


def test_un_flujo_no_sale_con_la_cuenta_pausada_ni_a_quien_pidio_la_baja():
    t = lima(10)
    assert rechazar(de_flujo(t, bot_pausado=True), t) == "cuenta_pausada"
    assert rechazar(de_flujo(t, suprimido=True), t) == "baja"


def test_un_flujo_es_servicio_el_texto_y_campana_la_plantilla():
    t = lima(10)
    assert (
        rechazar(de_flujo(t, finalidad="CAMPANA"), t) == "finalidad_no_autorizada"
    )  # texto con permiso de campaña
    plantilla = {"type": "template", "name": "x", "language": "es", "variables": {}}
    assert (
        rechazar(de_flujo(t, contenido=plantilla), t) == "finalidad_no_autorizada"
    )  # plantilla con permiso de servicio
    # fuera de las 24 h el texto no sale
    assert rechazar(de_flujo(t, ultima_entrada=t - timedelta(hours=25)), t) == "ventana_cerrada"
