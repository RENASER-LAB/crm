"""G9 (spec 044, FR-36): el inventario de mensajes automáticos (`contracts/mensajes-automaticos.json`) está al día, del lado del bot.

El CRM lo verifica con `MensajesAutomaticosTest` (agenda y plantillas de Meta). Aquí: todo módulo del bot que redacta con variantes
(`dominio/variantes.redactar`) figura como origen de un mensaje, y cada mensaje del bot apunta a un archivo que existe y declara de 1 a 3 variantes.
"""

import json
from pathlib import Path

RAIZ = Path(__file__).resolve().parents[3]
SRC = RAIZ / "conversation-service" / "src" / "renaser_conversacion"
INVENTARIO = json.loads((RAIZ / "contracts" / "mensajes-automaticos.json").read_text(encoding="utf-8"))
PREFIJO = "conversation-service:"


def _del_bot() -> list[dict]:
    return [m for m in INVENTARIO["mensajes"] if m.get("origen", "").startswith(PREFIJO)]


def test_cada_mensaje_del_bot_apunta_a_un_archivo_y_declara_de_1_a_3_variantes():
    for m in _del_bot():
        assert (SRC / m["origen"].removeprefix(PREFIJO)).is_file(), m["id"]
        assert 1 <= m["variantes"] <= 3, m["id"]


def test_todo_modulo_que_redacta_con_variantes_figura_en_el_inventario():
    origenes = {m["origen"].removeprefix(PREFIJO) for m in _del_bot()}
    redactan = {
        str(p.relative_to(SRC))
        for p in SRC.rglob("*.py")
        if p.name != "variantes.py" and "dominio.variantes import redactar" in p.read_text(encoding="utf-8")
    }
    assert redactan - origenes == set(), "mensajes del bot con variantes que el inventario no declara"


def test_los_ids_no_se_repiten():
    ids = [m["id"] for m in INVENTARIO["mensajes"]]
    assert len(ids) == len(set(ids))
