import json

import httpx

from renaser_conversacion.portero.canales.messenger import MetaMessenger
from renaser_conversacion.portero.canales.parser_messenger import normalizar_messenger
from renaser_conversacion.portero.canales.puerto import (
    Boton,
    Canal,
    Contenido,
    ContextoEnvio,
    CuentaRed,
    Destino,
    EstadoResultado,
    TipoEvento,
)

PAGINA = "104000000000001"
CUENTA = CuentaRed(id="p1", red="messenger", id_externo=PAGINA, credencial="EAAtoken-pagina")


def feed(**v):
    base = {
        "item": "comment",
        "verb": "add",
        "comment_id": f"{PAGINA}_c1",
        "post_id": f"{PAGINA}_p1",
        "parent_id": f"{PAGINA}_p1",
        "from": {"id": "9001", "name": "Nombre Real"},
        "message": "CATÁLOGO",
        "created_time": 1760000000,
    }
    return {
        "object": "page",
        "entry": [{"id": PAGINA, "time": 1760000001, "changes": [{"field": "feed", "value": {**base, **v}}]}],
    }


def test_comentario_de_pagina_no_copia_el_nombre():
    e = normalizar_messenger(feed()).eventos[0]
    assert e.tipo == TipoEvento.COMENTARIO and e.red == "messenger"
    assert e.evento_id == f"messenger:{PAGINA}:{PAGINA}_c1"
    assert e.persona.id_externo == "9001" and e.persona.usuario is None
    assert "Nombre Real" not in repr(e)
    assert e.comentario_padre_id is None  # el padre es la propia publicación
    assert e.publicacion == f"{PAGINA}_p1"


def test_respuesta_a_comentario_conserva_el_padre():
    e = normalizar_messenger(feed(parent_id=f"{PAGINA}_c0")).eventos[0]
    assert e.comentario_padre_id == f"{PAGINA}_c0"


def test_descartes():
    for carga, motivo in [
        (feed(**{"from": {"id": PAGINA}}), "propio"),
        (feed(verb="remove"), "eliminado"),
        (feed(verb="edited"), "campo_ignorado"),
        (feed(item="reaction"), "campo_ignorado"),
    ]:
        p = normalizar_messenger(carga)
        assert p.eventos == [] and p.descartados[motivo] == 1
    assert normalizar_messenger({"object": "instagram", "entry": []}).descartados["forma_desconocida"] == 1


def test_mensajeria_comparte_el_parser_y_descarta_eco():
    carga = {
        "object": "page",
        "entry": [
            {
                "id": PAGINA,
                "messaging": [
                    {
                        "sender": {"id": "9001"},
                        "timestamp": 1760000000000,
                        "message": {"mid": "m1", "text": "hola"},
                    },
                    {
                        "sender": {"id": "9001"},
                        "timestamp": 1760000001000,
                        "message": {"mid": "m2", "text": "x", "is_echo": True},
                    },
                    {
                        "sender": {"id": "9001"},
                        "postback": {"payload": "cat:ver", "title": "Ver"},
                        "timestamp": 1760000002000,
                    },
                ],
            }
        ],
    }
    p = normalizar_messenger(carga)
    assert [e.tipo for e in p.eventos] == [TipoEvento.MENSAJE, TipoEvento.BOTON]
    assert p.descartados["eco"] == 1


class Servidor:
    def __init__(self, *respuestas):
        self.respuestas = list(respuestas)
        self.peticiones = []

    def __call__(self, req):
        self.peticiones.append(req)
        return self.respuestas.pop(0) if self.respuestas else httpx.Response(200, json={"message_id": "m-ok"})


def canal(*respuestas):
    s = Servidor(*respuestas)
    return MetaMessenger(cliente=httpx.Client(transport=httpx.MockTransport(s))), s


def test_cumple_el_puerto_y_no_renueva():
    c, _ = canal()
    assert isinstance(c, Canal) and c.renovar(CUENTA) is None
    assert c.capacidades(CUENTA).respuesta_privada and not c.capacidades(CUENTA).historias


def test_respuesta_privada_a_comentario_de_pagina():
    c, s = canal()
    r = c.enviar(
        CUENTA, Destino(comentario_id=f"{PAGINA}_c1"), Contenido("Hola"), ContextoEnvio("e1", "PRIVADA_7D")
    )
    assert r.estado == EstadoResultado.ENTREGADO
    req = s.peticiones[0]
    assert req.url.host == "graph.facebook.com" and req.url.path == f"/v21.0/{PAGINA}/messages"
    assert json.loads(req.content) == {
        "recipient": {"comment_id": f"{PAGINA}_c1"},
        "messaging_type": "RESPONSE",
        "message": {"text": "Hola"},
    }
    assert req.headers["authorization"] == "Bearer EAAtoken-pagina" and not req.url.query


def test_boton_y_respaldo_como_texto():
    c, s = canal(httpx.Response(400, json={"error": {"code": 100}}))
    r = c.enviar(
        CUENTA,
        Destino(persona_id="9001"),
        Contenido("Tu catálogo", (Boton("Abrir", url="https://wa.me/51"),)),
        ContextoEnvio("e1"),
    )
    assert r.estado == EstadoResultado.ENTREGADO
    assert (
        json.loads(s.peticiones[0].content)["message"]["attachment"]["payload"]["buttons"][0]["type"]
        == "web_url"
    )
    assert json.loads(s.peticiones[1].content)["message"] == {"text": "Tu catálogo\nAbrir: https://wa.me/51"}


def test_respuesta_publica_usa_comments_y_salud_consulta_la_pagina():
    c, s = canal(
        httpx.Response(200, json={"id": "r1"}),
        httpx.Response(200, json={"id": PAGINA, "name": "Renaser"}),
        httpx.Response(200, json={"data": []}),
    )
    assert c.responder_comentario(CUENTA, f"{PAGINA}_c1", "Te escribimos").id_externo == "r1"
    assert s.peticiones[0].url.path == f"/v21.0/{PAGINA}_c1/comments"
    h = c.salud(CUENTA)
    assert h.ok and h.webhook_suscrito is False
    assert s.peticiones[1].url.path == f"/v21.0/{PAGINA}"
