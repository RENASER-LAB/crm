"""`interpretar` toma el nombre de perfil de WhatsApp (`contacts`) sin romper nunca el ingreso (spec 024)."""

from renaser_conversacion.api.webhook import interpretar


def payload(contacts=None, de="51987654321", incluir=True):
    value = {
        "metadata": {"phone_number_id": "111"},
        "messages": [
            {"id": "wamid.1", "from": de, "type": "text", "timestamp": "1790000000", "text": {"body": "hola"}}
        ],
    }
    if incluir:
        value["contacts"] = contacts
    return {
        "object": "whatsapp_business_account",
        "entry": [{"changes": [{"field": "messages", "value": value}]}],
    }


def perfil(data):
    entradas, _, _ = interpretar(data)
    assert len(entradas) == 1
    return entradas[0].nombre_perfil


def test_toma_el_nombre_del_contacto_que_coincide():
    contactos = [
        {"wa_id": "51900000000", "profile": {"name": "Otra Persona"}},
        {"wa_id": "51987654321", "profile": {"name": "  Rosa   Quispe "}},
    ]
    assert perfil(payload(contactos)) == "Rosa Quispe"


def test_un_correo_se_descarta():
    assert perfil(payload([{"wa_id": "51987654321", "profile": {"name": "rosa@correo.pe"}}])) is None


def test_contacts_mal_formado_deja_none_y_no_falla():
    for malo in ("texto", 5, [None], [{"wa_id": "51987654321"}], [{"profile": {"name": "Rosa"}}], {"a": 1}):
        assert perfil(payload(malo)) is None
    assert perfil(payload([{"wa_id": "51987654321", "profile": {"name": 7}}])) is None


def test_sin_contacts_o_de_otro_numero_es_none():
    assert perfil(payload(incluir=False)) is None
    assert perfil(payload([{"wa_id": "51900000000", "profile": {"name": "Otra"}}])) is None
