"""Con el agente en `real`, el bot de producción tiene que arrancar con los valores de deploy/compose.yaml.

El 2 dic se encendió CONVERSATION_AGENTE_MODO=real y el bot no arrancó: con el lease por defecto (30 s) no se
cumple `lease > agente_timeout + 3 × crm_timeout + 5` (20 + 6 + 5 = 31), y el compose no pasaba el lease.
Las pruebas del agente siempre fijaban lease_seconds=60: nadie probó la combinación de producción."""

from __future__ import annotations

import re
from pathlib import Path

from renaser_conversacion.settings import Settings

COMPOSE = Path(__file__).resolve().parents[3] / "deploy" / "compose.yaml"


def _valor_por_defecto(nombre: str) -> str | None:
    texto = COMPOSE.read_text(encoding="utf-8")
    m = re.search(rf"^\s*{nombre}:\s*\$\{{{nombre}:-([^}}]*)\}}\s*$", texto, re.MULTILINE)
    return m.group(1) if m else None


def test_el_compose_pasa_el_lease_al_bot():
    assert _valor_por_defecto("CONVERSATION_LEASE_SECONDS") is not None


def test_con_los_valores_del_compose_el_agente_real_arranca():
    valores = {
        "agente_modo": "real",
        "agente_url": "http://agent:8000",
        "agente_token": "x" * 64,
        "coach_modo": "real",
    }
    for campo, variable in (
        ("lease_seconds", "CONVERSATION_LEASE_SECONDS"),
        ("agente_timeout_s", "CONVERSATION_AGENTE_TIMEOUT_S"),
        ("crm_timeout_s", "CONVERSATION_CRM_TIMEOUT_S"),
    ):
        por_defecto = _valor_por_defecto(variable)
        if por_defecto is not None:
            valores[campo] = por_defecto
    ajustes = Settings(_env_file=None, **valores)
    assert ajustes.lease_seconds > ajustes.agente_timeout_s + ajustes.crm_timeout_s * 3 + 5
