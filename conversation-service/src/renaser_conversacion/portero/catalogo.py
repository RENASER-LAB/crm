"""Lector del catálogo del CRM (T025): cuentas y reglas, copia local en `portero_cuenta` y `portero_regla`.

`GET {CRM}/api/integraciones/redes/v1/catalogo?desde=<revisión>` cada 60 s con credencial de servicio y
`ETag`.
Con el CRM caído (o sin responder) el portero sigue con su copia local (principio VIII). Las credenciales
llegan
cifradas con la clave de tránsito y se guardan así; se descifran en memoria al usarlas, nunca se registran.

Cuenta con estado local `LIMITADA` o `REQUIERE_RECONEXION` no la reabre un catálogo que dice `ACTIVA`: solo
una
credencial nueva (reconexión) o el vencimiento del freno la reactivan.
"""

from __future__ import annotations

import hashlib
import logging
from collections.abc import Mapping
from datetime import UTC, datetime, timedelta
from typing import Any
from uuid import UUID

import httpx
from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.modelos import nuevo_id
from renaser_conversacion.infraestructura.postgres import Almacen
from renaser_conversacion.portero import cifrado
from renaser_conversacion.portero.workers.latido import Latidos

log = logging.getLogger(__name__)
RUTA = "/api/integraciones/redes/v1/catalogo"
ESTADOS = {"ACTIVA", "PAUSADA", "LIMITADA", "REQUIERE_RECONEXION"}
BLOQUEOS_LOCALES = {"LIMITADA", "REQUIERE_RECONEXION"}
VIGENCIA_CREDENCIAL = timedelta(days=365)
RENOVAR_ANTES = timedelta(days=300)


def id_regla(source_id: str) -> UUID:
    """UUID v7 determinista a partir del `source_id` del CRM (la columna exige versión 7)."""
    b = bytearray(hashlib.sha256(source_id.encode()).digest()[:16])
    b[6] = 0x70 | (b[6] & 0x0F)
    b[8] = 0x80 | (b[8] & 0x3F)
    return UUID(bytes=bytes(b))


def separar_cuenta(source_id: str) -> tuple[str, str] | None:
    partes = source_id.split(":", 2)
    if len(partes) != 3 or partes[0] != "cuenta" or not partes[1] or not partes[2]:
        return None
    # El CRM llama «facebook» a la red de la Página en el source_id; el portero la llama «messenger».
    return ("messenger" if partes[1] == "facebook" else partes[1]), partes[2]


def _fecha(valor: Any) -> datetime | None:
    if not isinstance(valor, str):
        return None
    try:
        return datetime.fromisoformat(valor.replace("Z", "+00:00"))
    except ValueError:
        return None


