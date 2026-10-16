import json
from datetime import UTC, datetime
from pathlib import Path

import pytest

from renaser_conversacion.portero.canales.firma import firma_esperada, firma_valida
from renaser_conversacion.portero.canales.parser_instagram import normalizar_instagram
from renaser_conversacion.portero.canales.puerto import TipoEvento

FIXTURES = Path(__file__).parent.parent / "fixtures" / "redes"
CUENTA = "17841400000000001"
AHORA = datetime(2026, 10, 15, tzinfo=UTC)


def cargar(nombre):
    return json.loads((FIXTURES / f"instagram_{nombre}.json").read_text())


def una(nombre):
    p = normalizar_instagram(cargar(nombre), AHORA)
    assert len(p.eventos) == 1, p
    return p.eventos[0]


def test_comentario():
    e = una("comentario")
    assert e.tipo == TipoEvento.COMENTARIO
    assert e.evento_id == f"instagram:{CUENTA}:18000000000000002"
    assert e.comentario_id == "18000000000000002" and e.publicacion == "18000000000000001"
    assert e.texto == "CATÁLOGO 🙏"
    assert e.persona.id_externo == "17841400000000099" and e.persona.usuario == "persona_ejemplo"
    assert e.ocurrio_en == datetime.fromtimestamp(1760000000, UTC)


def test_comentario_en_anuncio_trae_publicacion_de_origen_y_padre():
    e = una("comentario_anuncio")
    assert e.publicacion == "18000000000000010"
    assert e.publicacion_origen == "18000000000000001"
    assert e.comentario_padre_id == "18000000000000002"


def test_comentario_de_la_propia_cuenta_se_descarta():
    p = normalizar_instagram(cargar("comentario_propio"), AHORA)
    assert p.eventos == [] and p.descartados["propio"] == 1


def test_mensaje():
    e = una("mensaje")
    assert e.tipo == TipoEvento.MENSAJE and e.mensaje_id == "mid.ejemplo.1"
    assert e.texto == "hola, quiero el catálogo"
    assert e.ocurrio_en == datetime.fromtimestamp(1760000001, UTC)


@pytest.mark.parametrize(
    ("nombre", "motivo"),
    [
        ("mensaje_eco", "propio"),  # el eco trae como remitente a la propia cuenta
        ("mensaje_eco_con_remitente_ajeno", "eco"),
        ("mensaje_eliminado", "eliminado"),
        ("mensaje_no_soportado", "no_soportado"),
        ("campo_desconocido", "campo_ignorado"),
    ],
)
def test_se_descarta_con_motivo(nombre, motivo):
    p = normalizar_instagram(cargar(nombre), AHORA)
    assert p.eventos == []
    assert p.descartados[motivo] == 1


def test_postback_y_boton_rapido_son_boton():
    e = una("postback")
    assert (e.tipo, e.payload, e.texto) == (TipoEvento.BOTON, "cat:ver", "Ver catálogo")
    r = una("boton_rapido")
    assert (r.tipo, r.payload) == (TipoEvento.BOTON, "seguir:si")


def test_lectura():
    e = una("lectura")
    assert e.tipo == TipoEvento.LEIDO and e.marca == "mid.ejemplo.1"


def test_historias():
    assert una("respuesta_historia").respuesta_a_historia == "18000000000000777"
    m = una("mencion_historia")
    assert m.tipo == TipoEvento.MENSAJE and m.mencion_historia and m.texto is None


def test_mencion_en_comentario_no_tiene_persona():
    e = una("mencion_comentario")
    assert e.tipo == TipoEvento.MENCION and e.persona is None
    assert (e.comentario_id, e.publicacion) == ("18000000000000020", "18000000000000021")


def test_referido():
    e = una("referido")
    assert e.ref == "catalogo-reel-1" and e.tipo == TipoEvento.MENSAJE


@pytest.mark.parametrize(
    "carga",
    [
        None,
        [],
        {},
        {"object": "page", "entry": []},
        {"object": "instagram"},
        {"object": "instagram", "entry": ["x", 3]},
    ],
)
def test_formas_raras_no_revientan(carga):
    p = normalizar_instagram(carga, AHORA)
    assert (
        p.eventos == [] and sum(p.descartados.values()) >= 1 or carga == {"object": "instagram", "entry": []}
    )


