"""Un aviso de Meta con un estado o una forma que el bot no usa se ignora, no se rechaza con 422.

Un 422 hace que Meta reintente el aviso y, si se repite, puede desactivar el webhook de todos los números.
"""

from renaser_conversacion.api.webhook import _campos, interpretar, interpretar_avisos

META = {"display_phone_number": "51928439930", "phone_number_id": "111"}


def aviso(field, value, entry_id="99999"):
    return {
        "object": "whatsapp_business_account",
        "entry": [{"id": entry_id, "changes": [{"field": field, "value": value}]}],
    }


def acuse(estado):
    return {"id": "wamid.9", "status": estado, "timestamp": "1790000000", "recipient_id": "51987654321"}


def test_estado_desconocido_se_ignora_y_los_conocidos_siguen():
    data = aviso(
        "messages", {"metadata": META, "statuses": [acuse("played"), acuse("delivered"), acuse("deleted")]}
    )
    _, acuses, cuentas = interpretar(data)
    assert [a["estado"] for a in acuses] == ["delivered"]
    assert cuentas == ["111"]


def test_entry_sin_changes_no_falla():
    data = {"object": "whatsapp_business_account", "entry": [{"id": "99999", "time": 1}]}
    assert interpretar(data) == ([], [], [])
    assert interpretar_avisos(data) == ([], [])


def test_partner_removed_sin_waba_info_usa_la_cuenta_del_entry():
    _, ciclos = interpretar_avisos(aviso("account_update", {"event": "PARTNER_REMOVED"}, entry_id="77777"))
    assert [(c.evento, c.waba_id) for c in ciclos] == [("PARTNER_REMOVED", "77777")]


def test_partner_removed_con_waba_info_la_respeta():
    value = {"event": "PARTNER_REMOVED", "waba_info": {"waba_id": "55555"}}
    _, ciclos = interpretar_avisos(aviso("account_update", value, entry_id="77777"))
    assert ciclos[0].waba_id == "55555"


def test_objeto_ajeno_sigue_siendo_invalido():
    import pytest

    with pytest.raises(ValueError):
        interpretar({"object": "page", "entry": []})


def test_el_registro_solo_lleva_campos_y_estados_sin_datos_personales():
    data = aviso(
        "messages",
        {
            "metadata": META,
            "statuses": [acuse("played")],
            "messages": [{"from": "51987654321", "text": {"body": "hola Rosa"}}],
        },
    )
    import json

    campos = _campos(json.dumps(data).encode())
    assert campos == ["messages['played']"]
    assert "51987654321" not in str(campos) and "Rosa" not in str(campos)
    assert _campos(b"{no es json") == ["ilegible"]
