"""B-06 (spec 042, FR-08): responsables y tiempos publicados en `facts.escalamiento` de la marca."""

from renaser_conversacion.infraestructura.responsables import ResponsablesPublicados

CUENTA = "11111111-1111-7111-8111-111111111111"
OTRA = "22222222-2222-7222-8222-222222222222"


def marca(**escalamiento):
    return {"nombre": "Marca de ensayo", "escalamiento": escalamiento}


def persona(nombre, telefono, rol="RESPONSABLE", **extra):
    return {"nombre": nombre, "telefono": telefono, "rol": rol, **extra}


def test_sin_escalamiento_o_sin_marca_no_hay_responsables():
    assert ResponsablesPublicados.de(None, CUENTA) is None
    assert ResponsablesPublicados.de({"nombre": "Marca"}, CUENTA) is None


def test_lee_regla_zona_y_responsables_en_orden():
    leido = ResponsablesPublicados.de(
        marca(
            activo=True,
            minutos={"siguiente": 5, "jefe": 15},
            zona="America/Lima",
            responsables=[
                persona("Ana", "+51 999 000 001", silencio_desde="22:00", silencio_hasta="07:00"),
                persona("Kelin", "51999000003", "JEFE"),
            ],
        ),
        CUENTA,
    )
    assert (leido.regla.activo, leido.regla.minutos_siguiente, leido.regla.minutos_jefe) == (True, 5, 15)
    assert str(leido.zona) == "America/Lima"
    assert [(r.nombre, r.telefono, r.rol) for r in leido.responsables] == [
        ("Ana", "51999000001", "RESPONSABLE"),
        ("Kelin", "51999000003", "JEFE"),
    ]
    assert leido.responsables[0].silencio_desde == "22:00" and leido.responsables[0].activo is True


def test_la_lista_del_numero_manda_sobre_la_de_la_marca():
    base = {"activo": True, "minutos": {"siguiente": 5, "jefe": 15}}
    leido = ResponsablesPublicados.de(
        marca(
            **base,
            responsables=[
                persona("De la marca", "51999000001"),
                persona("Del numero", "51999000002", cuenta_id=CUENTA),
                persona("De otro numero", "51999000009", cuenta_id=OTRA),
            ],
        ),
        CUENTA,
    )
    assert [r.nombre for r in leido.responsables] == ["Del numero"]
    otro = ResponsablesPublicados.de(
        marca(**base, responsables=[persona("De la marca", "51999000001")]), CUENTA
    )
    assert [r.nombre for r in otro.responsables] == ["De la marca"]


def test_los_telefonos_invalidos_y_repetidos_se_ignoran():
    leido = ResponsablesPublicados.de(
        marca(
            activo=True,
            minutos={"siguiente": 5, "jefe": 15},
            responsables=[
                persona("Mal", "abc"),
                persona("Corto", "12345"),
                persona("Ana", "51999000001"),
                persona("Repetida", "+51999000001"),
            ],
        ),
        CUENTA,
    )
    assert [r.nombre for r in leido.responsables] == ["Ana"]


def test_minutos_invalidos_dejan_las_alertas_sin_regla():
    for minutos in (
        {"siguiente": 0, "jefe": 15},
        {"siguiente": 10, "jefe": 10},
        {"siguiente": "x", "jefe": 15},
        {},
    ):
        assert ResponsablesPublicados.de(marca(activo=True, minutos=minutos, responsables=[]), CUENTA) is None


def test_sin_zona_valida_se_usa_la_de_lima():
    leido = ResponsablesPublicados.de(
        marca(activo=True, minutos={"siguiente": 5, "jefe": 15}, zona="No/Existe", responsables=[]), CUENTA
    )
    assert str(leido.zona) == "America/Lima"
