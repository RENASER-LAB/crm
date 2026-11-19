"""Baja de postulantes, aviso a EX con reintentos, retención y recorrido completo con el EX simulado
(spec 007: AC-17, AC-18, AC-24 y AC-26)."""

from datetime import timedelta

import httpx
import pytest
from postulantes_util import (
    INTERLOCUTOR,
    TELEFONO,
    EXHttp,
    anunciar,
    app_ex,
    aviso,
    espera,
    llamar,
    mensaje,
    vinculo_ok,
)

from renaser_conversacion.dominio import postulantes
from renaser_conversacion.dominio.contrato_ex import AvisoEX
from renaser_conversacion.dominio.modelos import Propuesta, ahora, nuevo_id
from renaser_conversacion.dominio.politica import es_baja
from renaser_conversacion.dominio.postulantes import PostulantesEX
from renaser_conversacion.infraestructura.ex import ExFake
from renaser_conversacion.infraestructura.meta import MetaFake
from renaser_conversacion.workers.envios import Despachador
from renaser_conversacion.workers.postulantes import BajasEX, PasoPostulantes
from renaser_conversacion.workers.retencion import Retencion
from renaser_conversacion.workers.turnos import Turnos


class SinIA:
    nombre = "sin-ia"

    async def responder(self, contexto):
        return Propuesta(respuesta="Respuesta de la IA de prueba.")


def uno(almacen, sql, params=()):
    with almacen.conexion() as conn:
        return conn.execute(sql, params).fetchone()


def todos(almacen, sql, params=()):
    with almacen.conexion() as conn:
        return conn.execute(sql, params).fetchall()


async def vincular(almacen, ex=None):
    anunciar(almacen)
    almacen.ingresar([mensaje("v1")])
    ex = ex or PasoPostulantes(almacen, EXHttp().responder("/vinculos", vinculo_ok("post-A")).cliente())
    assert await Turnos(almacen, SinIA(), None, ex).una_vez()


def despachar(almacen) -> MetaFake:
    canal = MetaFake()
    while Despachador(almacen, canal).una_vez():
        pass
    return canal


def adelantar_reintento(almacen):
    with almacen.conexion() as conn:
        conn.execute(
            "UPDATE trabajo_integracion SET next_at=now(),revision=revision+1 WHERE estado='PENDIENTE'"
        )


def trabajos_baja(almacen):
    return todos(almacen, "SELECT * FROM trabajo_integracion WHERE entity_type='baja_ex'")


@pytest.mark.parametrize(
    ("texto", "suprime"),
    [
        ("BAJA", True),
        ("  baja ", True),
        ("Baja", True),
        ("stop", True),
        ("No me escriban más, por favor", True),
        ("dar de baja", False),
        ("quiero la baja", False),
        ("no me escribieron mi QR", False),
    ],
)
def test_la_baja_suprime_como_el_ingreso(almacen, cuenta, texto, suprime):
    # La baja se reconoce como en el ingreso (`es_baja`); la spec 007 no cambia qué es una baja.
    assert es_baja(texto) is suprime
    almacen.ingresar([mensaje("b1", texto)])
    suprimido = uno(almacen, "SELECT 1 FROM supresion WHERE interlocutor=%s", (INTERLOCUTOR,))
    assert bool(suprimido) is suprime
    # Sin vínculo ni espera no hay nada que avisar a EX.
    assert trabajos_baja(almacen) == []


async def test_baja_escrita_con_naturalidad_de_un_vinculado_tambien_avisa_a_ex(almacen, cuenta):
    await vincular(almacen)
    almacen.ingresar([mensaje("b1", "No me escriban más, por favor")])
    v = uno(almacen, "SELECT * FROM vinculo_postulante")
    assert (v["estado"], v["motivo_cierre"]) == ("CERRADO", "BAJA")
    assert len(trabajos_baja(almacen)) == 1


