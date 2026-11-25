"""B-06 (spec 041): una prueba por herramienta y su caso contrario, con puertos falsos."""

import pytest

from renaser_conversacion.dominio.agente_herramientas import Hechos, Herramientas
from renaser_conversacion.dominio.agente_salida import HERRAMIENTAS, AccionPropuesta
from renaser_conversacion.dominio.modelos import ErrorDominio, Propuesta

TURNO = {"id": "conv-1", "ultima_entrada_secuencia": 5}
EVENTO = {"slug": "taller-ej", "nombre": "Taller de ejemplo", "id": "pub-1", "inscribible": True}
PAGO = {"gratis": False, "monto": "S/ 30.00", "cupos": 5}
GRATIS = {"gratis": True}


class Puertos:
    def __init__(self, crm_caido=False, vip=False):
        self.llamadas, self.crm_caido, self.vip = [], crm_caido, vip

    async def oferta_de_entrada(self, turno, evento):
        self.llamadas.append(("oferta", evento["slug"]))
        return Propuesta(respuesta="¿Te inscribo?", motivo="inscripcion_consentimiento")

    async def grupo(self, turno):
        self.llamadas.append(("grupo",))
        return Propuesta(respuesta="Grupo: https://chat.whatsapp.com/ABCDEFGHIJ", motivo="grupo_enlace")

    async def cita(self, turno, agenda_id):
        self.llamadas.append(("cita", agenda_id))
        return Propuesta(respuesta="Horarios", motivo="cita:lista")

    async def calificar(self, turno, parametros, clave):
        if self.crm_caido:
            raise ErrorDominio("crm_temporal", "CRM caído", 503, True)
        self.llamadas.append(("calificar", parametros))
        return True

    async def etapa(self, turno, evento, etapa, clave):
        if self.crm_caido:
            raise ErrorDominio("crm_temporal", "CRM caído", 503, True)
        self.llamadas.append(("etapa", etapa))
        return True, None

    def vip_ofrecido(self, turno, evento_ref):
        return self.vip


def hechos(entrada=PAGO, perfil=None, **kw):
    base = {
        "eventos": [EVENTO],
        "entrada": entrada,
        "perfil": {"asistio": False, "tieneCita": False, "pagoValidado": False, "inscrita": False}
        | (perfil or {}),
        "agendas": [{"ref": "a1", "nombre": "Asesoría", "id": "ag-1", "agente_solo_tras_evento": True}],
        "tiene_grupo": True,
    }
    return Hechos(**(base | kw))


async def correr(*acciones, h=None, puertos=None, ofrecidas=HERRAMIENTAS):
    puertos = puertos or Puertos()
    acc = [AccionPropuesta(herramienta=n, parametros=p) for n, p in acciones]
    return await Herramientas(puertos).ejecutar(TURNO, h or hechos(), acc, list(ofrecidas)), puertos


async def una(nombre, parametros=None, **kw):
    resultados, puertos = await correr((nombre, parametros or {}), **kw)
    return resultados[0], puertos


# ---- 1 · inscribir ----
async def test_inscribir_deja_pendiente_la_pregunta_con_consentimiento_y_no_inscribe():
    r, puertos = await una("inscribir", {"evento": "taller-ej"})
    assert (r.estado, r.motivo) == ("PENDIENTE", None) and r.propuesta.respuesta == "¿Te inscribo?"
    assert puertos.llamadas == [("oferta", "taller-ej")]


@pytest.mark.parametrize(
    ("params", "perfil", "motivo"),
    [
        ({"evento": "otro"}, {}, "evento_no_permitido"),
        ({"evento": "taller-ej"}, {"inscrita": True}, "ya_inscrita"),
    ],
)
async def test_inscribir_contrario(params, perfil, motivo):
    r, _ = await una("inscribir", params, h=hechos(perfil=perfil))
    assert (r.estado, r.motivo) == ("RECHAZADA", motivo) and r.propuesta is None


# ---- 2 · ofrecer_vip ----
async def test_ofrecer_vip_una_vez_en_evento_de_pago_con_cupos():
    r, _ = await una("ofrecer_vip", {"evento": "taller-ej"})
    assert r.estado == "EJECUTADA" and r.reserva_vip == "taller-ej" and r.propuesta is not None


