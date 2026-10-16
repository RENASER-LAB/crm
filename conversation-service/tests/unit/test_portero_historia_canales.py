"""Leer el historial reciente de Meta (Conversations API) con un Meta falso: solo GET, token en la cabecera,
límites, pagina con el cursor, quién escribió y errores en lenguaje simple. Nada contra Meta real."""

from datetime import UTC, datetime, timedelta

import httpx
import pytest

from renaser_conversacion.portero.canales.historia import (
    MAX_MENSAJES,
    MAX_PAGINAS,
    ErrorHistoria,
    traducir_error,
)
from renaser_conversacion.portero.canales.instagram import MetaInstagram
from renaser_conversacion.portero.canales.messenger import MetaMessenger
from renaser_conversacion.portero.canales.puerto import CuentaRed

TOKEN = "EAAtoken-de-pagina-super-secreto"
IG = "17841400000000001"
PAGINA = "1055550000000009"
PERSONA = "9001"
AHORA = datetime(2026, 10, 16, 12, 0, tzinfo=UTC)
CUENTA_IG = CuentaRed(id="c1", red="instagram", id_externo=IG, credencial=TOKEN, id_pagina=PAGINA)
CUENTA_FB = CuentaRed(id="c2", red="messenger", id_externo=PAGINA, credencial=TOKEN)


def iso(**kw) -> str:
    return (AHORA - timedelta(**kw)).strftime("%Y-%m-%dT%H:%M:%S+0000")


def mensaje(mid, de, texto, **atras):
    autor = {"id": de} | ({"username": "rosa_ig"} if de == PERSONA else {"username": "renaser"})
    return {"id": mid, "message": texto, "from": autor, "created_time": iso(**atras)}


def conversacion(cid="t_1", atras=None, mensajes=None, participantes=None):
    return {
        "id": cid,
        "updated_time": iso(**(atras or {"hours": 1})),
        "participants": {"data": participantes or [{"id": PERSONA, "username": "rosa_ig"}, {"id": IG}]},
        "messages": {
            "data": mensajes
            or [mensaje("m2", IG, "Hola Rosa", hours=2), mensaje("m1", PERSONA, "Hola", hours=3)]
        },
    }


class Meta:
    def __init__(self, *respuestas):
        self.respuestas = list(respuestas)
        self.peticiones: list[httpx.Request] = []

    def __call__(self, req):
        self.peticiones.append(req)
        r = self.respuestas.pop(0) if self.respuestas else httpx.Response(200, json={"data": []})
        if isinstance(r, Exception):
            raise r
        return r


def ig(*respuestas):
    s = Meta(*respuestas)
    return MetaInstagram(cliente=httpx.Client(transport=httpx.MockTransport(s)), reloj=lambda: AHORA), s


def fb(*respuestas):
    s = Meta(*respuestas)
    return MetaMessenger(cliente=httpx.Client(transport=httpx.MockTransport(s)), reloj=lambda: AHORA), s


def pagina_json(*conversaciones, siguiente=None):
    cuerpo = {"data": list(conversaciones)}
    if siguiente:
        cuerpo["paging"] = {
            "cursors": {"after": siguiente},
            "next": "https://graph.facebook.com/x?access_token=NO",
        }
    return httpx.Response(200, json=cuerpo)


def test_instagram_pide_las_conversaciones_de_la_pagina_con_el_token_en_la_cabecera():
    canal, s = ig(pagina_json(conversacion()))
    [conv] = canal.conversaciones_recientes(CUENTA_IG)
    [req] = s.peticiones
    assert req.method == "GET" and req.url.path.endswith(f"/{PAGINA}/conversations")
    assert req.url.host == "graph.facebook.com"
    q = dict(req.url.params)
    assert q["platform"] == "instagram" and q["limit"] == "20"
    assert f"messages.limit({MAX_MENSAJES})" in q["fields"] and "participants" in q["fields"]
    assert "updated_time" in q["fields"] and "created_time" in q["fields"]
    assert req.headers["authorization"] == f"Bearer {TOKEN}"
    assert TOKEN not in str(req.url)  # nunca en la URL
    assert conv.persona_id == PERSONA and conv.usuario == "rosa_ig"


def test_distingue_quien_escribio_y_ordena_por_fecha():
    canal, _ = ig(pagina_json(conversacion()))
    [conv] = canal.conversaciones_recientes(CUENTA_IG)
    assert [(m.id, m.de, m.texto) for m in conv.mensajes] == [
        ("m1", "PERSONA", "Hola"),
        ("m2", "CUENTA", "Hola Rosa"),
    ]
    assert conv.mensajes[0].ocurrio_en < conv.mensajes[1].ocurrio_en
    assert conv.mensajes[0].ocurrio_en.tzinfo is not None


def test_la_cuenta_se_reconoce_por_el_id_de_instagram_o_por_el_de_la_pagina():
    msgs = [mensaje("a", PAGINA, "desde la página", hours=2), mensaje("b", PERSONA, "hola", hours=3)]
    canal, _ = ig(pagina_json(conversacion(mensajes=msgs, participantes=[{"id": PERSONA}, {"id": PAGINA}])))
    [conv] = canal.conversaciones_recientes(CUENTA_IG)
    assert {m.id: m.de for m in conv.mensajes} == {"a": "CUENTA", "b": "PERSONA"}


def test_solo_conversaciones_de_los_ultimos_30_dias_y_no_los_mensajes_de_los_ultimos_minutos():
    vieja = conversacion("t_vieja", atras={"days": 31})
    reciente_msgs = [
        mensaje("ahora", PERSONA, "recién", seconds=30),
        mensaje("antes", PERSONA, "hola", hours=1),
    ]
    canal, _ = ig(pagina_json(conversacion("t_nueva", mensajes=reciente_msgs), vieja))
    convs = canal.conversaciones_recientes(CUENTA_IG)
    assert len(convs) == 1
    # lo de hace 30 s todavía puede llegar por el webhook: no se importa
    assert [m.id for m in convs[0].mensajes] == ["antes"]


