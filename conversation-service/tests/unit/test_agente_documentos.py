"""Spec 041 (FR-10): documentos del segundo cerebro (publicaciones DOCUMENTO), aislados por marca."""

from datetime import UTC, datetime

from renaser_conversacion.dominio.contratos import Publicacion
from renaser_conversacion.dominio.numero_catalogo import documentos_de, recortar_a_numero

CUENTA = {"id": "cuenta-1", "principal": True, "cuentas_whatsapp": 1}


def marca(marca_id, cuentas):
    return {
        "contenido": {"type": "MARCA", "respuesta": "m", "facts": {"marca_id": marca_id, "cuentas": cuentas}}
    }


def doc(marca_id, doc_id, texto="Texto del documento", **facts):
    return {
        "contenido": {
            "type": "DOCUMENTO",
            "respuesta": texto,
            "palabras": ["hora"],
            "facts": {"doc_id": doc_id, "marca_id": marca_id, "tipo": "CEREBRO", "titulo": "Reglas", **facts},
        }
    }


def test_el_lector_acepta_el_tipo_documento_sin_caducidad():
    p = Publicacion.model_validate(
        {
            "source": "crm",
            "external_entity": "doc:1",
            "revision": 1,
            "published_at": datetime(2026, 11, 25, tzinfo=UTC).isoformat(),
            "retired": False,
            "approved_by": "crm",
            "content": {"type": "DOCUMENTO", "palabras": ["hora"], "respuesta": "El taller es a las 6 p. m."},
        }
    )
    assert p.content.type == "DOCUMENTO" and p.valid_until is None


def test_solo_llegan_los_documentos_de_la_marca_del_numero():
    pubs = [marca("m1", ["cuenta-1"]), doc("m1", "d1", siempre=True), doc("m2", "d2"), marca("m2", ["otra"])]
    quedan = recortar_a_numero(pubs, CUENTA)
    sin_docs, documentos = documentos_de(quedan)
    assert [d["id"] for d in documentos] == ["doc-d1"]
    assert documentos[0] | {"texto": ""} == {
        "id": "doc-d1",
        "tipo": "CEREBRO",
        "titulo": "Reglas",
        "texto": "",
        "palabras": ["hora"],
        "siempre": True,
    }
    assert all(p["contenido"]["type"] != "DOCUMENTO" for p in sin_docs)


def test_un_documento_sin_marca_de_este_numero_no_pasa_ni_con_marcas_ajenas_solas():
    pubs = [marca("m2", ["otra"]), doc("m2", "d2")]
    assert documentos_de(recortar_a_numero(pubs, CUENTA))[1] == []


def test_un_documento_sin_texto_o_sin_id_se_ignora():
    pubs = [doc("m1", "d1", texto="  "), {"contenido": {"type": "DOCUMENTO", "respuesta": "x", "facts": {}}}]
    assert documentos_de(pubs)[1] == []
