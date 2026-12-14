"""Imágenes para el proveedor de la suscripción (spec 050): validación por bytes y cómo viajan a `codex exec`.
Sin red y sin Codex real: el CLI es un script que vuelca lo que recibe."""
from __future__ import annotations

import base64
import json
import os
import stat
import sys
import textwrap
from pathlib import Path

import pytest

from event_agent.proveedores import ErrorIA, Motivo
from event_agent.proveedores.imagenes import MAX_BYTES, MAX_IMAGENES, ImagenIA, leer_imagen, tipo_por_bytes
from event_agent.proveedores.suscripcion_chatgpt import ProveedorSuscripcionChatGPT

pytestmark = pytest.mark.anyio

PNG = b"\x89PNG\r\n\x1a\n" + b"\0" * 20
JPG = b"\xff\xd8\xff\xe0" + b"\0" * 20
WEBP = b"RIFF\x10\0\0\0WEBPVP8 " + b"\0" * 8


@pytest.fixture
def anyio_backend():
    return "asyncio"


def b64(b: bytes) -> str:
    return base64.b64encode(b).decode()


# ---- Validación ----------------------------------------------------------------------------------
@pytest.mark.parametrize("datos,tipo", [(PNG, "image/png"), (JPG, "image/jpeg"), (WEBP, "image/webp")])
def test_se_reconoce_el_tipo_por_los_bytes(datos, tipo):
    assert tipo_por_bytes(datos) == tipo
    assert leer_imagen(tipo, b64(datos)) == ImagenIA(tipo, datos)


@pytest.mark.parametrize("tipo,datos", [
    ("image/png", JPG),                   # el tipo declarado miente
    ("image/gif", b"GIF89a" + b"\0" * 20),  # tipo no permitido
    ("image/png", b"no soy una imagen"),
    ("image/svg+xml", b"<svg/>"),
    ("image/png", b""),
])
def test_una_imagen_que_no_vale_se_descarta(tipo, datos):
    assert leer_imagen(tipo, b64(datos)) is None


def test_base64_roto_o_ausente_se_descarta():
    assert leer_imagen("image/png", "esto no es base64 ***") is None
    assert leer_imagen("image/png", None) is None
    assert leer_imagen(None, b64(PNG)) is None


def test_el_tamano_maximo_es_5_mb_exactos():
    assert MAX_BYTES == 5 * 1024 * 1024 and MAX_IMAGENES == 6
    justo = PNG + b"\0" * (MAX_BYTES - len(PNG))
    assert leer_imagen("image/png", b64(justo)) is not None
    assert leer_imagen("image/png", b64(justo + b"\0")) is None


# ---- Cómo viajan a Codex --------------------------------------------------------------------------
def codex_que_vuelca(carpeta: Path, volcado: Path) -> str:
    ruta = carpeta / "codex"
    ruta.write_text(f"#!{sys.executable}\n" + textwrap.dedent(f"""
        import sys, os, json
        entrada = sys.stdin.read()
        archivos = {{}}
        for a in sys.argv:
            if a.startswith("--image="):
                p = a.split("=", 1)[1]
                archivos[p] = open(p, "rb").read().hex()
        open({str(volcado)!r}, "w").write(json.dumps({{"args": sys.argv[1:], "entrada": entrada, "archivos": archivos}}))
        print(json.dumps({{"type": "item.completed", "item": {{"type": "agent_message", "text": "listo"}}}}))
        print(json.dumps({{"type": "turn.completed", "usage": {{}}}}))
    """))
    ruta.chmod(ruta.stat().st_mode | stat.S_IXUSR)
    return str(ruta)


def proveedor(tmp_path: Path) -> tuple[ProveedorSuscripcionChatGPT, Path]:
    home = tmp_path / "home"
    home.mkdir()
    (home / "auth.json").write_text(json.dumps({"auth_mode": "chatgpt", "tokens": {"refresh_token": "r"}}))
    volcado = tmp_path / "v.json"
    return ProveedorSuscripcionChatGPT(home, "m", "low", codex_bin=codex_que_vuelca(tmp_path, volcado)), volcado


async def test_las_imagenes_van_con_image_igual_y_el_menos_final_sigue_siendo_el_prompt(tmp_path):
    p, volcado = proveedor(tmp_path)
    await p.generar("SIS", "USU", timeout_s=20, imagenes=[ImagenIA("image/png", PNG), ImagenIA("image/jpeg", JPG)])
    v = json.loads(volcado.read_text())
    a = v["args"]
    imgs = [x for x in a if x.startswith("--image=")]
    assert len(imgs) == 2
    assert a[-1] == "-"                       # nada se tragó el prompt
    assert "-i" not in a and "--image" not in a  # la forma con espacio es variádica y se tragaría el «-»
    assert "SIS" in v["entrada"] and "USU" in v["entrada"]
    rutas = [x.split("=", 1)[1] for x in imgs]
    assert [Path(r).name for r in rutas] == ["imagen-1.png", "imagen-2.jpg"]  # nombres generados, no del llamador
    assert all(Path(r).parent == Path(a[a.index("-C") + 1]) for r in rutas)   # en la carpeta desechable
    assert v["archivos"][rutas[0]] == PNG.hex() and v["archivos"][rutas[1]] == JPG.hex()
    assert not Path(rutas[0]).exists()        # y se borran con ella


async def test_sin_imagenes_el_comando_es_el_de_siempre(tmp_path):
    p, volcado = proveedor(tmp_path)
    await p.generar("s", "u", timeout_s=20)
    a = json.loads(volcado.read_text())["args"]
    assert not any("image" in x for x in a if x.startswith("-")) and a[-1] == "-"


async def test_nunca_pasa_de_6_imagenes_ni_acepta_bytes_de_otro_tipo(tmp_path):
    p, volcado = proveedor(tmp_path)
    muchas = [ImagenIA("image/png", PNG)] * 9 + [ImagenIA("image/png", b"basura")]
    await p.generar("s", "u", timeout_s=20, imagenes=muchas)
    a = json.loads(volcado.read_text())["args"]
    assert len([x for x in a if x.startswith("--image=")]) == MAX_IMAGENES


async def test_el_nombre_no_depende_de_nada_que_venga_de_afuera(tmp_path):
    p, volcado = proveedor(tmp_path)
    await p.generar("s", "u", timeout_s=20, imagenes=[ImagenIA("image/png", PNG)])
    ruta = [x for x in json.loads(volcado.read_text())["args"] if x.startswith("--image=")][0]
    assert os.path.basename(ruta) == "imagen-1.png"


async def test_sin_sesion_sigue_sin_ejecutar_codex_con_imagenes(tmp_path):
    p = ProveedorSuscripcionChatGPT(tmp_path / "vacio", "m", "low", codex_bin="no-existe")
    with pytest.raises(ErrorIA) as e:
        await p.generar("s", "u", timeout_s=5, imagenes=[ImagenIA("image/png", PNG)])
    assert e.value.motivo is Motivo.SIN_SESION
