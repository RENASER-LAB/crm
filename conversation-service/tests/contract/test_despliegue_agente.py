"""El despliegue real en un directorio temporal. Sin AWS, Docker, secretos ni esperas reales."""

import base64
import gzip
import shutil
import subprocess
from pathlib import Path

import pytest

DEPLOY = Path(__file__).resolve().parents[3] / "deploy"
SERVICIOS = {"conversation-api", "conversation-worker", "conversation-agente"}

DOCKER = """#!/bin/bash
echo "$*" >> ordenes
case "$*" in
  "image inspect "*) echo anterior ;;
  "login "*) cat >/dev/null ;;
  "tag "*) echo "$2" > imagen ;;
  "compose up "*)
    if [[ $FALLO == up && $(cat imagen) != anterior ]]; then exit 1; fi ;;
  "compose ps "*conversation-api)
    if [[ $FALLO == api && $(cat imagen) != anterior ]]; then echo unhealthy; else echo healthy; fi ;;
  "compose ps "*conversation-worker)
    if [[ $FALLO == worker && $(cat imagen) != anterior ]]; then exit 0; fi
    echo general ;;
  "compose ps "*conversation-agente)
    if [[ $FALLO == caido && $(cat imagen) != anterior ]]; then exit 0; fi
    echo agente ;;
  "inspect "*)
    if [[ $FALLO == "reinicio-${!#}" && $(cat imagen) != anterior ]]; then echo "$$"; else echo inicio; fi ;;
esac
"""


def ejecutar(tmp_path, accion="bot", *, modo="real", fallo="", perfil="chatbot"):
    for nombre, contenido in {"docker": DOCKER, "aws": "#!/bin/bash\necho prueba"}.items():
        programa = tmp_path / nombre
        programa.write_text(contenido)
        programa.chmod(0o755)
    for nombre in ("sleep", "curl"):
        (tmp_path / nombre).symlink_to("/bin/true")
    (tmp_path / ".env").write_text(
        f"DOMINIO=prueba.invalid\nCOMPOSE_PROFILES={perfil}\nCONVERSATION_AGENTE_MODO='{modo}'\n"
    )
    (tmp_path / "ordenes").touch()
    archivo = {"bot": "desplegar.remoto.sh", "alertas": "alertas.sh"}.get(accion, "chatbot.remoto.sh")
    script = DEPLOY / archivo
    if accion == "alertas":
        shutil.copy(script, tmp_path)
        script = tmp_path / archivo
    if accion == "bot":
        # El comando de SSM debe funcionar por sí solo, sin acceso a los archivos del repositorio.
        paquete = subprocess.check_output(
            ["bash", "-c", """trap 'echo "$REMOTO"' EXIT; source "$0" bot""", DEPLOY / "ssm-ejecutar.sh"],
            env={"PATH": f"{tmp_path}:/usr/bin:/bin", "SOLO_ARMAR": "1", "IMAGEN_REMOTA": "prueba/bot"},
            cwd=tmp_path,
            timeout=5,
        )
        script = tmp_path / archivo
        script.write_bytes(gzip.decompress(base64.b64decode(paquete.splitlines()[-1])))
    resultado = subprocess.run(
        ["bash", script],
        cwd=tmp_path,
        env={
            "PATH": f"{tmp_path}:/usr/bin:/bin",
            "ACCION": accion,
            "IMAGEN_REMOTA": "prueba.invalid/bot:nuevo",
            "DIR": str(tmp_path),
            "FALLO": fallo,
            "GRUPO": "https://chat.whatsapp.com/GrupoFicticio",
        },
        capture_output=True,
        text=True,
        timeout=30,
    )
    return resultado, (tmp_path / "ordenes").read_text().splitlines()


@pytest.mark.parametrize("accion", ["bot", "actualizar", "grupo"])
def test_arranca_y_verifica_el_agente_en_cada_actualizacion(tmp_path, accion):
    resultado, ordenes = ejecutar(tmp_path, accion)
    assert resultado.returncode == 0, resultado.stderr
    assert any(o.startswith("compose up ") and SERVICIOS <= set(o.split()) for o in ordenes)
    assert any(o.startswith("compose ps ") and "conversation-agente" in o for o in ordenes)


@pytest.mark.parametrize("accion", ["bot", "actualizar"])
@pytest.mark.parametrize("fallo", ["caido", "reinicio-agente", "reinicio-general", "up", "api", "worker"])
def test_un_fallo_restaura_y_comprueba_el_bot_completo(tmp_path, accion, fallo):
    resultado, ordenes = ejecutar(tmp_path, accion, fallo=fallo)
    assert resultado.returncode != 0 and "BOT OK" not in resultado.stdout
    vuelta = ordenes[ordenes.index("tag anterior renaser-conversation:local") + 1 :]
    assert any(o.startswith("compose up ") and SERVICIOS <= set(o.split()) for o in vuelta)
    assert any(o.startswith("compose ps ") and "conversation-agente" in o for o in vuelta)


@pytest.mark.parametrize("modo", ["apagado", ""])
def test_apagado_no_exige_un_proceso_activo(tmp_path, modo):
    resultado, ordenes = ejecutar(tmp_path, modo=modo, fallo="caido")
    assert resultado.returncode == 0
    assert not any(o.startswith("compose ps ") and "conversation-agente" in o for o in ordenes)


def test_sin_perfil_chatbot_no_toca_docker(tmp_path):
    resultado, ordenes = ejecutar(tmp_path, perfil="landings")
    assert resultado.returncode == 0 and not ordenes


@pytest.mark.parametrize("modo", ["real", "apagado"])
def test_alerta_solo_si_se_esperaba_al_agente(tmp_path, modo):
    resultado, _ = ejecutar(tmp_path, "alertas", modo=modo)
    assert ("conversation-agente" in resultado.stdout) == (modo == "real")