def test_basura_dentro_de_entry_se_cuenta_y_lo_bueno_pasa():
    carga = cargar("comentario")
    carga["entry"][0]["changes"].append("basura")
    carga["entry"][0]["messaging"] = [{"sender": {}}, 5]
    p = normalizar_instagram(carga, AHORA)
    assert len(p.eventos) == 1 and p.descartados["forma_desconocida"] == 3


def test_ids_estables_para_deduplicar():
    a = normalizar_instagram(cargar("comentario"), AHORA).eventos[0]
    b = normalizar_instagram(cargar("comentario"), datetime(2030, 1, 1, tzinfo=UTC)).eventos[0]
    assert a.evento_id == b.evento_id


# --- firma ---
CUERPO = b'{"object":"instagram"}'


def test_firma_con_cualquiera_de_los_dos_secretos():
    for secreto in ("secreto-instagram", "secreto-facebook"):
        cab = {"X-Hub-Signature-256": firma_esperada(secreto, CUERPO)}
        assert firma_valida(cab, CUERPO, ["secreto-instagram", "secreto-facebook"])


def test_firma_falla_cerrado():
    bueno = {"x-hub-signature-256": firma_esperada("s", CUERPO)}
    assert firma_valida(bueno, CUERPO, ["s"])
    assert not firma_valida(bueno, CUERPO + b"x", ["s"])  # cuerpo alterado
    assert not firma_valida(bueno, CUERPO, ["otro"])
    assert not firma_valida(bueno, CUERPO, [])  # sin secretos configurados
    assert not firma_valida(bueno, CUERPO, [""])  # secreto vacío no vale
    assert not firma_valida({}, CUERPO, ["s"])
    assert not firma_valida({"x-hub-signature-256": "sha256="}, CUERPO, ["s"])
    assert not firma_valida(
        {"x-hub-signature-256": firma_esperada("s", CUERPO)[7:]}, CUERPO, ["s"]
    )  # sin prefijo


def _carga_facebook_login(*, cambios=(), mensajes=()):
    """Forma de «Instagram API with Facebook Login»: `entry.id` es el id del usuario de Instagram."""
    return {
        "object": "instagram",
        "entry": [{"id": CUENTA, "time": 1760000000, "changes": list(cambios), "messaging": list(mensajes)}],
    }


def test_facebook_login_el_comentario_puede_traer_comment_id_en_vez_de_id():
    valor = {
        "from": {"id": "17841400000000099", "username": "ana"},
        "media": {"id": "18000000000000001", "media_product_type": "FEED"},
        "comment_id": "18000000000000077",
        "text": "info",
    }
    p = normalizar_instagram(_carga_facebook_login(cambios=[{"field": "comments", "value": valor}]), AHORA)
    assert len(p.eventos) == 1
    e = p.eventos[0]
    assert e.comentario_id == "18000000000000077" and e.publicacion == "18000000000000001"
    assert e.cuenta_externa == CUENTA and e.persona.usuario == "ana"


def test_facebook_login_comentario_mencion_y_mensajes_en_una_misma_entrada():
    cambios = [
        {
            "field": "comments",
            "value": {"id": "c1", "from": {"id": "u1", "username": "a"}, "media": {"id": "m1"}, "text": "x"},
        },
        {"field": "mentions", "value": {"comment_id": "c2", "media_id": "m2"}},
    ]
    mensajes = [
        {
            "sender": {"id": "u1"},
            "recipient": {"id": CUENTA},
            "timestamp": 1760000001000,
            "message": {"mid": "mid.1", "text": "hola"},
        },
        {
            "sender": {"id": "u1"},
            "recipient": {"id": CUENTA},
            "timestamp": 1760000002000,
            "postback": {"mid": "mid.2", "title": "Catálogo", "payload": "CAT"},
        },
    ]
    p = normalizar_instagram(_carga_facebook_login(cambios=cambios, mensajes=mensajes), AHORA)
    assert [e.tipo for e in p.eventos] == [
        TipoEvento.COMENTARIO,
        TipoEvento.MENCION,
        TipoEvento.MENSAJE,
        TipoEvento.BOTON,
    ]
    assert {e.cuenta_externa for e in p.eventos} == {CUENTA}
    assert p.eventos[3].payload == "CAT"