async def test_baja_de_un_vinculado_cierra_revoca_y_avisa_a_ex_hasta_lograrlo(almacen, cuenta):
    await vincular(almacen)
    anunciar(almacen, ref="post-B")
    almacen.ingresar([mensaje("b1", "baja")])
    v = uno(almacen, "SELECT * FROM vinculo_postulante")
    assert (v["estado"], v["motivo_cierre"]) == ("CERRADO", "BAJA") and v["cerrado_at"] is not None
    aut = uno(almacen, "SELECT * FROM autorizacion_envio WHERE id=%s", (v["autorizacion_id"],))
    assert aut["estado"] == "REVOCADA"
    assert not todos(almacen, "SELECT 1 FROM espera_postulante")
    [trabajo] = trabajos_baja(almacen)
    assert (trabajo["tipo"], trabajo["origen"], trabajo["secuencia"]) == (
        "baja.ex",
        "conversation-service",
        1,
    )
    assert (
        trabajo["payload"] == {"telefono": TELEFONO}
        and trabajo["envelope_hash"]
        and trabajo["correlation_id"]
    )
    # Una segunda baja no encola otro trabajo ni rompe el ingreso.
    assert almacen.ingresar([mensaje("b2", "BAJA")])["aceptados"] == 1
    assert len(trabajos_baja(almacen)) == 1

    ex = EXHttp().responder("/bajas", httpx.Response(503), httpx.ConnectTimeout("sin respuesta"))
    bajas = BajasEX(almacen, ex.cliente(circuito_fallos=5))
    assert await bajas.una_vez()
    pendiente = trabajos_baja(almacen)[0]
    # Espera creciente antes del siguiente intento.
    assert pendiente["estado"] == "PENDIENTE" and pendiente["next_at"] > pendiente["created_at"]
    adelantar_reintento(almacen)
    assert await bajas.una_vez()
    adelantar_reintento(almacen)
    assert await bajas.una_vez()
    [hecho] = trabajos_baja(almacen)
    assert hecho["estado"] == "APLICADO" and hecho["intentos"] == 3
    assert ex.rutas() == ["/bajas"] * 3 and all(c == {"telefono": TELEFONO} for _, c in ex.peticiones)
    assert uno(almacen, "SELECT count(*) AS n FROM auditoria WHERE accion='ex:baja_comunicada'")["n"] == 1
    assert uno(almacen, "SELECT count(*) AS n FROM auditoria WHERE accion='ex:vinculo_cerrado'")["n"] == 1
    assert not await bajas.una_vez()


async def test_baja_rechazada_por_ex_queda_para_revision(almacen, cuenta):
    await vincular(almacen)
    almacen.ingresar([mensaje("b1", "BAJA")])
    ex = EXHttp().responder("/bajas", httpx.Response(400))
    assert await BajasEX(almacen, ex.cliente()).una_vez()
    [trabajo] = trabajos_baja(almacen)
    assert trabajo["estado"] == "INTERVENCION" and trabajo["resultado"]["reason"] == "ex_rechazo"
    assert uno(almacen, "SELECT count(*) AS n FROM auditoria WHERE accion='ex:baja_rechazada'")["n"] == 1


async def test_baja_en_conflicto_con_ex_usa_los_estados_terminales_de_sincronizacion(almacen, cuenta):
    await vincular(almacen)
    almacen.ingresar([mensaje("b1", "BAJA")])
    ex = EXHttp().responder("/bajas", httpx.Response(409))
    assert await BajasEX(almacen, ex.cliente()).una_vez()
    [trabajo] = trabajos_baja(almacen)
    assert trabajo["estado"] == "CONFLICTO" and trabajo["resultado"]["status"] == 409
    # Terminal: no se vuelve a llamar a EX.
    assert not await BajasEX(almacen, ex.cliente()).una_vez()
    assert ex.rutas() == ["/bajas"]


async def test_numero_solo_anunciado_que_pide_la_baja_tambien_se_comunica(almacen, cuenta):
    anunciar(almacen)
    almacen.ingresar([mensaje("b1", "BAJA")])
    assert not todos(almacen, "SELECT 1 FROM espera_postulante")
    assert len(trabajos_baja(almacen)) == 1


