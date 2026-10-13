from renaser_conversacion.dominio.captacion import dato_acreditable


def test_la_red_se_acredita_tal_como_la_escribio_o_normalizada():
    assert dato_acreditable("interes", "Instagram", "Hola, vengo de Instagram")
    assert dato_acreditable("interes", "insta", "vengo de insta")
    assert not dato_acreditable("interes", "TikTok", "hola, quiero info")


def test_nombre_y_ciudad_sueltos_como_respuesta_a_la_pregunta_del_bot():
    assert dato_acreditable("nombre", "Ana Torres", "Ana Torres")
    assert dato_acreditable("ciudad", "Arequipa", "Arequipa, Perú")
    assert not dato_acreditable("ciudad", "Lima", "Arequipa")
    assert not dato_acreditable("nombre", "", "Ana")
    assert not dato_acreditable("telefono", "999", "999")
