"""G5 (spec 044, B-15, FR-21): cuando la persona escribe, el CRM se entera una vez y entrega su lección."""

from datetime import timedelta

import pytest
from conftest import entrada

from renaser_conversacion.agentes.coordinador import Coordinador
from renaser_conversacion.dominio.modelos import ErrorDominio, ahora
from renaser_conversacion.workers.lecciones import AvisoDeRespuesta
from renaser_conversacion.workers.turnos import Turnos


class CrmLeccionesFalso:
    def __init__(self):
        self.avisos, self.caido = [], False

    async def avisar_respuesta(self, cuenta_id, telefono, mensaje_id, clave):
        if self.caido:
            raise ErrorDominio("crm_temporal", "CRM caído", 503, True)
        self.avisos.append((str(cuenta_id), telefono, str(mensaje_id), clave))


def worker(almacen, crm, modo="real"):
    almacen.settings = almacen.settings.model_copy(update={"lecciones_modo": modo})
    return AvisoDeRespuesta(almacen, crm, reloj=lambda: ahora() + timedelta(seconds=1))


async def test_un_mensaje_de_una_persona_avisa_una_sola_vez(almacen, cuenta):
    crm = CrmLeccionesFalso()
    aviso = worker(almacen, crm)
    almacen.ingresar([entrada("m1", "Mi respuesta a la pregunta de la clase")])
    assert await aviso.una_vez() is True
    assert await aviso.una_vez() is False  # ya avisó: el mismo mensaje no vuelve a llamar
    [(cuenta_id, telefono, _, clave)] = crm.avisos
    assert (cuenta_id, telefono) == (str(cuenta["id"]), "51999999001") and clave.startswith(
        "leccion-respuesta:"
    )


async def test_el_boton_recibir_clase_tambien_cuenta_como_respuesta(almacen, cuenta):
    crm = CrmLeccionesFalso()
    contenido = {"interactive": {"button_reply": {"id": "leccion:ver", "title": "Recibir clase"}}}
    almacen.ingresar(
        [entrada("b1", "Recibir clase").model_copy(update={"tipo": "interactive", "contenido": contenido})]
    )
    await worker(almacen, crm).una_vez()
    assert len(crm.avisos) == 1


async def test_cada_mensaje_nuevo_avisa_otra_vez(almacen, cuenta):
    crm = CrmLeccionesFalso()
    aviso = worker(almacen, crm)
    almacen.ingresar([entrada("m1", "uno")])
    await aviso.una_vez()
    almacen.ingresar([entrada("m2", "dos")])
    await aviso.una_vez()
    assert len(crm.avisos) == 2


async def test_un_fallo_del_crm_no_frena_el_turno_y_se_reintenta(almacen, cuenta):
    crm = CrmLeccionesFalso()
    crm.caido = True
    aviso = worker(almacen, crm)
    almacen.ingresar([entrada("m1", "hola")])
    assert await aviso.una_vez() is True and crm.avisos == []
    # el turno de la persona sale como siempre aunque el CRM esté caído
    turnos = Turnos(almacen, Coordinador(almacen.settings))
    assert await turnos.una_vez() is True
    with almacen.conexion() as conn:
        fila = conn.execute("SELECT entrega,intentos FROM leccion_aviso").fetchone()
        assert (fila["entrega"], fila["intentos"]) == ("PENDIENTE", 1)
        conn.execute("UPDATE leccion_aviso SET siguiente_en=now()-interval '1 hour'")
    crm.caido = False
    assert await aviso.una_vez() is True
    assert len(crm.avisos) == 1
    assert await aviso.una_vez() is False


async def test_apagado_no_llama_al_crm_ni_escribe(almacen, cuenta):
    crm = CrmLeccionesFalso()
    almacen.ingresar([entrada("m1", "hola")])
    assert await worker(almacen, crm, modo="apagado").una_vez() is False
    with almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM leccion_aviso").fetchone()["n"] == 0


async def test_el_cuarto_del_equipo_no_cuenta(almacen, cuenta):
    from renaser_conversacion.dominio.conversacion_equipo import CuartoDelEquipo

    crm = CrmLeccionesFalso()
    almacen.ingresar([entrada("e1", "listo", remitente="51999111001")])
    with almacen.conexion() as conn:
        CuartoDelEquipo().de(conn, conn.execute("SELECT * FROM cuenta_canal").fetchone(), "51999111001")
    await worker(almacen, crm).una_vez()
    assert crm.avisos == []


GESTOS = [
    ("reaction", {"reaction": {"message_id": "wamid.x", "emoji": "👍"}}),
    ("sticker", {"sticker": {"id": "medio-1", "mime_type": "image/webp"}}),
]


@pytest.mark.parametrize("tipo,contenido", GESTOS)
async def test_una_reaccion_o_un_sticker_no_son_una_respuesta(almacen, cuenta, tipo, contenido):
    crm = CrmLeccionesFalso()
    almacen.ingresar([entrada("g1", texto="").model_copy(update={"tipo": tipo, "contenido": contenido})])
    assert await worker(almacen, crm).una_vez() is False
    assert crm.avisos == []
