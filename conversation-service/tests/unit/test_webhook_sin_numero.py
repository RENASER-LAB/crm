"""Un mensaje de Meta sin número (solo BSUID, nombres de usuario 2026) se salta sin tumbar el aviso.

Antes `message["from"]` daba KeyError y el webhook respondía 422 al lote entero (23 nov 2026, 928).
"""

import logging

from renaser_conversacion.api.webhook import interpretar, interpretar_avisos

META = {"display_phone_number": "51928439930", "phone_number_id": "111"}


def aviso(field, value):
    return {
        "object": "whatsapp_business_account",
        "entry": [{"id": "99999", "changes": [{"field": field, "value": value}]}],
    }


def texto(mid, **remitente):
    return {"id": mid, "timestamp": "1790000000", "type": "text", "text": {"body": "Hola"}, **remitente}


def test_mensaje_solo_con_bsuid_se_salta_y_el_resto_del_lote_entra(caplog):
    value = {
        "metadata": META,
        "contacts": [{"profile": {"name": "Ana"}, "user_id": "PE.123"}],
        "messages": [texto("wamid.1", from_user_id="PE.123"), texto("wamid.2", **{"from": "51987654321"})],
    }
    with caplog.at_level(logging.WARNING):
        entradas, acuses, cuentas = interpretar(aviso("messages", value))
    assert [e.provider_message_id for e in entradas] == ["wamid.2"]
    assert cuentas == ["111"]
    assert "from ausente" in caplog.text
    assert "PE.123" not in caplog.text and "Hola" not in caplog.text


def test_mensaje_con_numero_y_bsuid_sigue_igual():
    value = {
        "metadata": META,
        "messages": [texto("wamid.3", **{"from": "51987654321", "from_user_id": "PE.9"})],
    }
    entradas, _, _ = interpretar(aviso("messages", value))
    assert entradas[0].remitente == "51987654321"


def test_eco_sin_numero_se_salta():
    eco = {
        "id": "wamid.4",
        "timestamp": "1790000000",
        "type": "text",
        "text": {"body": "x"},
        "to_user_id": "PE.1",
    }
    ecos, _ = interpretar_avisos(aviso("smb_message_echoes", {"metadata": META, "message_echoes": [eco]}))
    assert ecos == []
