"""Proveedor con la suscripción de ChatGPT: ejecuta el CLI de Codex (`codex exec`), como el generador de
landings (landing-service/agente/src/autenticacion.ts y disenar.ts). Lo que se copió de él, con su porqué:

- La sesión vive en `CODEX_HOME/auth.json`, en un volumen persistente y con escritura: Codex renueva los
  tokens y reescribe ese archivo.
- En este modo NUNCA va una clave en el entorno de Codex. Si llegara `CODEX_API_KEY`, Codex la usaría en
  vez de la suscripción. Por eso el entorno se filtra: nada que parezca un secreto.
- `cli_auth_credentials_store='file'` (en el contenedor no hay llavero) y funciones apagadas (subagentes,
  imágenes, navegador, plugins): cuestan y no hacen falta.
- NO se usa `forced_login_method`: si llegara una clave, Codex «cerraría la sesión» y BORRARÍA auth.json.

Una sola ejecución a la vez (candado del proceso): dos Codex a la vez pisarían la renovación de tokens.
Las banderas son las de `codex exec --help` de @openai/codex@0.167.0.
"""
from __future__ import annotations

import asyncio
import json
import logging
import os
import re
import shutil
import tempfile
from collections.abc import Sequence
from pathlib import Path

from event_agent.proveedores.base import ErrorIA, Motivo, Proveedor, RespuestaIA
from event_agent.proveedores.imagenes import EXTENSIONES, MAX_IMAGENES, ImagenIA, tipo_por_bytes

log = logging.getLogger(__name__)

ESFUERZOS = ("minimal", "low", "medium", "high", "xhigh", "max")

# Variables que no pasan a Codex: claves, contraseñas, cadenas de conexión (como `entornoCodex` del generador).
_SECRETO = re.compile(r"KEY|SECRET|TOKEN|PASSWORD|PASS\b|CLAVE|CREDENCIAL|DATABASE|JDBC|DSN|_URL$", re.IGNORECASE)

# Funciones de Codex que se apagan (las mismas que `configBaseCodex` del generador).
_FUNCIONES_APAGADAS = ("multi_agent", "image_generation", "browser_use", "computer_use", "in_app_browser",
                       "apps", "plugins", "hooks", "memories")


def archivo_sesion(home: Path) -> Path:
    return home / "auth.json"


