import json
from datetime import UTC, datetime

import httpx
import pytest

from renaser_conversacion.portero.canales.instagram import MetaInstagram
from renaser_conversacion.portero.canales.puerto import (
    Boton,
    Canal,
    Contenido,
    ContextoEnvio,
    CuentaRed,
    Destino,
    EfectoCuenta,
    EstadoResultado,
)

TOKEN = "EAAtoken-de-pagina-super-secreto"
IG = "17841400000000001"
PAGINA = "1055550000000009"
CUENTA = CuentaRed(
    id="c1", red="instagram", id_externo=IG, credencial=TOKEN, id_pagina=PAGINA
)
CTX = ContextoEnvio("e1", "PRIVADA_7D")
AHORA = datetime(2026, 10, 15, tzinfo=UTC)


class Servidor:
    """Transporte falso: registra las peticiones y responde lo programado."""

    def __init__(self, *respuestas):
        self.respuestas = list(respuestas)
        self.peticiones: list[httpx.Request] = []

    def __call__(self, req: httpx.Request) -> httpx.Response:
        self.peticiones.append(req)
        if not self.respuestas:
            return httpx.Response(200, json={"message_id": "m-ok", "recipient_id": "1"})
        r = self.respuestas.pop(0)
        if isinstance(r, Exception):
            raise r
        return r


def canal(*respuestas, **kw):
    s = Servidor(*respuestas)
    return MetaInstagram(cliente=httpx.Client(transport=httpx.MockTransport(s)), reloj=lambda: AHORA, **kw), s


def error(codigo, sub=None, http=400):
    return httpx.Response(http, json={"error": {"code": codigo, "error_subcode": sub, "message": "x"}})


def cuerpo(req):
    return json.loads(req.content)


def test_cumple_el_puerto():
    assert isinstance(canal()[0], Canal)


def test_respuesta_privada_usa_comment_id_y_cabecera_authorization():
    c, s = canal()
    r = c.enviar(CUENTA, Destino(comentario_id="cm1"), Contenido("Hola, te escribo por aquí"), CTX)
    assert r.estado == EstadoResultado.ENTREGADO and r.id_externo == "m-ok"
    req = s.peticiones[0]
    assert req.method == "POST"
    assert req.url.host == "graph.facebook.com"
    assert req.url.path == f"/v26.0/{PAGINA}/messages"
    assert cuerpo(req) == {
        "recipient": {"comment_id": "cm1"},
        "message": {"text": "Hola, te escribo por aquí"},
    }
    assert req.headers["authorization"] == f"Bearer {TOKEN}"
    assert TOKEN not in str(req.url) and not req.url.query


def test_dm_a_persona():
    c, s = canal()
    c.enviar(CUENTA, Destino(persona_id="u9"), Contenido("Hola"), CTX)
    assert cuerpo(s.peticiones[0])["recipient"] == {"id": "u9"}


def test_comentario_manda_sobre_persona():
    c, s = canal()
    c.enviar(CUENTA, Destino(persona_id="u9", comentario_id="cm1"), Contenido("Hola"), CTX)
    assert cuerpo(s.peticiones[0])["recipient"] == {"comment_id": "cm1"}


def test_boton_con_enlace_va_como_plantilla_con_limites():
    botones = tuple(
        Boton(f"Titulo muy largo número {i} ......", url=f"https://wa.me/51?text={i}") for i in range(5)
    )
    c, s = canal()
    c.enviar(CUENTA, Destino(persona_id="u9"), Contenido("x" * 900, botones), CTX)
    plantilla = cuerpo(s.peticiones[0])["message"]["attachment"]["payload"]
    assert plantilla["template_type"] == "button"
    assert len(plantilla["text"]) == 640
    assert len(plantilla["buttons"]) == 3
    assert all(len(b["title"]) <= 20 and b["type"] == "web_url" for b in plantilla["buttons"])


def test_boton_rechazado_reintenta_una_vez_como_texto_con_enlace():
    c, s = canal(error(100))
    r = c.enviar(
        CUENTA,
        Destino(persona_id="u9"),
        Contenido("Tu catálogo", (Boton("Abrir", url="https://wa.me/51"),)),
        CTX,
    )
    assert r.estado == EstadoResultado.ENTREGADO
    assert len(s.peticiones) == 2
    assert cuerpo(s.peticiones[1])["message"] == {"text": "Tu catálogo\nAbrir: https://wa.me/51"}


def test_si_el_respaldo_tambien_falla_conserva_su_resultado():
    c, s = canal(error(100), error(190))
    r = c.enviar(CUENTA, Destino(persona_id="u9"), Contenido("x", (Boton("A", url="https://x.pe"),)), CTX)
    assert r.efecto == EfectoCuenta.REQUIERE_RECONEXION
    assert len(s.peticiones) == 2


def test_error_100_sin_botones_no_reintenta():
    c, s = canal(error(100))
    r = c.enviar(CUENTA, Destino(persona_id="u9"), Contenido("x"), CTX)
    assert r.estado == EstadoResultado.RECHAZADO_DEFINITIVO and len(s.peticiones) == 1


