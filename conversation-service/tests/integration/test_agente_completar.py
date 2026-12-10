"""B-09 (spec 041): varias burbujas en una transacción, con hora de salida creciente y una sola revisión."""

from conftest import entrada

from renaser_conversacion.dominio.agente import PropuestaAgente
from renaser_conversacion.dominio.contratos import ContenidoInteractivo
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.workers.cola import Cola
from renaser_conversacion.workers.envios import Despachador


def tomar(almacen, texto="hola"):
    almacen.ingresar([entrada("m1", texto)])
    turno = Cola(almacen).tomar()
    assert turno
    return turno


def agente(*burbujas, **kw):
    return PropuestaAgente(respuesta="\n".join(burbujas) or "x", burbujas=list(burbujas), **kw)


def envios(almacen):
    with almacen.conexion() as conn:
        return conn.execute(
            """SELECT e.*,m.secuencia,m.texto FROM envio e JOIN mensaje m ON m.id=e.mensaje_id
            ORDER BY m.secuencia"""
        ).fetchall()


def vaciar_horas(almacen):
    with almacen.conexion() as conn:
        conn.execute("UPDATE envio SET no_antes_de=now()-interval '1 second',revision=revision+1")


def test_n_mensajes_y_n_envios_en_una_transaccion_con_hora_creciente_y_una_revision(almacen, cuenta):
    turno = tomar(almacen)
    assert Cola(almacen).completar(turno, agente("Uno", "Dos", "Tres"), "agente-ia-v1")
    filas = envios(almacen)
    assert [f["texto"] for f in filas] == ["Uno", "Dos", "Tres"]
    horas = [f["no_antes_de"] for f in filas]
    assert horas == sorted(horas) and all(
        (b - a).total_seconds() >= 2 for a, b in zip(horas, horas[1:], strict=False)
    )
    assert len({f["expected_revision"] for f in filas}) == 1
    assert [f["secuencia"] for f in filas] == sorted(f["secuencia"] for f in filas)
    with almacen.conexion() as conn:
        c = conn.execute("SELECT * FROM conversacion").fetchone()
    assert (
        c["revision"] == filas[0]["expected_revision"]
        and c["procesada_hasta"] == turno["ultima_entrada_secuencia"]
    )
    assert len({f["idempotency_key"] for f in filas}) == 3


def test_la_pregunta_con_botones_del_codigo_sale_al_final(almacen, cuenta):
    turno = tomar(almacen)
    botones = ContenidoInteractivo(
        type="interactive",
        body="¿Te inscribo?",
        buttons=[{"id": "si", "title": "Sí"}, {"id": "no", "title": "No"}],
    )
    Cola(almacen).completar(turno, agente("Claro", contenido_final=botones, derivar=False), "agente-ia-v1")
    filas = envios(almacen)
    assert [f["contenido"]["type"] for f in filas] == ["text", "interactive"]


def test_las_burbujas_salen_en_orden_con_el_despachador_de_siempre(almacen, cuenta):
    turno = tomar(almacen)
    Cola(almacen).completar(turno, agente("Uno", "Dos"), "agente-ia-v1")
    canal = MetaFake()
    despachador = Despachador(almacen, canal)
    assert despachador.una_vez() is False  # todavía no es su hora
    vaciar_horas(almacen)
    assert despachador.una_vez() and despachador.una_vez()
    assert [c["body"] for c in canal.enviados.values()] == ["Uno", "Dos"]


def test_un_mensaje_nuevo_entre_dos_burbujas_deja_la_segunda_obsoleta(almacen, cuenta):
    turno = tomar(almacen)
    Cola(almacen).completar(turno, agente("Uno", "Dos"), "agente-ia-v1")
    canal = MetaFake()
    despachador = Despachador(almacen, canal)
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE envio SET no_antes_de=now()-interval '1 second',revision=revision+1 "
            "WHERE no_antes_de IS NOT NULL"
        )
        conn.execute(
            "UPDATE envio SET no_antes_de=now()+interval '1 hour',revision=revision+1 "
            "WHERE idempotency_key LIKE '%:1:1'"
        )
    assert despachador.una_vez() is True
    almacen.ingresar([entrada("m2", "espera, otra cosa")])  # la persona escribe en medio
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE envio SET no_antes_de=now()-interval '1 second',revision=revision+1 "
            "WHERE estado='PENDIENTE'"
        )
    assert despachador.una_vez() is True
    estados = {f["texto"]: (f["estado"], f["motivo"]) for f in envios(almacen)}
    assert estados["Uno"][0] == "ACEPTADO" and estados["Dos"] == ("RECHAZADO", "revision_obsoleta")


def test_la_baja_entre_burbujas_las_frena(almacen, cuenta):
    turno = tomar(almacen)
    Cola(almacen).completar(turno, agente("Uno", "Dos"), "agente-ia-v1")
    almacen.ingresar([entrada("m2", "no me escriban")])
    vaciar_horas(almacen)
    canal = MetaFake()
    while Despachador(almacen, canal).una_vez():
        pass
    # Spec 046: lo único que sale tras la baja es su confirmación; las burbujas del agente se rechazan.
    assert [e["body"] for e in canal.enviados.values()] == ["Listo ✅ No te volveremos a escribir."]
    assert {f["motivo"] for f in envios(almacen) if f["origen"] == "RESPUESTA"} == {"baja"}


def test_detener_mensajes_no_escribe_nada_y_deja_la_baja(almacen, cuenta):
    turno = tomar(almacen, "ya no quiero mensajes por favor")
    p = PropuestaAgente(respuesta="baja", silencio=True, baja=True)
    assert Cola(almacen).completar(turno, p, "agente-ia-v1")
    assert envios(almacen) == []
    with almacen.conexion() as conn:
        assert conn.execute("SELECT motivo FROM supresion").fetchone()["motivo"] == "BAJA"
        assert conn.execute("SELECT procesada_hasta FROM conversacion").fetchone()["procesada_hasta"] == 1
    assert Cola(almacen).tomar() is None


def test_la_oferta_de_vip_se_reserva_junto_con_la_respuesta(almacen, cuenta):
    turno = tomar(almacen)
    Cola(almacen).completar(turno, agente("Te cuento", reservas_vip=["taller-ej"]), "agente-ia-v1")
    with almacen.conexion() as conn:
        assert (
            conn.execute("SELECT evento_ref FROM agente_vip_ofrecido").fetchone()["evento_ref"] == "taller-ej"
        )


def test_un_turno_descartado_no_reserva_ni_escribe(almacen, cuenta):
    turno = tomar(almacen)
    almacen.ingresar([entrada("m2", "otro mensaje")])
    assert not Cola(almacen).completar(turno, agente("Uno", reservas_vip=["taller-ej"]), "agente-ia-v1")
    assert envios(almacen) == []
    with almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM agente_vip_ofrecido").fetchone()["n"] == 0


def test_la_derivacion_va_en_todas_las_burbujas_y_la_conversacion_queda_pendiente(almacen, cuenta):
    turno = tomar(almacen)
    Cola(almacen).completar(turno, agente("Uno", "Dos", derivar=True), "agente-ia-v1")
    assert all(f["derivacion"] for f in envios(almacen))
    with almacen.conexion() as conn:
        assert conn.execute("SELECT atencion FROM conversacion").fetchone()["atencion"] == "PENDIENTE_HUMANO"
    vaciar_horas(almacen)
    canal = MetaFake()
    despachador = Despachador(almacen, canal)
    assert despachador.una_vez() and despachador.una_vez()
    assert len(canal.enviados) == 2