def test_tope_de_20_conversaciones_y_20_mensajes():
    muchas = [conversacion(f"t_{i}", mensajes=[mensaje(f"m{i}", PERSONA, "x", hours=2)]) for i in range(25)]
    canal, _ = ig(pagina_json(*muchas))
    assert len(canal.conversaciones_recientes(CUENTA_IG)) == 20
    largos = [mensaje(f"m{i}", PERSONA, f"t{i}", minutes=10 + i) for i in range(30)]
    canal, _ = ig(pagina_json(conversacion(mensajes=largos)))
    [conv] = canal.conversaciones_recientes(CUENTA_IG)
    assert len(conv.mensajes) == 20 and conv.mensajes[-1].id == "m0"  # se quedan los 20 más recientes


def test_pagina_con_el_cursor_y_nunca_sigue_la_url_next_ni_pasa_de_tres_paginas():
    paginas = [
        pagina_json(
            conversacion(f"t{i}", mensajes=[mensaje(f"m{i}", PERSONA, "x", hours=2)]), siguiente=f"c{i}"
        )
        for i in range(6)
    ]
    canal, s = ig(*paginas)
    convs = canal.conversaciones_recientes(CUENTA_IG)
    assert len(s.peticiones) == MAX_PAGINAS == 3 and len(convs) == 3
    assert [p.url.params.get("after") for p in s.peticiones] == [None, "c0", "c1"]
    assert all(p.url.host == "graph.facebook.com" and "access_token" not in str(p.url) for p in s.peticiones)


def test_deja_de_paginar_al_llegar_a_conversaciones_viejas():
    canal, s = ig(pagina_json(conversacion("t1"), conversacion("t2", atras={"days": 40}), siguiente="c1"))
    assert len(canal.conversaciones_recientes(CUENTA_IG)) == 1
    assert len(s.peticiones) == 1


def test_messenger_usa_la_pagina_guarda_el_nombre_y_descarta_el_correo():
    cruda = conversacion(
        participantes=[
            {"id": PERSONA, "name": "Rosa Pérez", "email": "rosa@x.pe"},
            {"id": PAGINA, "name": "RENASER"},
        ],
        mensajes=[
            {
                "id": "m1",
                "message": "Hola",
                "from": {"id": PERSONA, "name": "Rosa Pérez", "email": "rosa@x.pe"},
                "created_time": iso(hours=2),
            }
        ],
    )
    canal, s = fb(pagina_json(cruda))
    [conv] = canal.conversaciones_recientes(CUENTA_FB)
    assert s.peticiones[0].url.path.endswith(f"/{PAGINA}/conversations")
    assert s.peticiones[0].url.params["platform"] == "messenger"
    assert conv.persona_id == PERSONA and conv.usuario is None
    # Se guarda el nombre público (`name`); el correo, nunca.
    assert conv.nombre == "Rosa Pérez" and "rosa@x.pe" not in repr(conv)


def test_conversacion_sin_persona_o_sin_mensajes_se_ignora():
    sin_mensajes = conversacion(
        "t_a", mensajes=[mensaje("m", IG, "solo yo", hours=2)], participantes=[{"id": IG}]
    )
    vacia = conversacion("t_b")
    vacia["messages"] = {"data": []}
    canal, _ = ig(pagina_json(sin_mensajes, vacia))
    assert canal.conversaciones_recientes(CUENTA_IG) == []


def test_el_adaptador_de_historia_solo_lee():
    canal, s = ig(pagina_json(conversacion()))
    canal.conversaciones_recientes(CUENTA_IG)
    assert {p.method for p in s.peticiones} == {"GET"}


@pytest.mark.parametrize(
    ("codigo", "contiene", "transitorio"),
    [
        (190, "Reconecta la cuenta", False),
        (200, "instagram_manage_messages", False),
        (10, "permiso", False),
        (100, "Permitir acceso a los mensajes", False),
        (613, "esperar", True),
        (80006, "esperar", True),
        (368, "frenó", True),
        (2, "Meta tuvo un problema", True),
    ],
)
def test_errores_de_meta_en_lenguaje_simple_sin_filtrar_nada(codigo, contiene, transitorio):
    cuerpo = {"error": {"code": codigo, "message": f"detalle interno con {TOKEN}", "fbtrace_id": "XYZ"}}
    canal, _ = ig(httpx.Response(400, json=cuerpo))
    with pytest.raises(ErrorHistoria) as e:
        canal.conversaciones_recientes(CUENTA_IG)
    assert contiene in e.value.aviso and e.value.transitorio is transitorio
    assert (
        TOKEN not in e.value.aviso and "XYZ" not in e.value.aviso and "detalle interno" not in e.value.aviso
    )


def test_codigo_desconocido_y_red_caida():
    e = traducir_error("instagram", 400, {"error": {"code": 77777, "message": "secreto"}})
    assert "77777" in e.aviso and "secreto" not in e.aviso and not e.transitorio
    canal, _ = ig(httpx.ConnectError(f"no hay red {TOKEN}"))
    with pytest.raises(ErrorHistoria) as caida:
        canal.conversaciones_recientes(CUENTA_IG)
    assert caida.value.transitorio and TOKEN not in caida.value.aviso


def test_el_aviso_de_permitir_acceso_a_mensajes_es_solo_de_instagram():
    assert "Permitir acceso" not in traducir_error("messenger", 400, {"error": {"code": 100}}).aviso
