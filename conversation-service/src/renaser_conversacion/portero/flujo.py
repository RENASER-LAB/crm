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
VENTANA_DM = timedelta(hours=24)
MOTIVO_VENTANA = "La respuesta privada ya venció: Instagram solo la permite durante 7 días"
MOTIVO_VENTANA_DM = "El mensaje es de hace más de 24 horas: Instagram ya no permite contestarlo"


@dataclass(frozen=True)
class Plan:
    resolucion: Resolucion
    regla: Regla | None
    publica: Efecto | None
    privada: Efecto | None
    etiquetas: tuple[Efecto, ...]
    derivar: bool
    vencida: bool
    dm: Efecto | None = (
        None  # mensaje directo a quien escribió (reglas de DM, mención o respuesta a historia)
    )

    @property
    def ganadora(self) -> Decision | None:
        return self.resolucion.ganadora


def _accion(a: Mapping[str, Any]) -> dict[str, Any]:
    """El CRM llama `tipo` a lo que el motor llama `accion`; se acepta cualquiera de los dos."""
    d = dict(a)
    if "accion" not in d and "tipo" in d:
        d["accion"] = d.pop("tipo")
    return d


def _acciones(lista: Any) -> tuple[dict[str, Any], ...]:
    """Las acciones de una regla. Las del CRM llegan con `tipo`, y ahí `PASAR_A_WHATSAPP` es el BOTÓN del
    mensaje privado (su `texto` es el título del botón) y `ENVIAR_DM` el mensaje: se juntan en una sola
    respuesta privada con botón y enlace de WhatsApp (Instagram permite una por comentario). Las del portero
    (`accion`) no se tocan."""
    lista = [dict(a) for a in lista or ()]
    if not any("tipo" in a and "accion" not in a for a in lista):
        return tuple(lista)
    dm = next((a for a in lista if a.get("tipo") == "ENVIAR_DM"), None)
    con_boton = any(a.get("tipo") == "PASAR_A_WHATSAPP" for a in lista)
    salida: list[dict[str, Any]] = []
    for a in lista:
        tipo = a.get("tipo")
        if tipo == "PASAR_A_WHATSAPP":
            salida.append(
                {
                    "accion": "PASAR_A_WHATSAPP",
                    "texto": (dm or {}).get("texto") or "Sigue la conversación por WhatsApp",
                    "boton": str(a.get("texto") or "Seguir por WhatsApp")[:20],
                }
            )
        elif tipo == "ENVIAR_DM" and con_boton:
            continue  # su texto va en el mensaje con el botón
        else:
            salida.append(_accion(a))
    return tuple(salida)


def regla_de_fila(f: Mapping[str, Any]) -> Regla:
    """Una fila de `portero_regla` como `Regla` del motor."""
    return Regla(
        id=str(f["id"]),
        disparador=f["disparador"],
        alcance=f["alcance"],
        cuenta_id=str(f["cuenta_id"]) if f.get("cuenta_id") else None,
        publicacion_externa=f.get("publicacion_externa"),
        parametros=dict(f.get("parametros") or {}),
        acciones=_acciones(f.get("acciones")),
        prioridad=int(f.get("prioridad", 100)),
        campana_codigo=f.get("campana_codigo"),
        campana_modo=f.get("campana_modo") or "EXPLICITA",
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


def evento_de_mensaje(
    ev: EventoEntrante,
    cuenta_id: str,
    tipo: str,
    primer_mensaje: bool,
    ya_recibio: frozenset[str] = frozenset(),
) -> EventoRegla:
    """Un DM, una mención o una respuesta a historia como evento del motor (`tipo` ya resuelto)."""
    return EventoRegla(
        tipo=tipo,  # type: ignore[arg-type]
        cuenta_id=cuenta_id,
        red=ev.red,
        id_externo=ev.mensaje_id or ev.id_proveedor,
        persona=ev.persona.id_externo if ev.persona else "",
        ocurrio_en=ev.ocurrio_en,
        texto=ev.texto or "",
        primer_mensaje=primer_mensaje,
        ref=ev.ref,
        ya_recibio=ya_recibio,
    )


def planificar(evento: EventoRegla, reglas: list[Regla], estado: Estado | None, ahora: datetime) -> Plan:
    res = resolver(evento, reglas, estado)
    g = res.ganadora
    regla = next((r for r in reglas if g and r.id == g.regla_id), None)
    publica = privada = dm = None
    etiquetas: list[Efecto] = []
    derivar = False
    if g:
        for e in g.efectos:
            if e.tipo == "RESPUESTA_PUBLICA" and publica is None:
                publica = e
            elif e.tipo in ("MENSAJE_PRIVADO",) and privada is None:
                privada = e
            elif e.tipo == "DM" and dm is None:
                dm = e
            elif e.tipo == "ETIQUETA":
                etiquetas.append(e)
            elif e.tipo == "DERIVAR_HUMANO":
                derivar = True
    limite = VENTANA_PRIVADA if evento.tipo == "COMENTARIO" else VENTANA_DM
    vencida = ahora - evento.ocurrio_en > limite
    if vencida:
        publica = privada = dm = None  # ni la privada (7 días) ni el DM (24 h) ni una pública a destiempo
    return Plan(res, regla, publica, privada, tuple(etiquetas), derivar, vencida, dm)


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
