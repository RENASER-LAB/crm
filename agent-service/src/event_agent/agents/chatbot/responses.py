"""Plantillas de respuesta. Aquí nace TODO el texto que va a WhatsApp.

Sin modelo de lenguaje: texto fijo con huecos que solo se llenan con datos del
contexto de Spring o del vault.

Para intenciones de acción, el texto dice lo que DE VERDAD pasa: la solicitud
pasa al equipo. El agente solo propone la acción y hoy Spring la audita sin
ejecutarla (`AccionesAgenteNoCableadas`), así que "te reenviamos tu QR" sería
prometer algo que nadie hace. Cuando P2 ejecute las acciones, estos textos
podrán afirmar el resultado.

Devuelven None cuando no hay datos suficientes para responder sin inventar:
el nodo lo convierte en handoff.
"""
from __future__ import annotations

from datetime import date

from event_agent.schemas import Contexto, DiaEvento

_DIAS = ["lunes", "martes", "miércoles", "jueves", "viernes", "sábado", "domingo"]
_MESES = ["enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto",
          "septiembre", "octubre", "noviembre", "diciembre"]


def fecha_legible(f: date) -> str:
    return f"{_DIAS[f.weekday()]} {f.day} de {_MESES[f.month - 1]}"


def _nombre(ctx: Contexto) -> str:
    return (ctx.asistente.nombre or "").strip()


def _evento(ctx: Contexto) -> str:
    return (ctx.evento.nombre or "el evento").strip()


def _con(ctx: Contexto, con_nombre: str, sin_nombre: str) -> str:
    """Cada plantilla trae su versión con y sin nombre: así nunca tocamos mayúsculas
    ni rompemos nombres propios ("Evento Demo" no debe volverse "evento Demo")."""
    return con_nombre if _nombre(ctx) else sin_nombre


def _dia_legible(d: DiaEvento) -> str:
    partes = [fecha_legible(d.fecha) if d.fecha else None]
    if d.inicio and d.fin:
        partes.append(f"de {d.inicio} a {d.fin}")
    elif d.inicio:
        partes.append(f"desde las {d.inicio}")
    return " ".join(p for p in partes if p)


def _con_notas(texto: str | None, notas: list[str]) -> str | None:
    piezas = [p for p in [texto, *notas] if p]
    return "\n".join(piezas) if piezas else None


# ---------------------------------------------------------- conocimiento --

def ubicacion(ctx: Contexto, notas: list[str]) -> str | None:
    if ctx.evento.sede:
        frase = f"{_evento(ctx)} es en {ctx.evento.sede.strip()}."
        base = _con(ctx, f"{_nombre(ctx)}, {frase}", frase)
    else:
        base = None
    return _con_notas(base, notas)


def horario(ctx: Contexto, notas: list[str]) -> str | None:
    dias = [_dia_legible(d) for d in ctx.dias if d.fecha or d.inicio]
    if len(dias) == 1:
        frase = f"{_evento(ctx)} es el {dias[0]}."
    elif dias:
        frase = f"{_evento(ctx)} tiene estos días:\n" + "\n".join(f"- {d}" for d in dias)
    else:
        return _con_notas(None, notas)
    return _con_notas(_con(ctx, f"{_nombre(ctx)}, {frase}", frase), notas)


# --------------------------------------------------------------- acciones --

def _al_equipo(ctx: Contexto, saludo: str, pedido: str) -> str:
    """Reconoce el pedido sin afirmar que se ejecutó: lo decide y lo hace Spring/P2."""
    cola = f"Le pasamos al equipo {pedido}."
    return _con(ctx, f"{saludo}, {_nombre(ctx)}. {cola}", f"{saludo}. {cola}")


def confirmar(ctx: Contexto) -> str:
    return _al_equipo(ctx, "Gracias", f"tu confirmación para {_evento(ctx)}")


def cancelar(ctx: Contexto) -> str:
    return _al_equipo(ctx, "Recibido", f"tu solicitud de cancelar tu asistencia a {_evento(ctx)}")


def reenviar_qr(ctx: Contexto) -> str:
    return _al_equipo(ctx, "Claro", f"tu pedido para que te reenvíe tu entrada a {_evento(ctx)}")


def baja(ctx: Contexto) -> str:
    """La baja es un derecho y tiene que ser inmediata: no puede quedar en manos del equipo.

    Spring la aplica sola, sin pasar por el agente, cuando el mensaje es la palabra BAJA
    (`TextoBaja`). A quien la pide con otras palabras se le da esa vía exacta.
    """
    cola = "Para dejar de recibir mensajes al instante, responde solo con la palabra BAJA."
    return _con(ctx, f"Entendido, {_nombre(ctx)}. {cola}", f"Entendido. {cola}")


def dias_elegidos(ctx: Contexto, ids: list[str]) -> str:
    elegidos = [_dia_legible(d) for d in ctx.dias if d.id in ids]
    lista = ", ".join(elegidos) if elegidos else "los días indicados"
    return _al_equipo(ctx, "Perfecto", f"tu elección de días para {_evento(ctx)}: {lista}")


def preguntar_dias(ctx: Contexto) -> str | None:
    opciones = [_dia_legible(d) for d in ctx.dias if d.fecha]
    if not opciones:
        return None
    lista = "\n".join(f"- {o}" for o in opciones)
    return _con(ctx, f"{_nombre(ctx)}, ¿qué días asistirás a {_evento(ctx)}?\n{lista}", f"¿Qué días asistirás a {_evento(ctx)}?\n{lista}")


# --------------------------------------------------------------- feedback --

def gracias_feedback(ctx: Contexto) -> str:
    cola = f"La tomamos en cuenta para mejorar {_evento(ctx)}."
    return _con(ctx, f"¡Gracias por tu opinión, {_nombre(ctx)}! {cola}", f"¡Gracias por tu opinión! {cola}")
