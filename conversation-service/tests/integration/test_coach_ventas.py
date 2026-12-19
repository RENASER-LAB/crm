"""Pruebas de la auditoría del 19 de diciembre. Solo PostgreSQL desechable y modelo falso."""

import pytest
from test_coach_pg import CHARLA, coach, conversacion, filas, publicar_marca

from renaser_conversacion.dominio.conversacion_limpia import limpiar_conversacion


def verificar_que_avanza(almacen, cuenta):
    cid = conversacion(almacen, cuenta, CHARLA)
    servicio = coach(almacen)
    for _ in range(2):
        servicio.una_vez()
    assert any(f["conversacion_id"] == cid for f in filas(almacen))


def test_salta_veinte_anuncios_sin_respuesta(almacen, cuenta):
    publicar_marca(almacen, cuenta)
    for i in range(20):
        conversacion(almacen, cuenta, [("SALIENTE", "Anuncio", -30)], telefono=f"51988{i:06d}")
    verificar_que_avanza(almacen, cuenta)


def test_salta_veinte_chats_de_otra_marca_apagada(almacen, cuenta):
    publicar_marca(almacen, cuenta)
    otra = almacen.crear_cuenta(cuenta["ambito"], "222", "NUEVO")
    publicar_marca(almacen, otra, False)
    for i in range(20):
        conversacion(
            almacen,
            otra,
            [("ENTRANTE", "Hola", -60), ("SALIENTE", "Bienvenido", -30)],
            telefono=f"51988{i:06d}",
        )
    verificar_que_avanza(almacen, cuenta)


def test_el_evaluador_no_recibe_enlaces_privados():
    limpia = limpiar_conversacion([("SALIENTE", "Enlace https://example.invalid/pago?token=ABCXYZ")])
    assert all("ABCXYZ" not in turno.texto for turno in limpia.turnos)


@pytest.mark.parametrize(
    "origen,estado,entrega",
    [
        ("MANUAL", "ACEPTADO", "read"),
        ("POSTULACION", "ACEPTADO", "read"),
        ("RESPUESTA", "RECHAZADO", None),
        ("RESPUESTA", "ACEPTADO", "failed"),
        ("RESPUESTA", "ACEPTADO", "sent"),
        ("CAMPANA", "ACEPTADO", "delivered"),
    ],
)
def test_no_copia_al_equipo_ni_aprende_de_un_envio_fallido(almacen, cuenta, origen, estado, entrega):
    publicar_marca(almacen, cuenta)
    cid = conversacion(almacen, cuenta, CHARLA)
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE envio SET origen=%s,estado=%s,delivery=%s,revision=revision+1 WHERE conversacion_id=%s",
            (origen, estado, entrega, cid),
        )
    servicio = coach(almacen)
    assert not servicio.una_vez()
    assert not filas(almacen) and not servicio.modelo.llamadas


def test_tras_un_mensaje_humano_solo_califica_el_nuevo_intercambio(almacen, cuenta):
    publicar_marca(almacen, cuenta)
    cid = conversacion(
        almacen, cuenta, [("ENTRANTE", "Caso anterior", -40), ("SALIENTE", "Manual", -20), *CHARLA]
    )
    with almacen.conexion() as conn:
        conn.execute(
            """UPDATE envio SET origen='MANUAL',revision=revision+1
        WHERE mensaje_id IN (SELECT id FROM mensaje WHERE conversacion_id=%s AND secuencia=2)""",
            (cid,),
        )
    servicio = coach(almacen)
    assert servicio.una_vez()
    [ciclo] = servicio.modelo.recibidas
    assert [t.texto for t in ciclo.turnos] == [t[1] for t in CHARLA]


@pytest.mark.parametrize(
    "respuesta,minutos,veto",
    [
        ("Tu pago está confirmado", 1, "inscripcion_pago_falsa"),
        ("Tu pago está confirmado", -1, None),
        ("El precio es S/ 99", -1, "precio_cupo_inventado"),
        ("El precio es S/ 29", -1, None),
    ],
)
def test_solo_valen_la_campana_activa_y_los_hechos_anteriores(almacen, cuenta, respuesta, minutos, veto):
    from datetime import timedelta

    from recorridos_util import campana_ficticia, pagada, publicar, sembrar_version
    from test_coach_pg import T0

    from renaser_conversacion.dominio.modelos import nuevo_id

    publicar_marca(almacen, cuenta)
    ambito = cuenta["ambito"]
    a, _, primera = campana_ficticia(acceso="PAGO", precio="29")
    _, _, otra = campana_ficticia(acceso="PAGO", precio="99")
    for facts in [primera, otra]:
        publicar(almacen, ambito, "crm:campana", facts["campana_id"], "CAMPANA", facts)
    sembrar_version(almacen, ambito, a, "demo", pagada())
    cid = conversacion(almacen, cuenta, [CHARLA[0], ("SALIENTE", respuesta, 0)])
    rid = nuevo_id()
    with almacen.conexion() as conn:
        conn.execute(
            """UPDATE publicacion SET published_at=%s,revision=revision+1
            WHERE fuente='crm:campana'""",
            (T0 - timedelta(days=1),),
        )
        conn.execute(
            """INSERT INTO recorrido(id,ambito,conversacion_id,campana_id,version,paso,estado_canonico)
        VALUES(%s,%s,%s,%s,1,'pago_ok','PAGO_CONFIRMADO')""",
            (rid, ambito, cid, a),
        )
        for seq, tipo, accion, delta in [(1, "ABIERTO", None, -8), (2, "ESTADO", "PAGO_CONFIRMADO", minutos)]:
            conn.execute(
                """INSERT INTO recorrido_evento(id,ambito,recorrido_id,secuencia,tipo,accion,created_at)
                VALUES(%s,%s,%s,%s,%s,%s,%s)""",
                (nuevo_id(), ambito, rid, seq, tipo, accion, T0 + timedelta(minutes=delta)),
            )
    assert coach(almacen).una_vez()
    [fila] = filas(almacen)
    assert fila["vetos"] == ([veto] if veto else [])
    assert fila["ganadora"] is (veto is None)


def test_no_consume_modelo_si_solo_queda_una_entrada_tras_ocultar_el_enlace(almacen, cuenta):
    publicar_marca(almacen, cuenta)
    conversacion(almacen, cuenta, [CHARLA[0], ("SALIENTE", "https://example.invalid/?id=ABC", 0)])
    servicio = coach(almacen)
    assert servicio.una_vez()
    [fila] = filas(almacen)
    assert servicio.modelo.llamadas == 0 and fila["proveedor"] == "REGLAS"
    assert not fila["ganadora"]
