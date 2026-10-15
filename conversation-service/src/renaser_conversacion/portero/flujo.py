"""Del comentario a las órdenes: lo que el portero hace con un comentario, en funciones PURAS.

Lo usan igual el procesador real (con base) y el simulador (en memoria, canal falso): una sola decisión.
El motor de reglas (`dominio/reglas.py`) solo describe efectos; aquí se convierten en órdenes concretas
(respuesta pública, mensaje privado, etiqueta) y se aplican las ventanas de Meta.
"""

from __future__ import annotations

from collections.abc import Callable, Mapping
from dataclasses import dataclass
from datetime import datetime, timedelta
from typing import Any

from renaser_conversacion.portero.canales.puerto import EventoEntrante
from renaser_conversacion.portero.dominio.reglas import Decision, Estado, Resolucion, resolver
from renaser_conversacion.portero.dominio.tipos import Efecto, EventoRegla, Regla

VENTANA_PRIVADA = timedelta(days=7)
MOTIVO_VENTANA = "La respuesta privada ya venció: Instagram solo la permite durante 7 días"


@dataclass(frozen=True)
class Plan:
    resolucion: Resolucion
    regla: Regla | None
    publica: Efecto | None
    privada: Efecto | None
    etiquetas: tuple[Efecto, ...]
    derivar: bool
    vencida: bool

    @property
    def ganadora(self) -> Decision | None:
        return self.resolucion.ganadora


def regla_de_fila(f: Mapping[str, Any]) -> Regla:
    """Una fila de `portero_regla` como `Regla` del motor."""
    return Regla(
        id=str(f["id"]),
        disparador=f["disparador"],
        alcance=f["alcance"],
        cuenta_id=str(f["cuenta_id"]) if f.get("cuenta_id") else None,
        publicacion_externa=f.get("publicacion_externa"),
        parametros=dict(f.get("parametros") or {}),
        acciones=tuple(f.get("acciones") or ()),
        prioridad=int(f.get("prioridad", 100)),
        campana_codigo=f.get("campana_codigo"),
        etiqueta=f.get("etiqueta"),
        variaciones=tuple(f.get("variaciones") or ()),
        activa=bool(f.get("activa", True)),
        vigente_desde=f.get("vigente_desde"),
        vigente_hasta=f.get("vigente_hasta"),
        version=int(f.get("version", 1)),
    )


def evento_de_comentario(
    ev: EventoEntrante, cuenta_id: str, ya_recibio: frozenset[str] = frozenset()
) -> EventoRegla:
    return EventoRegla(
        tipo="COMENTARIO",
        cuenta_id=cuenta_id,
        red=ev.red,
        id_externo=ev.comentario_id or ev.id_proveedor,
        persona=ev.persona.id_externo if ev.persona else "",
        ocurrio_en=ev.ocurrio_en,
        texto=ev.texto or "",
        publicacion=ev.publicacion,
        publicacion_original=ev.publicacion_origen,
        ya_recibio=ya_recibio,
    )


def planificar(evento: EventoRegla, reglas: list[Regla], estado: Estado | None, ahora: datetime) -> Plan:
    res = resolver(evento, reglas, estado)
    g = res.ganadora
    regla = next((r for r in reglas if g and r.id == g.regla_id), None)
    publica = privada = None
    etiquetas: list[Efecto] = []
    derivar = False
    if g:
        for e in g.efectos:
            if e.tipo == "RESPUESTA_PUBLICA" and publica is None:
                publica = e
            elif e.tipo in ("MENSAJE_PRIVADO",) and privada is None:
                privada = e
            elif e.tipo == "ETIQUETA":
                etiquetas.append(e)
            elif e.tipo == "DERIVAR_HUMANO":
                derivar = True
    vencida = ahora - evento.ocurrio_en > VENTANA_PRIVADA
    if vencida:
        publica = privada = None  # ni la privada (vence a los 7 días) ni una pública a destiempo
    return Plan(res, regla, publica, privada, tuple(etiquetas), derivar, vencida)


def contenido_privado(efecto: Efecto, enlace: Callable[[], str | None] | None = None) -> dict[str, Any]:
    """`{texto, botones[{titulo, payload|url}]}` de un efecto MENSAJE_PRIVADO.

    Con `vinculo` el botón es un enlace a WhatsApp con el código `(r:…)`; si no se pudo emitir el código
    (la cuenta aún no está lista) el mensaje sale sin botón de vínculo en lugar de inventar uno.
    """
    d = efecto.datos
    botones: list[dict[str, str]] = [dict(b) for b in d.get("botones", ())]
    if d.get("vinculo"):
        url = enlace() if enlace else None
        if url:
            botones = [{"titulo": d.get("boton", "Seguir por WhatsApp")[:20], "url": url}]
    return {"texto": d["texto"], "botones": botones}