@pytest.mark.parametrize(
    ("entrada", "vip", "motivo"),
    [
        ({"gratis": False, "monto": "S/ 30.00", "cupos": 0}, False, "sin_cupos"),
        (PAGO, True, "ya_ofrecido"),
        ({**PAGO, "yaOfrecida": True}, False, "ya_ofrecido"),
        (GRATIS, False, "sin_entrada_de_pago"),
    ],
)
async def test_ofrecer_vip_contrario(entrada, vip, motivo):
    r, _ = await una("ofrecer_vip", {"evento": "taller-ej"}, h=hechos(entrada), puertos=Puertos(vip=vip))
    assert (r.estado, r.motivo) == ("RECHAZADA", motivo)


# ---- 3 · enviar_datos_pago ----
async def test_enviar_datos_pago_con_la_entrada_del_evento():
    r, _ = await una("enviar_datos_pago", {"producto": "taller-ej"})
    assert r.estado == "PENDIENTE" and r.propuesta is not None


async def test_enviar_datos_pago_con_el_programa_se_rechaza():
    r, puertos = await una("enviar_datos_pago", {"producto": "programa-completo"})
    assert (r.estado, r.motivo) == ("RECHAZADA", "producto_no_permitido") and puertos.llamadas == []


async def test_enviar_datos_pago_en_evento_gratuito_se_rechaza():
    r, _ = await una("enviar_datos_pago", {"producto": "taller-ej"}, h=hechos(GRATIS))
    assert r.motivo == "sin_entrada_de_pago"


# ---- 4 · registrar_captura ----
async def test_registrar_captura_siempre_deriva():
    r, _ = await una("registrar_captura", {"imagen": "x"})
    assert r.estado == "EJECUTADA" and r.derivar and r.pase == "pago"


# ---- 5 · enviar_grupo ----
async def test_grupo_vip_sin_pago_validado_se_rechaza():
    r, puertos = await una("enviar_grupo")
    assert (r.estado, r.motivo) == ("RECHAZADA", "grupo_vip_sin_pago_validado") and puertos.llamadas == []


async def test_grupo_vip_con_pago_validado_por_una_persona_sale():
    r, _ = await una("enviar_grupo", h=hechos(perfil={"pagoValidado": True}))
    assert r.estado == "EJECUTADA" and "chat.whatsapp.com" in r.propuesta.respuesta


async def test_grupo_gratuito_exige_estar_inscrita():
    r, _ = await una("enviar_grupo", h=hechos(GRATIS))
    assert r.motivo == "sin_inscripcion"
    r, _ = await una("enviar_grupo", h=hechos(GRATIS, perfil={"inscrita": True}))
    assert r.estado == "EJECUTADA"


async def test_grupo_sin_perfil_del_crm_falla_cerrado():
    h = hechos()
    h.perfil = None
    r, _ = await una("enviar_grupo", h=h)
    assert r.motivo == "crm_no_disponible"


# ---- 6 · calificar ----
async def test_calificar_guarda_lo_comercial():
    p = {"negocio": "Tienda de ropa", "temperatura": "TIBIO", "dolor": "pocas ventas"}
    r, puertos = await una("calificar", p)
    assert r.estado == "EJECUTADA" and puertos.llamadas == [("calificar", p)]


@pytest.mark.parametrize(
    ("params", "motivo"),
    [
        ({"notas": "tiene cáncer"}, "tema_delicado"),
        ({"dolor": "estoy en depresión"}, "tema_delicado"),
        ({"temperatura": "HIRVIENDO"}, "temperatura_invalida"),
        ({"notas": "x" * 501}, "largo_invalido"),
        ({"telefono": "51999"}, "parametros_invalidos"),
        ({}, "parametros_invalidos"),
    ],
)
async def test_calificar_rechaza_lo_delicado_lo_largo_y_lo_ajeno(params, motivo):
    r, puertos = await una("calificar", params)
    assert (r.estado, r.motivo) == ("RECHAZADA", motivo) and puertos.llamadas == []
    if motivo == "tema_delicado":
        assert r.derivar and r.pase == "delicado" and r.parametros == {}  # nada se copia a `agente_accion`


# ---- 7 · cambiar_etapa ----
async def test_cambiar_etapa_cita_con_cita_agendada():
    r, puertos = await una(
        "cambiar_etapa", {"etapa": "CITA", "evento": "taller-ej"}, h=hechos(perfil={"tieneCita": True})
    )
    assert r.estado == "EJECUTADA" and puertos.llamadas == [("etapa", "CITA")]


