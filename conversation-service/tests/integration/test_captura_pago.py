"""B-08 (spec 042, FR-24, FR-25): la captura de pago se guarda privada y pasa a una persona."""

import pytest
from test_pago_metodos import inscrita, turno

from renaser_conversacion.dominio import pagos_metodos
from renaser_conversacion.dominio.captura_pago import CapturasDePago
from renaser_conversacion.infraestructura.medios import (
    AlmacenMediosPrivado,
    CanalMediosFake,
    MedioDescargado,
    ProcesadorMedios,
)

JPEG = b"\xff\xd8\xff\xe0" + b"1" * 200


def imagen(mid, media_id="1001", mime="image/jpeg", tipo="image"):
    from test_pago_metodos import imagen as base

    m = base(mid)
    return m.model_copy(
        update={"tipo": tipo, "contenido": {"type": tipo, tipo: {"id": media_id, "mime_type": mime}}}
    )


@pytest.fixture
def privado(tmp_path):
    return AlmacenMediosPrivado(tmp_path / "privado")


def conectar(turnos, almacen, privado, medios=None):
    canal = CanalMediosFake(medios if medios is not None else {"1001": MedioDescargado(JPEG, "image/jpeg")})
    turnos.pagos.capturas = CapturasDePago(almacen, canal, privado)
    return canal


def capturas(almacen):
    with almacen.conexion() as conn:
        return conn.execute("SELECT * FROM pago_captura_revision ORDER BY creada_en").fetchall()


def pase(almacen):
    with almacen.conexion() as conn:
        return conn.execute("SELECT * FROM pase_humano").fetchall()


@pytest.mark.asyncio
async def test_la_captura_con_pago_pendiente_se_guarda_privada_y_pasa_a_una_persona(almacen, cuenta, privado):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)
    conectar(turnos, almacen, privado)

    respuesta = await turno(almacen, turnos, herramientas, canal, imagen("i1"))

    assert respuesta["texto"] == pagos_metodos.CAPTURA
    [revision] = capturas(almacen)
    assert revision["estado"] == "PENDIENTE" and revision["medio_id"] is not None
    with almacen.conexion() as conn:
        assert conn.execute("SELECT atencion FROM conversacion").fetchone()["atencion"] == "PENDIENTE_HUMANO"
        medio = conn.execute("SELECT * FROM medio WHERE id=%s", (revision["medio_id"],)).fetchone()
    assert privado.leer(medio["clave_privada"]) == JPEG and medio["bytes"] == len(JPEG)
    [p] = pase(almacen)
    assert (p["motivo"], p["origen"], p["estado"]) == ("captura_pago", "PAGO", "ABIERTO")
    assert crm.pagos == []  # nada se confirma por la imagen


@pytest.mark.asyncio
async def test_sin_almacen_privado_la_captura_queda_registrada_sin_imagen(almacen, cuenta):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)

    await turno(almacen, turnos, herramientas, canal, imagen("i1"))

    [revision] = capturas(almacen)
    with almacen.conexion() as conn:
        medio = conn.execute(
            "SELECT clave_privada FROM medio WHERE id=%s", (revision["medio_id"],)
        ).fetchone()
    assert medio["clave_privada"] is None and len(pase(almacen)) == 1


@pytest.mark.asyncio
async def test_un_archivo_que_no_es_imagen_ni_pdf_o_pasa_de_5_mib_no_se_guarda(almacen, cuenta, privado):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)
    conectar(turnos, almacen, privado, {"1001": MedioDescargado(b"MZ" + b"0" * 50, "image/jpeg")})

    await turno(almacen, turnos, herramientas, canal, imagen("i1"))

    [revision] = capturas(almacen)
    with almacen.conexion() as conn:
        medio = conn.execute(
            "SELECT clave_privada FROM medio WHERE id=%s", (revision["medio_id"],)
        ).fetchone()
    assert medio["clave_privada"] is None and len(pase(almacen)) == 1


@pytest.mark.asyncio
async def test_si_la_descarga_falla_la_captura_se_registra_igual(almacen, cuenta, privado):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)
    conectar(turnos, almacen, privado, {})  # el canal no tiene ese medio

    await turno(almacen, turnos, herramientas, canal, imagen("i1"))

    assert len(capturas(almacen)) == 1 and len(pase(almacen)) == 1


@pytest.mark.asyncio
async def test_sin_pago_pendiente_no_se_registra_nada_y_sigue_el_flujo_normal(almacen, cuenta, privado):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)
    conectar(turnos, almacen, privado)
    crm.pendiente = False

    await turno(almacen, turnos, herramientas, canal, imagen("i1"))

    assert capturas(almacen) == []


@pytest.mark.asyncio
async def test_se_purga_a_los_30_dias_y_el_archivo_se_borra(almacen, cuenta, privado):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)
    conectar(turnos, almacen, privado)
    await turno(almacen, turnos, herramientas, canal, imagen("i1"))
    [revision] = capturas(almacen)
    with almacen.conexion() as conn:
        medio = conn.execute("SELECT * FROM medio WHERE id=%s", (revision["medio_id"],)).fetchone()
        dias = conn.execute(
            "SELECT extract(day FROM expires_at-now()) AS d FROM medio WHERE id=%s", (medio["id"],)
        ).fetchone()["d"]
        conn.execute(
            "UPDATE medio SET expires_at=now()-interval '1 minute',revision=revision+1 WHERE id=%s",
            (medio["id"],),
        )
    assert 29 <= dias <= 30
    ProcesadorMedios(almacen, CanalMediosFake(), None, privado).purgar_vencidos()
    with pytest.raises(FileNotFoundError):
        privado.leer(medio["clave_privada"])


def test_el_texto_que_se_le_contesta_es_el_editable_de_la_marca():
    marca = {"nombre": "Mi Marca", "agente": {"textos": {"captura_recibida": "Listo {marca}."}}}
    assert pagos_metodos.texto_de_captura({"marca": marca}) == "Listo Mi Marca."
    assert pagos_metodos.texto_de_captura({}) == pagos_metodos.CAPTURA


@pytest.mark.asyncio
async def test_capturas_repetidas_tras_devolver_al_bot_no_generan_mas_mensajes(almacen, cuenta, privado):
    crm, canal, modelo, herramientas, turnos = await inscrita(almacen, cuenta)
    conectar(turnos, almacen, privado)
    await turno(almacen, turnos, herramientas, canal, imagen("i1"))
    with almacen.conexion() as conn:  # una persona la devolvió al bot
        conn.execute("UPDATE conversacion SET atencion='AUTOMATICA',revision=revision+1")
    cantidad = len(_salientes(almacen))

    await turno(almacen, turnos, herramientas, canal, imagen("i2"), imagen("i3"))

    assert len(_salientes(almacen)) == cantidad
    assert len(capturas(almacen)) == 3  # cada captura queda registrada; solo se contesta una


def _salientes(almacen):
    with almacen.conexion() as conn:
        return conn.execute("SELECT texto FROM mensaje WHERE direccion='SALIENTE'").fetchall()