@pytest.mark.parametrize(
    ("respuesta", "estado"),
    [
        (error(190), EstadoResultado.RECHAZADO_DEFINITIVO),
        (error(4), EstadoResultado.REINTENTABLE),
        (error(1, http=500), EstadoResultado.INCIERTO),
        (httpx.Response(502, text="<html>bad gateway</html>"), EstadoResultado.INCIERTO),
        (httpx.Response(200, json={"algo": "raro"}), EstadoResultado.INCIERTO),
        (httpx.ReadTimeout("tiempo"), EstadoResultado.INCIERTO),
        (httpx.ConnectError("sin red"), EstadoResultado.INCIERTO),
    ],
)
def test_clasificacion_de_resultados(respuesta, estado):
    c, s = canal(respuesta)
    assert c.enviar(CUENTA, Destino(persona_id="u"), Contenido("x"), CTX).estado == estado
    assert len(s.peticiones) == 1  # nunca un reintento ciego


def test_sin_destinatario_se_rechaza_sin_llamar():
    c, s = canal()
    assert c.enviar(CUENTA, Destino(), Contenido("x"), CTX).estado == EstadoResultado.RECHAZADO_DEFINITIVO
    assert not s.peticiones


def test_respuesta_publica():
    c, s = canal(httpx.Response(200, json={"id": "rep1"}))
    r = c.responder_comentario(CUENTA, "cm1", "¡Te lo enviamos por mensaje!")
    assert r.id_externo == "rep1"
    assert s.peticiones[0].url.path == "/v26.0/cm1/replies"
    assert cuerpo(s.peticiones[0]) == {"message": "¡Te lo enviamos por mensaje!"}
    assert c.responder_comentario(CUENTA, "cm1", "  ").estado == EstadoResultado.RECHAZADO_DEFINITIVO


def test_version_de_api_configurable():
    c, s = canal(version="v23.0")
    c.responder_comentario(CUENTA, "cm1", "hola")
    assert s.peticiones[0].url.path.startswith("/v23.0/")


def test_salud_ok_token_malo_y_sin_red():
    c, s = canal(
        httpx.Response(200, json={"user_id": "1", "username": "x"}), httpx.Response(200, json={"data": [{}]})
    )
    h = c.salud(CUENTA)
    assert h.ok and h.webhook_suscrito is True
    assert s.peticiones[0].url.host == "graph.facebook.com"
    assert s.peticiones[0].url.path == f"/v26.0/{IG}"
    assert s.peticiones[0].url.params["fields"] == "username"
    assert s.peticiones[1].url.path == f"/v26.0/{PAGINA}/subscribed_apps"
    assert c.salud(CUENTA) is not None
    c, _ = canal(error(190))
    h = c.salud(CUENTA)
    assert not h.ok and "reconectar" in h.ultimo_error
    c, _ = canal(httpx.ConnectError("x"))
    assert not c.salud(CUENTA).ok


def test_salud_no_filtra_el_token():
    c, _ = canal(error(190))
    assert TOKEN not in repr(c.salud(CUENTA))


def test_no_hay_renovacion_el_token_de_system_user_no_vence():
    c, s = canal()
    assert c.renovar(CUENTA) is None
    assert not s.peticiones  # ni una llamada a Meta


def test_sin_id_de_pagina_escribe_a_me_con_el_token_de_pagina():
    c, s = canal()
    sin_pagina = CuentaRed(id="c1", red="instagram", id_externo=IG, credencial=TOKEN)
    c.enviar(sin_pagina, Destino(persona_id="u9"), Contenido("Hola"), CTX)
    assert s.peticiones[0].url.path == "/v26.0/me/messages"


def test_sondeo_usa_el_id_de_usuario_de_instagram():
    c, s = canal(
        httpx.Response(200, json={"data": [{"id": "media1"}]}),
        httpx.Response(
            200,
            json={
                "data": [
                    {
                        "id": "cm1",
                        "text": "info",
                        "timestamp": "2026-10-15T10:00:00+0000",
                        "from": {"id": "u9", "username": "ana"},
                    }
                ]
            },
        ),
    )
    pubs = c.publicaciones_recientes(CUENTA, 3)
    assert pubs == ["media1"]
    assert s.peticiones[0].url.path == f"/v26.0/{IG}/media"
    evs = c.sondear_comentarios(CUENTA, pubs, datetime(2026, 10, 15, tzinfo=UTC))
    assert s.peticiones[1].url.path == "/v26.0/media1/comments"
    assert [e.comentario_id for e in evs] == ["cm1"]


def test_la_firma_acepta_ambos_secretos():
    from renaser_conversacion.portero.canales.firma import firma_esperada

    c, _ = canal(secretos=["ig", "fb"])
    cuerpo_ = b"{}"
    assert c.verificar({"X-Hub-Signature-256": firma_esperada("fb", cuerpo_)}, cuerpo_)
    assert not c.verificar({"X-Hub-Signature-256": firma_esperada("otro", cuerpo_)}, cuerpo_)


def test_normalizar_acumula_descartes():
    c, _ = canal()
    carga = {
        "object": "instagram",
        "entry": [{"id": "1", "messaging": [{"sender": {"id": "1"}, "message": {"mid": "m", "text": "x"}}]}],
    }
    assert c.normalizar(carga) == [] and c.descartados["propio"] == 1
