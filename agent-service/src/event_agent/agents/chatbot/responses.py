"""Plantillas de respuesta. Aquí nace TODO el texto que va a WhatsApp.

Sin modelo de lenguaje: texto fijo con huecos que solo se llenan con datos del
contexto de Spring (incluido lo que el equipo carga en el CRM) o del vault. Así el
bot suena cercano sin poder inventar una dirección ni una hora.

Tono: se habla con la persona por su primer nombre, el evento va en *negrita*
(formato de WhatsApp), como mucho un emoji por mensaje y, cuando sirve, se dice
qué pasa después.

Para intenciones de acción, el texto ACUSA RECIBO y no afirma el resultado. El
agente solo propone; Spring convierte la propuesta en el mismo evento que un
botón y la máquina de estados de P2 puede rechazarla (alguien en BAJA no se
confirma). Donde el resultado tiene una condición conocida, se dice.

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
    """El primer nombre: «Lucía», no «Lucía Prueba Quispe». Así se le habla a alguien."""
    partes = (ctx.asistente.nombre or "").split()
    return partes[0] if partes else ""


def _evento(ctx: Contexto) -> str:
    nombre = (ctx.evento.nombre or "").strip()
    return f"*{nombre}*" if nombre else "el evento"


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


def _lista(elementos: list[str]) -> str:
    return "\n".join(f"• {e}" for e in elementos)


def _con_notas(texto: str | None, notas: list[str]) -> str | None:
    piezas = [p for p in [texto, *notas] if p]
    return "\n".join(piezas) if piezas else None


# ---------------------------------------------------------- conocimiento --

def ubicacion(ctx: Contexto, notas: list[str]) -> str | None:
    lugar = ", ".join(p.strip() for p in [ctx.evento.sede, ctx.evento.direccion] if p and p.strip())
    if lugar:
        frase = f"{_evento(ctx)} es en {lugar}."
        base = _con(ctx, f"📍 {_nombre(ctx)}, {frase}", f"📍 {frase}")
    elif notas or ctx.evento.maps_url:
        base = _con(ctx, f"📍 {_nombre(ctx)}, así llegas a {_evento(ctx)}:", f"📍 Así llegas a {_evento(ctx)}:")
    else:
        return None
    mapa = f"Cómo llegar: {ctx.evento.maps_url.strip()}" if ctx.evento.maps_url else None
    return "\n".join(p for p in [base, mapa, *notas] if p)


def horario(ctx: Contexto, notas: list[str]) -> str | None:
    dias = [_dia_legible(d) for d in ctx.dias if d.fecha or d.inicio]
    if len(dias) == 1:
        frase = f"{_evento(ctx)} es el {dias[0]}."
    elif dias:
        frase = f"{_evento(ctx)} tiene estos días:\n{_lista(dias)}"
    else:
        return _con_notas(None, notas)
    return _con_notas(_con(ctx, f"🗓️ {_nombre(ctx)}, {frase}", f"🗓️ {frase}"), notas)


# --------------------------------------------------------------- acciones --

def _acuse(ctx: Contexto, saludo: str, cola: str) -> str:
    return _con(ctx, f"{saludo}, {_nombre(ctx)}. {cola}", f"{saludo}. {cola}")


def confirmar(ctx: Contexto) -> str:
    return _acuse(ctx, "✅ ¡Gracias", f"Recibimos tu confirmación para {_evento(ctx)}. "
                                     "Si todo está en orden, antes del evento te llega por aquí "
                                     "tu entrada con el código QR.")


def cancelar(ctx: Contexto) -> str:
    return _acuse(ctx, "Entendido", f"Tomamos nota de que no podrás asistir a {_evento(ctx)}. "
                                    "Si cambias de planes, escríbenos por aquí.")


def reenviar_qr(ctx: Contexto) -> str:
    return _acuse(ctx, "🎟️ Claro", f"Si tu asistencia a {_evento(ctx)} está confirmada, "
                                   "en unos minutos te llega tu entrada por aquí.")


def baja(ctx: Contexto) -> str:
    """La baja es un derecho y tiene que ser inmediata: no puede quedar en manos del equipo.

    Spring la aplica sola, sin pasar por el agente, cuando el mensaje es la palabra BAJA
    (`TextoBaja`). A quien la pide con otras palabras se le da esa vía exacta.
    """
    return _acuse(ctx, "Entendido", "Para dejar de recibir mensajes al instante, "
                                    "responde solo con la palabra BAJA.")


def dias_elegidos(ctx: Contexto, ids: list[str]) -> str:
    elegidos = [_dia_legible(d) for d in ctx.dias if d.id in ids] or ["los días indicados"]
    return _acuse(ctx, "Perfecto", f"Recibimos tu elección para {_evento(ctx)}:\n{_lista(elegidos)}")


def preguntar_dias(ctx: Contexto) -> str | None:
    opciones = [_dia_legible(d) for d in ctx.dias if d.fecha]
    if not opciones:
        return None
    pregunta = f"¿qué días vendrás a {_evento(ctx)}?\n{_lista(opciones)}\nRespóndeme con el que prefieras."
    return _con(ctx, f"{_nombre(ctx)}, {pregunta}", pregunta[0].upper() + pregunta[1:])


# --------------------------------------------------------------- feedback --

def gracias_feedback(ctx: Contexto) -> str:
    cola = f"Tu opinión nos ayuda a que {_evento(ctx)} sea cada vez mejor."
    return _con(ctx, f"¡Gracias por contarnos, {_nombre(ctx)}! 🙌 {cola}", f"¡Gracias por contarnos! 🙌 {cola}")
