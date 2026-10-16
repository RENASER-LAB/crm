"""Entrega al CRM de contactos y agregados (portero -> CRM), en orden y con `Idempotency-Key` (T027).

Los sobres esperan en `portero_sobre` (patrón de `recorrido_evento`). Si el CRM no responde se detiene la
pasada
en el primero que falla: el orden se conserva. Un 4xx definitivo (400/404/409/422) marca ese sobre `FALLIDO` y
sigue con el siguiente; 401/403/429/5xx y la red se reintentan.
"""

from __future__ import annotations

import logging
from typing import Protocol

import httpx
from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.modelos import nuevo_id
from renaser_conversacion.infraestructura.postgres import Almacen
from renaser_conversacion.portero.workers.latido import Latidos

log = logging.getLogger(__name__)
RUTAS = {
    "interacciones": "/api/integraciones/redes/v1/interacciones",
    "vinculos": "/api/integraciones/redes/v1/vinculos",
}
ALIAS = {"vinculo": "vinculos"}  # el bot encola el vínculo con el tipo en singular
DEFINITIVOS = {400, 404, 409, 422}


def encolar(conn, tipo: str, cuerpo: dict) -> str:
    if ALIAS.get(tipo, tipo) not in RUTAS:
        raise ValueError(f"Tipo de sobre desconocido: {tipo}")
    sobre_id = nuevo_id()
    conn.execute(
        "INSERT INTO portero_sobre(id, tipo, cuerpo) VALUES (%s, %s, %s)", (sobre_id, tipo, Jsonb(cuerpo))
    )
    return str(sobre_id)


def resumenes(conn, ids) -> None:
    """Encola para el CRM el resumen de estas interacciones (el «Registro» de la consola).

    El id de la interacción viaja con él: reenviarlo cuando una pierna cambia (el DM salió, quedó incierto)
    actualiza el mismo registro en el CRM en lugar de duplicarlo."""
    ids = list(ids)
    if not ids:
        return
    filas = conn.execute(
        """SELECT i.*, c.red, c.id_externo AS cuenta_externa FROM portero_interaccion i
        JOIN portero_cuenta c ON c.id = i.cuenta_id WHERE i.id = ANY(%s) ORDER BY i.creado_en, i.id""",
        (ids,),
    ).fetchall()
    cuerpo = {
        "resumenes": [
            {
                "id": str(f["id"]),
                "cuenta": f"cuenta:{f['red']}:{f['cuenta_externa']}",
                **({"regla": str(f["regla_id"])} if f["regla_id"] else {}),
                **({"publicacion": f["publicacion_externa"]} if f["publicacion_externa"] else {}),
                "tipo": f["tipo"],
                "resultado": f["resultado"],
                **({"motivo": f["motivo"]} if f["motivo"] else {}),
                **({"texto": f["texto"]} if f["texto"] else {}),
                **({"usuario": f["usuario"]} if f["usuario"] else {}),
                "pierna_publica": f["pierna_publica"],
                "pierna_privada": f["pierna_privada"],
                "ocurrio_en": f["creado_en"].isoformat(),
            }
            for f in filas
        ]
    }
    encolar(conn, "interacciones", cuerpo)


class ClienteSobre(Protocol):
    def enviar(self, tipo: str, clave: str, cuerpo: dict) -> int | None:
        """Código HTTP, o None si no hubo respuesta."""


class ClienteSobreHttp:
    def __init__(
        self, base_url: str, token: str, cliente: httpx.Client | None = None, timeout_s: float = 5.0
    ):
        self.base, self.token = base_url.rstrip("/"), token
        self._cliente = cliente or httpx.Client(timeout=timeout_s)

    def enviar(self, tipo: str, clave: str, cuerpo: dict) -> int | None:
        if not self.base or not self.token:
            return None
        try:
            r = self._cliente.post(
                self.base + RUTAS[tipo],
                json=cuerpo,
                headers={"Authorization": f"Bearer {self.token}", "Idempotency-Key": clave},
            )
        except httpx.HTTPError as exc:
            log.warning("sobre sin respuesta: %s", type(exc).__name__)
            return None
        return r.status_code


class CrmFalso:
    """Guarda lo recibido; `respuestas` programa códigos (por defecto 200). None = CRM caído."""

    def __init__(self) -> None:
        self.recibidos: list[tuple[str, str, dict]] = []
        self.respuestas: list[int | None] = []
        self.caido = False

    def enviar(self, tipo: str, clave: str, cuerpo: dict) -> int | None:
        if self.caido:
            return None
        codigo = self.respuestas.pop(0) if self.respuestas else 200
        if codigo is None:
            return None
        if 200 <= codigo < 300:
            self.recibidos.append((tipo, clave, cuerpo))
        return codigo


def para_el_crm(cuerpo: dict) -> dict:
    """El CRM identifica la cuenta por su `source_id` (`cuenta:<red>:<id_externo>`)."""
    if (
        "red" in cuerpo
        and isinstance(cuerpo.get("cuenta"), str)
        and not cuerpo["cuenta"].startswith("cuenta:")
    ):
        resto = {k: v for k, v in cuerpo.items() if k != "red"}
        return resto | {"cuenta": f"cuenta:{cuerpo['red']}:{cuerpo['cuenta']}"}
    return cuerpo


class EntregaSobre:
    def __init__(self, almacen: Almacen, crm: ClienteSobre, latidos: Latidos | None = None) -> None:
        self.almacen, self.crm, self.latidos = almacen, crm, latidos or Latidos()

    def pasar(self, limite: int = 100) -> int:
        entregados = 0
        with self.almacen.conexion() as conn:
            sobres = conn.execute(
                "SELECT * FROM portero_sobre WHERE estado='PENDIENTE' ORDER BY created_at, id LIMIT %s",
                (limite,),
            ).fetchall()
        for s in sobres:
            codigo = self.crm.enviar(ALIAS.get(s["tipo"], s["tipo"]), str(s["id"]), para_el_crm(s["cuerpo"]))
            with self.almacen.conexion() as conn:
                if codigo is not None and 200 <= codigo < 300:
                    conn.execute("UPDATE portero_sobre SET estado='ENVIADO' WHERE id=%s", (s["id"],))
                    entregados += 1
                elif codigo in DEFINITIVOS:
                    conn.execute(
                        "UPDATE portero_sobre SET estado='FALLIDO', reintentos=reintentos+1 WHERE id=%s",
                        (s["id"],),
                    )
                    log.error("el CRM rechazó el sobre %s con %s", s["id"], codigo)
                else:
                    conn.execute("UPDATE portero_sobre SET reintentos=reintentos+1 WHERE id=%s", (s["id"],))
                    break  # conserva el orden: no se adelanta ninguno
        self.latidos.late("sobre")
        return entregados