async def test_recorrido_completo_con_el_ex_simulado(almacen, cuenta):
    with almacen.conexion() as conn:
        for nombre in set(postulantes.PLANTILLAS.values()):
            conn.execute(
                """INSERT INTO plantilla_autorizada(id,ambito,cuenta_id,nombre,idioma,estado,finalidad,
                variables,fuente,valid_until) VALUES(%s,%s,%s,%s,'es','APROBADA','POSTULACION',%s,
                'fixture',%s)""",
                (
                    nuevo_id(),
                    cuenta["ambito"],
                    cuenta["id"],
                    nombre,
                    ["1", "2"],
                    ahora() + timedelta(days=30),
                ),
            )
    fake = ExFake(almacen)
    paso = PasoPostulantes(almacen, fake)
    with app_ex(almacen) as api:
        assert llamar(api, "/v1/ex/esperas", espera()).status_code == 204
        almacen.ingresar([mensaje("f1", "")])
        assert await Turnos(almacen, SinIA(), None, paso).una_vez()
        bienvenida = todos(almacen, "SELECT m.texto FROM envio e JOIN mensaje m ON m.id=e.mensaje_id")[-1][
            "texto"
        ]
        assert bienvenida == (
            "¡Hola, Postulante de prueba! 👋 Ya estamos conectados.\n\n"
            "📌 *Vacante de prueba*\nEstamos calificando tus respuestas. Suele tardar poco.\n\n"
            "Te avisaremos por aquí cuando te toque hacer algo.\n\n"
            "Elige una opción en «Ver opciones» 👇"
        )
        cuerpo = aviso()
        assert llamar(api, "/v1/ex/avisos", cuerpo).status_code == 202
        canal = despachar(almacen)
        assert len(canal.enviados) == 2
        almacen.ingresar([mensaje("f2", "¿Cómo voy?")])
        assert await Turnos(almacen, SinIA(), None, paso).una_vez()
        novedades = todos(
            almacen, "SELECT m.texto FROM mensaje m WHERE direccion='SALIENTE' ORDER BY secuencia"
        )
        assert novedades[-1]["texto"] == (
            "*Tu proceso en RENASER* 💼\n\n"
            "📌 *Vacante de prueba*\nEstamos calificando tus respuestas. Suele tardar poco.\n\n"
            "Elige una opción en «Ver opciones» 👇"
        )
        almacen.ingresar([mensaje("f3", "BAJA")])
        assert await BajasEX(almacen, fake).una_vez()
    assert fake.bajas == [TELEFONO]
    assert trabajos_baja(almacen)[0]["estado"] == "APLICADO"
    # Sin espera, el EX simulado responde SIN_ANUNCIO.
    sin = await ExFake(almacen).vincular("+51911111111", "w", "", ahora())
    assert sin.codigo == "SIN_ANUNCIO"


async def test_purga_de_retencion_con_vinculos_y_avisos(almacen, cuenta):
    await vincular(almacen)
    PostulantesEX(almacen).avisar(AvisoEX.model_validate(aviso()))
    despachar(almacen)
    with almacen.conexion() as conn:
        conn.execute("UPDATE mensaje SET occurred_at=now()-interval '120 days',revision=revision+1")
        # created_at es inmutable por trigger; se apaga solo en esta transacción (dueño del esquema).
        conn.execute("ALTER TABLE conversacion DISABLE TRIGGER revision_creciente")
        conn.execute("UPDATE conversacion SET created_at=now()-interval '120 days'")
        conn.execute("ALTER TABLE conversacion ENABLE TRIGGER revision_creciente")
    almacen.settings.retencion_historial_dias = 90
    try:
        assert Retencion(almacen).purgar_retencion() == 1
    finally:
        almacen.settings.retencion_historial_dias = None
    for tabla in ("vinculo_postulante", "aviso_ex", "envio", "conversacion"):
        assert not todos(almacen, f"SELECT 1 FROM {tabla}"), tabla  # noqa: S608


async def test_borrar_a_la_persona_borra_esperas_vinculos_y_avisos(almacen, cuenta):
    await vincular(almacen)
    PostulantesEX(almacen).avisar(AvisoEX.model_validate(aviso()))
    PostulantesEX(almacen).avisar(AvisoEX.model_validate(aviso(ref="post-Z")))  # Omitido: sin vínculo.
    anunciar(almacen, ref="post-B")
    resultado = Retencion(almacen).eliminar_sujeto(cuenta["ambito"], INTERLOCUTOR, "admin")
    conteos = resultado["conteos"]
    assert (conteos["vinculo_postulante"], conteos["aviso_ex"], conteos["espera_postulante"]) == (1, 2, 1)
    for tabla in (
        "vinculo_postulante",
        "aviso_ex",
        "espera_postulante",
        "conversacion",
        "autorizacion_envio",
    ):
        assert not todos(almacen, f"SELECT 1 FROM {tabla}"), tabla  # noqa: S608


def test_migracion_018_lista_y_aditiva(almacen, cuenta):
    assert almacen.listo()
    almacen.ingresar([mensaje("m1")])
    assert uno(almacen, "SELECT postulante FROM conversacion")["postulante"] is False
    with almacen.conexion() as conn:
        for tabla in ("espera_postulante", "vinculo_postulante", "aviso_ex"):
            assert conn.execute(f"SELECT count(*) AS n FROM {tabla}").fetchone()["n"] == 0  # noqa: S608
        conn.execute(
            """INSERT INTO plantilla_autorizada(id,ambito,cuenta_id,nombre,idioma,estado,finalidad,variables,
            fuente,valid_until) VALUES(%s,%s,%s,'avance_postulacion','es','APROBADA','POSTULACION','{1,2}',
            'fixture',now()+interval '1 day')""",
            (nuevo_id(), cuenta["ambito"], cuenta["id"]),
        )
