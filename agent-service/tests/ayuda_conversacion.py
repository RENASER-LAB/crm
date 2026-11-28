"""Ayudas de las pruebas del chat de ventas (spec 041): una petición neutra y un servicio con el falso, sin red."""
from __future__ import annotations

import copy
from contextlib import asynccontextmanager

from httpx import ASGITransport, AsyncClient

from event_agent.agents.conversacion.despacho import Despacho
from event_agent.api.app import create_app
from event_agent.proveedores.falso_chat import ProveedorFalsoChat
from event_agent.settings import Settings

TOKEN = "secreto-de-prueba"
HERRAMIENTAS = ["inscribir", "ofrecer_vip", "enviar_datos_pago", "enviar_grupo", "calificar", "pasar_a_humano"]

# Todo neutro: ninguna marca, precio ni texto real.
PETICION = {
    "version": 1,
    "turno": "t-0001",
    "instrucciones": "Atiende con calidez. Tu meta es que la persona se inscriba al evento.",
    "voz": "Cercana y breve.",
    "asistente": {"nombre": "Asistente Demo", "tono": "amable"},
    "textos": {"es_asistente": "Soy el asistente virtual del equipo.", "sin_dato": "Eso lo confirma una persona del equipo.",
               "pase_humano": "Te paso con una persona del equipo."},
    "hechos": {
        "campana": {"nombre": "Campaña de ejemplo"},
        "evento": {"slug": "taller-demo", "nombre": "Taller Demo", "fecha": "sábado 15 de noviembre a las 6 p. m.",
                   "lugar": "Auditorio Central", "entrada": {"gratis": False, "monto": "S/ 30.00", "cupos": 12}},
        "agendas": [{"ref": "a1", "nombre": "Llamada de diagnóstico"}],
        "grupo": True,
        "material": [{"ref": "m1", "nombre": "Guía de ejemplo"}],
    },
    "cerebro": [{"id": "faq-3", "tipo": "FAQ", "texto": "El taller dura 2 horas y se entrega certificado."},
                {"id": "doc-7", "tipo": "OBJECION", "texto": "Si no puedes asistir, te enviamos la grabación."}],
    "perfil": {"nombre": "Lucía", "negocio": "tienda de ropa", "temperatura": "TIBIO", "dolor": "pocas ventas", "notas": None},
    "historial": [{"autor": "lead", "cuando": "ayer 18:02", "texto": "Hola, vi el anuncio del taller"},
                  {"autor": "agente", "cuando": "ayer 18:03", "texto": "¡Hola Lucía! Con gusto te cuento."}],
    "mensajes_nuevos": [{"texto": "[[evento]]"}],
    "marcas_de_control": {"sospechoso": False, "pregunta_si_es_bot": False},
    "herramientas": HERRAMIENTAS,
    "limites": {"timeout_s": 20, "max_burbujas": 5},
}


def peticion(**cambios) -> dict:
    p = copy.deepcopy(PETICION)
    p.update(cambios)
    return p


def mensajes(*textos: str) -> list[dict]:
    return [{"texto": t} for t in textos]


def ajustes(**extra) -> Settings:
    base = dict(AGENTES_AUTH="falso", AGENTE_TOKEN=TOKEN, AGENTES_FALSO_ESCALA=0.01, AGENTE_CHAT_TIMEOUT_S=1.8,
                AGENTE_CHAT_MARGEN_S=0.15, AGENTE_CHAT_S_INICIAL_S=0.8)
    base.update(extra)
    return Settings(_env_file=None, **base)


def despacho_falso(settings: Settings | None = None, **kw) -> Despacho:
    s = settings or ajustes()
    return Despacho(ProveedorFalsoChat(s.agentes_falso_escala), tope_s=s.agente_chat_timeout_s, margen_s=s.agente_chat_margen_s,
                    cola_max=s.agente_chat_cola_max, s_inicial_s=s.agente_chat_s_inicial_s, **kw)


@asynccontextmanager
async def servicio(settings: Settings | None = None, **kw):
    """El servicio en proceso (lifespan arrancado) y un cliente HTTP contra él. Sin red, sin Codex y sin clave."""
    app = create_app(settings or ajustes(), **kw)
    async with app.router.lifespan_context(app), AsyncClient(transport=ASGITransport(app=app), base_url="http://prueba") as c:
        yield c, app


async def responder(cuerpo: dict, *, token: str | None = TOKEN, settings: Settings | None = None, **kw):
    cabeceras = {"X-Agente-Token": token} if token is not None else {}
    async with servicio(settings, **kw) as (c, _):
        return await c.post("/agent/conversacion/responder", json=cuerpo, headers=cabeceras)
