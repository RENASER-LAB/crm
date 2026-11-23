from renaser_conversacion.infraestructura.postgres import motivo_de_alta


def test_regla_del_alta():
    assert motivo_de_alta("Quiero mi entrada (c:bq37k6rn)", 0.01) == "ENLACE_CAMPANA"
    assert motivo_de_alta("hola", 24) == "ESCRIBIO_DE_NUEVO"
    assert motivo_de_alta("gracias", 0.5) is None
    assert motivo_de_alta(None, 1) is None
    assert motivo_de_alta("(c:no-es)", 1) is None