def hay_sesion_chatgpt(home: Path) -> bool:
    """¿Hay una sesión de ChatGPT guardada (no una clave de API guardada con `codex login --with-api-key`)?
    Mismo criterio que `haySesionChatGPT` del generador."""
    try:
        a = json.loads(archivo_sesion(home).read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return False
    if not isinstance(a, dict):
        return False
    modo = a.get("auth_mode")
    if modo and "chatgpt" not in str(modo).lower():
        return False
    tokens = a.get("tokens") or {}
    return bool(isinstance(tokens, dict) and (tokens.get("refresh_token") or tokens.get("access_token")))


def entorno_codex(home: Path, base: dict[str, str] | None = None) -> dict[str, str]:
    """El entorno de `codex exec`: el del proceso sin claves ni contraseñas, más CODEX_HOME."""
    origen = os.environ if base is None else base
    env = {k: v for k, v in origen.items() if not _SECRETO.search(k)}
    env["CODEX_HOME"] = str(home)
    return env


def clasificar_error(texto: str) -> Motivo:
    """Un error de Codex (por su texto: no trae un tipo) en un motivo cerrado. Como `errorDeTexto` del generador."""
    if re.search(r"usage limit|usage_limit_reached|hit your usage|rate.?limit|\b429\b|too many requests", texto, re.I):
        return Motivo.LIMITE_PLAN
    if re.search(r"model.{0,60}(does not exist|not found|not supported|do not have access|not available)"
                 r"|model_not_found|unsupported model", texto, re.I):
        return Motivo.MODELO_NO_DISPONIBLE
    if re.search(r"could not be refreshed|refresh token|sign in again|log ?out and sign in|token_expired"
                 r"|token.{0,20}(expired|revoked|invalid)|\b401\b|unauthori[sz]ed", texto, re.I):
        return Motivo.SESION_VENCIDA
    if re.search(r"not logged in|please log ?in|no auth|missing.{0,20}(auth|credentials)|login required", texto, re.I):
        return Motivo.SIN_SESION
    # La saturación de OpenAI y demás caen en `error`, con el detalle en el log.
    return Motivo.ERROR


def _lineas_json(salida: str):
    for linea in salida.splitlines():
        linea = linea.strip()
        if linea.startswith("{"):
            try:
                yield json.loads(linea)
            except ValueError:
                continue


class ProveedorSuscripcionChatGPT:
    def __init__(self, home: Path, modelo: str, esfuerzo: str, *, codex_bin: str = "codex") -> None:
        if esfuerzo not in ESFUERZOS:
            raise ValueError(f"AGENTES_ESFUERZO inválido: {esfuerzo!r} (valores: {', '.join(ESFUERZOS)})")
        self.home, self.modelo, self.esfuerzo, self._bin = Path(home), modelo, esfuerzo, codex_bin
        self._candado = asyncio.Lock()

    @property
    def hay_sesion(self) -> bool:
        return hay_sesion_chatgpt(self.home)

    def argumentos(self, directorio: Path, imagenes: Sequence[Path] = ()) -> list[str]:
        """`codex exec` no interactivo: salida JSONL, solo lectura, sin red, sin aprobaciones, sin guardar la
        sesión. El prompt va por la entrada estándar (`-`): no queda en la lista de procesos.

        Imágenes (spec 050): una `--image=RUTA` por cada una. NUNCA `-i RUTA` ni `--image RUTA`: esa opción acepta
        varios valores y se tragaría el `-` final, y Codex se quedaría sin prompt (comprobado con codex-cli 0.164.0)."""
        c: list[str] = []
        for clave, valor in (
            ("cli_auth_credentials_store", '"file"'),
            ("model_reasoning_effort", f'"{self.esfuerzo}"'),
            ("approval_policy", '"never"'),
            ("web_search", '"disabled"'),
            ("project_doc_max_bytes", "0"),
            *((f"features.{f}", "false") for f in _FUNCIONES_APAGADAS),
        ):
            c += ["-c", f"{clave}={valor}"]
        return ["exec", "--json", "--skip-git-repo-check", "--ephemeral", "--ignore-user-config", "--ignore-rules",
                *(f"--image={ruta}" for ruta in imagenes), "-s", "read-only", "-C", str(directorio), "-m", self.modelo, *c, "-"]

    async def generar(self, sistema: str, usuario: str, *, timeout_s: float,
                      imagenes: Sequence[ImagenIA] | None = None) -> RespuestaIA:
        if not self.hay_sesion:
            raise ErrorIA(Motivo.SIN_SESION, f"no hay sesión de ChatGPT en {archivo_sesion(self.home)}")
        prompt = f"{sistema}\n\n---\n\n{usuario}"
        # Una sola ejecución a la vez. La espera del candado cuenta dentro del tope total de la ruta.
        async with self._candado:
            return await self._ejecutar(prompt, timeout_s, imagenes or ())

    async def _ejecutar(self, prompt: str, timeout_s: float, imagenes: Sequence[ImagenIA] = ()) -> RespuestaIA:
        self.home.mkdir(parents=True, exist_ok=True)  # Codex no arranca si CODEX_HOME no existe
        trabajo = Path(tempfile.mkdtemp(prefix="agente-"))  # directorio vacío y desechable
        proceso = None
        try:
            rutas = self._escribir_imagenes(trabajo, imagenes)
            try:
                proceso = await asyncio.create_subprocess_exec(
                    self._bin, *self.argumentos(trabajo, rutas), cwd=trabajo, env=entorno_codex(self.home),
                    stdin=asyncio.subprocess.PIPE, stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.PIPE)
            except OSError as exc:
                raise ErrorIA(Motivo.ERROR, f"no se pudo ejecutar {self._bin}: {exc}") from exc
            try:
                salida, errores = await asyncio.wait_for(proceso.communicate(prompt.encode()), timeout=timeout_s)
            except TimeoutError as exc:
                raise ErrorIA(Motivo.TIMEOUT, f"Codex no terminó en {timeout_s:.0f} s") from exc
            return self._leer(proceso.returncode or 0, salida.decode("utf-8", "replace"),
                              errores.decode("utf-8", "replace"))
        finally:
            if proceso is not None and proceso.returncode is None:  # timeout o cancelación: no dejar Codex vivo
                proceso.kill()
                await proceso.wait()
            shutil.rmtree(trabajo, ignore_errors=True)

    @staticmethod
    def _escribir_imagenes(trabajo: Path, imagenes: Sequence[ImagenIA]) -> list[Path]:
        """Las imágenes válidas, a la carpeta desechable y con nombres generados aquí (`imagen-1.png`...): nada de lo que
        venga de afuera decide una ruta. Las que no valen se saltan y nunca pasan de MAX_IMAGENES."""
        rutas: list[Path] = []
        for imagen in imagenes:
            if len(rutas) >= MAX_IMAGENES:
                break
            if tipo_por_bytes(imagen.datos) != imagen.tipo or imagen.tipo not in EXTENSIONES:
                continue
            ruta = trabajo / f"imagen-{len(rutas) + 1}.{EXTENSIONES[imagen.tipo]}"
            ruta.write_bytes(imagen.datos)
            rutas.append(ruta)
        return rutas

    def _leer(self, codigo: int, salida: str, errores: str) -> RespuestaIA:
        texto: str | None = None
        uso: dict = {}
        fallos: list[str] = []
        fallo_del_turno = False
        for ev in _lineas_json(salida):
            tipo = ev.get("type")
            if tipo == "item.completed" and (ev.get("item") or {}).get("type") == "agent_message":
                texto = (ev["item"].get("text") or "").strip()
            elif tipo == "turn.completed":
                uso = ev.get("usage") or {}
            elif tipo == "turn.failed":
                fallo_del_turno = True
                fallos.append(str((ev.get("error") or {}).get("message", "")))
            elif tipo == "error":  # también son los avisos «Reconnecting… 2/5»: solo cuentan si el turno no acaba bien
                fallos.append(str(ev.get("message", "")))
        if fallo_del_turno or codigo != 0 or not texto:
            detalle = " | ".join(f for f in fallos if f) or errores.strip()[-400:] or f"código {codigo} sin texto final"
            raise ErrorIA(clasificar_error(detalle), detalle[:400])
        # Los tokens de razonamiento se cobran como salida: se suman si Codex los informa aparte.
        t_out = (uso.get("output_tokens") or 0) + (uso.get("reasoning_output_tokens") or 0) if uso else None
        return RespuestaIA(
            texto=texto, proveedor=Proveedor.SUSCRIPCION, modelo=self.modelo, esfuerzo=self.esfuerzo,
            tokens_entrada=uso.get("input_tokens"), tokens_salida=t_out, costo_usd=0.0)