class Catalogo:
    def __init__(
        self,
        almacen: Almacen,
        url: str,
        token: str,
        clave_transito: str = "",
        cliente: httpx.Client | None = None,
        latidos: Latidos | None = None,
        timeout_s: float = 5.0,
        ambito: str = "",
        bot_token: str = "",
    ) -> None:
        self.almacen, self.url, self.token = almacen, url.rstrip("/"), token
        self.clave = clave_transito
        self.ambito = ambito
        self.bot_token = bot_token
        self._cliente = cliente or httpx.Client(timeout=timeout_s)
        self.latidos = latidos or Latidos()
        self.etag: str | None = None
        self.revision = 0
        self.ultimo_ok: datetime | None = None
        self.ultimo_error: str | None = None

    def sincronizar(self) -> dict[str, int | str]:
        """Una pasada. Devuelve un resumen; nunca lanza por el CRM: sigue con la copia local."""
        if not self.url or not self.token:
            self.ultimo_error = "CRM sin configurar: se usa la copia local"
            return {"estado": "sin_configurar"}
        cabeceras = {"Authorization": f"Bearer {self.token}"}
        if self.etag:
            cabeceras["If-None-Match"] = self.etag
        try:
            r = self._cliente.get(
                self.url if self.url.endswith(RUTA) else self.url + RUTA,
                params={"desde": str(self.revision)},
                headers=cabeceras,
            )
        except httpx.HTTPError as exc:
            self.ultimo_error = f"CRM sin respuesta ({type(exc).__name__}): se usa la copia local"
            self.latidos.fallo("catalogo", self.ultimo_error)
            return {"estado": "crm_caido"}
        if r.status_code == 304:
            self._ok()
            return {"estado": "sin_cambios"}
        if r.status_code != 200:
            self.ultimo_error = f"CRM respondió {r.status_code}: se usa la copia local"
            self.latidos.fallo("catalogo", self.ultimo_error)
            return {"estado": "error", "http": r.status_code}
        try:
            cuerpo = r.json()
            resumen = self.aplicar(cuerpo)
        except (ValueError, KeyError, TypeError) as exc:
            self.ultimo_error = f"Catálogo ilegible ({type(exc).__name__}): se usa la copia local"
            self.latidos.fallo("catalogo", self.ultimo_error)
            return {"estado": "ilegible"}
        self.etag = r.headers.get("etag") or self.etag
        self.revision = max(self.revision, int(cuerpo.get("revision", 0)))
        self._ok()
        return {"estado": "aplicado", **resumen}

    def _ok(self) -> None:
        self.ultimo_ok, self.ultimo_error = datetime.now().astimezone(), None
        self.latidos.late("catalogo")

    # --- aplicar ---
    def aplicar(self, catalogo: Mapping[str, Any]) -> dict[str, int]:
        r = {"cuentas": 0, "reglas": 0, "reglas_sin_cuenta": 0}
        with self.almacen.conexion() as conn:
            for c in catalogo.get("cuentas") or ():
                r["cuentas"] += self._cuenta(conn, c)
            for g in catalogo.get("reglas") or ():
                aplicada = self._regla(conn, g)
                r["reglas"] += aplicada == 1
                r["reglas_sin_cuenta"] += aplicada == -1
        return r

    def _cuenta(self, conn, c: Mapping[str, Any]) -> int:
        clave = separar_cuenta(str(c["source_id"]))
        if clave is None:
            raise ValueError("source_id de cuenta inválido")
        red, id_externo = clave
        revision = int(c["revision"])
        actual = conn.execute(
            "SELECT * FROM portero_cuenta WHERE red=%s AND id_externo=%s", (red, id_externo)
        ).fetchone()
        proposito = self._valores_proposito(c)
        if actual and actual["revision"] >= revision:
            # El propósito puede cambiar sin que suba la revisión (p. ej. se archivó su campaña): se aplica
            # igual.
            self._aplicar_proposito(conn, actual, proposito)
            return 0
        tomb = bool(c.get("tombstone"))
        estado = "PAUSADA" if tomb else c.get("estado", "PAUSADA")
        if estado not in ESTADOS:
            raise ValueError("estado de cuenta inválido")
        # Interruptor por cuenta: sin `activa` el portero no contesta (una cuenta nueva nace apagada).
        if not c.get("activa", False) and estado == "ACTIVA":
            estado = "PAUSADA"
        cred = (
            None if tomb or not c.get("credencial_cifrada") else cifrado.desde_base64(c["credencial_cifrada"])
        )
        if actual and not tomb and estado == "ACTIVA" and actual["estado"] in BLOQUEOS_LOCALES:
            # Solo una credencial nueva (reconexión) reabre una cuenta bloqueada en el portero.
            if self._misma_credencial(actual["credencial_cifrada"], cred):
                estado = actual["estado"]
        valores = {
            "usuario": c.get("usuario"),
            "id_pagina": c.get("id_pagina"),
            "estado": estado,
            "credencial_cifrada": cred,
            "kid": None if tomb else c.get("kid"),
            "vence_en": _fecha(c.get("vence_en")),
            "capacidades": Jsonb(c.get("capacidades") or {}),
            "limites": Jsonb(c.get("limites") or {}),
            "sondeo": bool(c.get("sondeo", False)),
            "revision": revision,
            **proposito,
        }
        if actual and cred and self.clave and not self._misma_credencial(actual["credencial_cifrada"], cred):
            # Reconectada con otra credencial: se vuelve a traer la historia una vez.
            valores |= {
                "historial_estado": None,
                "historial_en": None,
                "historial_intentos": 0,
                "historial_resumen": None,
            }
        if not tomb:
            valores["cuenta_canal_id"] = self._cuenta_canal(conn, red, id_externo)
        if actual:
            sets = ", ".join(f"{k}=%s" for k in valores)
            conn.execute(f"UPDATE portero_cuenta SET {sets} WHERE id=%s", (*valores.values(), actual["id"]))
        else:
            cols = ", ".join(["id", "red", "id_externo", *valores])
            marcas = ", ".join(["%s"] * (3 + len(valores)))
            conn.execute(
                f"INSERT INTO portero_cuenta({cols}) VALUES ({marcas})",
                (nuevo_id(), red, id_externo, *valores.values()),
            )
        return 1

    @staticmethod
    def _valores_proposito(c: Mapping[str, Any]) -> dict[str, Any]:
        """El propósito de la cuenta que publica el CRM (spec 016). Sin él (un CRM anterior) la cuenta es
        NINGUNO: falla seguro, el bot no se llama."""
        p = c.get("proposito") or {}
        campana = p.get("campana") or {}
        preguntas = [
            {"pregunta": str(q["pregunta"]), "respuesta": str(q["respuesta"])}
            for q in p.get("preguntas") or ()
            if isinstance(q, Mapping) and q.get("pregunta") and q.get("respuesta")
        ]
        return {
            "proposito": str(p.get("tipo") or "NINGUNO")[:32],
            "proposito_valido": bool(p.get("valido", True)),
            "proposito_motivo": p.get("motivo"),
            "proposito_campana_codigo": campana.get("codigo") or None,
            "proposito_texto": p.get("texto"),
            "proposito_boton": p.get("boton"),
            "proposito_guia": p.get("guia"),
            "proposito_preguntas": Jsonb(preguntas),
        }

    @staticmethod
    def _aplicar_proposito(conn, actual: Mapping[str, Any], valores: dict[str, Any]) -> None:
        """Solo el propósito, con la misma revisión: se escribe únicamente si algo cambió."""
        cambio = any((v.obj if isinstance(v, Jsonb) else v) != actual.get(k) for k, v in valores.items())
        if not cambio:
            return
        sets = ", ".join(f"{k}=%s" for k in valores)
        conn.execute(f"UPDATE portero_cuenta SET {sets} WHERE id=%s", (*valores.values(), actual["id"]))

    def _misma_credencial(self, actual, nueva: bytes | None) -> bool:
        """El CRM vuelve a cifrar con un nonce nuevo cada vez: se compara el contenido, no los bytes."""
        a, n = bytes(actual or b""), nueva or b""
        if a == n:
            return True
        if not (a and n and self.clave):
            return False
        try:
            return cifrado.descifrar(self.clave, a) == cifrado.descifrar(self.clave, n)
        except cifrado.ErrorCifrado:
            return False

    def _cuenta_canal(self, conn, red: str, id_externo: str):
        """La fila `cuenta_canal` (fase NUEVO) sin la cual el bot rechaza el ingreso con 403."""
        fila = conn.execute(
            "SELECT id FROM cuenta_canal WHERE proveedor=%s AND cuenta_externa=%s", (red, id_externo)
        ).fetchone()
        if fila:
            self._credencial_bot(conn, fila["id"])
            return fila["id"]
        ambito = self.ambito or self._ambito_existente(conn)
        if not ambito:
            log.error("No hay ámbito para crear la cuenta_canal de %s:%s (PORTERO_AMBITO)", red, id_externo)
            return None
        nueva = conn.execute(
            """INSERT INTO cuenta_canal(id, ambito, proveedor, cuenta_externa, fase)
            VALUES (%s, %s, %s, %s, 'NUEVO') RETURNING id""",
            (nuevo_id(), ambito, red, id_externo),
        ).fetchone()["id"]
        self._credencial_bot(conn, nueva)
        return nueva

    def _credencial_bot(self, conn, cuenta_canal_id) -> None:
        """La credencial con la que el portero habla con el bot (`channel:send`) cubre cada cuenta de red.

        Mismo patrón que la consola (`infraestructura/consola.py`): el token vive solo en el entorno;
        en la base
        va su sha256, y se agrega la cuenta nueva a la lista sin quitar nada.
        """
        if not self.bot_token:
            return
        cuenta = conn.execute("SELECT ambito FROM cuenta_canal WHERE id=%s", (cuenta_canal_id,)).fetchone()
        huella = hashlib.sha256(self.bot_token.encode()).hexdigest()
        cred = conn.execute(
            "SELECT * FROM credencial_servicio WHERE token_hash=%s FOR UPDATE", (huella,)
        ).fetchone()
        vence = datetime.now(UTC) + VIGENCIA_CREDENCIAL
        if cred is None:
            conn.execute(
                """INSERT INTO credencial_servicio(id, ambito, token_hash, scopes, cuentas, expires_at)
                VALUES (%s, %s, %s, %s, %s, %s)""",
                (nuevo_id(), cuenta["ambito"], huella, ["channel:send"], [cuenta_canal_id], vence),
            )
            return
        if cred["revocada"] or cred["ambito"] != cuenta["ambito"]:
            log.warning("La credencial del portero para el bot está revocada o es de otro ámbito")
            return
        cuentas = list(cred["cuentas"])
        if cuenta_canal_id not in cuentas or "channel:send" not in cred["scopes"]:
            if cuenta_canal_id not in cuentas:
                cuentas.append(cuenta_canal_id)
            scopes = list(cred["scopes"]) + ([] if "channel:send" in cred["scopes"] else ["channel:send"])
            conn.execute(
                "UPDATE credencial_servicio SET cuentas=%s, scopes=%s, revision=revision+1 WHERE id=%s",
                (cuentas, scopes, cred["id"]),
            )
        if cred["expires_at"] < datetime.now(UTC) + RENOVAR_ANTES:
            conn.execute("UPDATE credencial_servicio SET expires_at=%s WHERE id=%s", (vence, cred["id"]))

    @staticmethod
    def _ambito_existente(conn) -> str | None:
        """Sin ajuste explícito, el ámbito del bot si es uno solo (el de su cuenta de WhatsApp)."""
        filas = conn.execute("SELECT DISTINCT ambito FROM cuenta_canal").fetchall()
        return filas[0]["ambito"] if len(filas) == 1 else None

    def _regla(self, conn, g: Mapping[str, Any]) -> int:
        """1 = aplicada, 0 = sin cambios, -1 = su cuenta aún no existe en la copia."""
        rid, revision = id_regla(str(g["source_id"])), int(g["revision"])
        cuenta_id = None
        if g.get("cuenta"):
            clave = separar_cuenta(str(g["cuenta"]))
            fila = conn.execute(
                "SELECT id FROM portero_cuenta WHERE red=%s AND id_externo=%s", clave or ("", "")
            ).fetchone()
            if not fila:
                return -1
            cuenta_id = fila["id"]
        actual = conn.execute(
            "SELECT version, campana_codigo, campana_modo FROM portero_regla WHERE id=%s", (rid,)
        ).fetchone()
        campana = g.get("campana") or {}
        modo = g.get("campana_modo") or ("EXPLICITA" if campana.get("codigo") else "NINGUNA")
        if actual and actual["version"] >= revision:
            # Archivar la campaña de una regla no sube su versión: el código y el modo se ajustan igual.
            if (actual["campana_codigo"], actual["campana_modo"]) != (campana.get("codigo"), modo):
                conn.execute(
                    "UPDATE portero_regla SET campana_codigo=%s, campana_modo=%s WHERE id=%s",
                    (campana.get("codigo"), modo, rid),
                )
            return 0
        vig = g.get("vigencia") or {}
        valores = {
            "cuenta_id": cuenta_id,
            "alcance": g["alcance"],
            "publicacion_externa": g.get("publicacion"),
            "disparador": g["disparador"],
            "parametros": Jsonb(g.get("parametros") or {}),
            "acciones": Jsonb(g.get("acciones") or []),
            "prioridad": int(g.get("prioridad", 100)),
            "campana_codigo": campana.get("codigo"),
            "campana_modo": modo,
            "etiqueta": g.get("etiqueta"),
            "variaciones": list(g.get("variaciones") or []),
            "activa": not g.get("tombstone", False),
            "vigente_desde": _fecha(vig.get("desde")),
            "vigente_hasta": _fecha(vig.get("hasta")),
            "version": revision,
        }
        if actual:
            sets = ", ".join(f"{k}=%s" for k in valores)
            conn.execute(f"UPDATE portero_regla SET {sets} WHERE id=%s", (*valores.values(), rid))
        else:
            cols = ", ".join(["id", *valores])
            marcas = ", ".join(["%s"] * (1 + len(valores)))
            conn.execute(f"INSERT INTO portero_regla({cols}) VALUES ({marcas})", (rid, *valores.values()))
        return 1
