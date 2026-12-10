"""La imagen del agente corre como `agente` (no root). Cada carpeta de sesión de ChatGPT que el compose monta como volumen
debe existir en la imagen a nombre de `agente`: Docker copia ese dueño al volumen nuevo. Sin eso el volumen queda de root
y Codex no puede guardar `auth.json` (pasó con /app/codex-chat el 2 dic)."""
from __future__ import annotations

import re
from pathlib import Path

RAIZ = Path(__file__).resolve().parents[2]


def _carpetas_de_sesion_montadas() -> set[str]:
    compose = (RAIZ / "deploy" / "compose.yaml").read_text(encoding="utf-8")
    return set(re.findall(r"-\s*agentes-codex[\w-]*:(/app/[\w-]+)", compose))


def test_el_compose_monta_las_dos_sesiones():
    assert _carpetas_de_sesion_montadas() >= {"/app/codex", "/app/codex-chat"}


def test_la_imagen_crea_cada_carpeta_de_sesion_a_nombre_de_agente():
    dockerfile = (RAIZ / "agent-service" / "Dockerfile").read_text(encoding="utf-8")
    for carpeta in _carpetas_de_sesion_montadas():
        mkdir = re.search(rf"mkdir -p [^&\n]*{re.escape(carpeta)}(\s|$)", dockerfile)
        chown = re.search(rf"chown agente:agente [^&\n]*{re.escape(carpeta)}(\s|$)", dockerfile)
        assert mkdir and chown, f"{carpeta} no se crea a nombre de agente en el Dockerfile"