@pytest.mark.parametrize(
    ("etapa", "motivo"),
    [("CLIENTE", "etapa_no_permitida"), ("PERDIDO", "etapa_no_permitida"), ("CITA", "sin_cita")],
)
async def test_cambiar_etapa_contrario(etapa, motivo):
    r, puertos = await una("cambiar_etapa", {"etapa": etapa, "evento": "taller-ej"})
    assert (r.estado, r.motivo) == ("RECHAZADA", motivo) and puertos.llamadas == []


# ---- 8 · pasar_a_humano ----
async def test_pasar_a_humano_con_resumen():
    r, _ = await una("pasar_a_humano", {"motivo": "sin_dato", "resumen": "Pregunta por estacionamiento"})
    assert r.estado == "EJECUTADA" and r.derivar and r.parametros["resumen"].startswith("Pregunta")


async def test_pasar_a_humano_con_resumen_delicado_no_lo_guarda():
    r, _ = await una("pasar_a_humano", {"motivo": "sin_dato", "resumen": "Tiene una enfermedad grave"})
    assert r.pase == "delicado" and r.parametros["resumen"] == ""


async def test_pasar_a_humano_motivo_fuera_de_la_lista():
    r, _ = await una("pasar_a_humano", {"motivo": "porque_si"})
    assert (r.estado, r.motivo) == ("RECHAZADA", "motivo_invalido") and not r.derivar


# ---- 9 · agendar_cita ----
async def test_agendar_cita_antes_de_asistir_se_rechaza():
    r, puertos = await una("agendar_cita", {"agenda": "a1"})
    assert (r.estado, r.motivo) == ("RECHAZADA", "aun_no_asistio") and puertos.llamadas == []


async def test_agendar_cita_tras_asistir_muestra_los_horarios():
    r, puertos = await una("agendar_cita", {"agenda": "Asesoría"}, h=hechos(perfil={"asistio": True}))
    assert r.estado == "EJECUTADA" and puertos.llamadas == [("cita", "ag-1")]


async def test_agendar_cita_sin_la_regla_de_solo_tras_evento():
    h = hechos()
    h.agendas[0]["agente_solo_tras_evento"] = False
    r, _ = await una("agendar_cita", {"agenda": "a1"}, h=h)
    assert r.estado == "EJECUTADA"


async def test_agendar_cita_sin_agenda():
    r, _ = await una("agendar_cita", {"agenda": "a9"})
    assert r.motivo == "sin_agenda"


# ---- 10 · detener_mensajes ----
async def test_detener_mensajes_es_baja_y_silencio_total():
    r, _ = await una("detener_mensajes")
    assert r.estado == "EJECUTADA" and r.baja and r.silencio and r.propuesta is None


# ---- reglas comunes ----
async def test_una_herramienta_fuera_de_la_lista_cerrada():
    r, _ = await una("borrar_todo")
    assert (r.herramienta, r.estado, r.motivo) == ("desconocida", "RECHAZADA", "herramienta_desconocida")


async def test_una_herramienta_no_ofrecida_en_este_turno():
    r, _ = await una("inscribir", {"evento": "taller-ej"}, ofrecidas=["calificar"])
    assert r.motivo == "no_disponible"


async def test_una_sola_accion_de_dinero_o_inscripcion_por_turno():
    resultados, _ = await correr(
        ("inscribir", {"evento": "taller-ej"}),
        ("enviar_datos_pago", {"producto": "taller-ej"}),
        ("calificar", {"notas": "ok"}),
    )
    assert [r.estado for r in resultados] == ["PENDIENTE", "RECHAZADA", "EJECUTADA"]
    assert resultados[1].motivo == "una_accion_fuerte_por_turno"


async def test_el_crm_caido_deja_la_accion_rechazada_sin_afirmar_nada():
    r, _ = await una("calificar", {"notas": "ok"}, puertos=Puertos(crm_caido=True))
    assert (r.estado, r.motivo) == ("RECHAZADA", "crm_no_disponible") and r.propuesta is None
    r, _ = await una(
        "cambiar_etapa",
        {"etapa": "CITA", "evento": "taller-ej"},
        h=hechos(perfil={"tieneCita": True}),
        puertos=Puertos(crm_caido=True),
    )
    assert r.motivo == "crm_no_disponible"
