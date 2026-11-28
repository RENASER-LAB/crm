"""B-01 (spec 042): las reglas puras del pase: de dónde viene y qué resumen trae el agente."""

from types import SimpleNamespace

from renaser_conversacion.dominio.pase import origen_de, resumen_del_agente


def test_el_origen_sale_del_motivo_crudo():
    assert origen_de("agente_pase:pidio_persona") == "AGENTE"
    assert origen_de("agente_modelo") == "AGENTE"
    assert origen_de("cita:sin_horarios") == "CITA"
    assert origen_de("pago_boton_invalido") == "PAGO"
    assert origen_de("captura_pago") == "PAGO"
    assert origen_de("menu_pide_persona") == "BOT"


def accion(herramienta, estado="EJECUTADA", **parametros):
    return SimpleNamespace(herramienta=herramienta, estado=estado, parametros=parametros)


def test_el_resumen_del_agente_es_el_de_pasar_a_humano_ejecutado():
    propuesta = SimpleNamespace(
        acciones=[accion("calificar"), accion("pasar_a_humano", motivo="pago", resumen="Pagó y no llegó.")]
    )
    assert resumen_del_agente(propuesta) == "Pagó y no llegó."


def test_sin_pasar_a_humano_o_rechazado_no_hay_resumen_del_agente():
    assert resumen_del_agente(SimpleNamespace(acciones=[accion("calificar")])) is None
    rechazada = accion("pasar_a_humano", estado="RECHAZADA", resumen="x")
    assert resumen_del_agente(SimpleNamespace(acciones=[rechazada])) is None
    assert resumen_del_agente(SimpleNamespace()) is None
