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

La conversación sigue viva: una respuesta normal termina con una pregunta corta u
ofrecimiento (`con_seguimiento`) que el propio bot sabe atender después («¿Te paso la
ubicación?»). Nunca en un handoff, en la baja, cuando el evento ya pasó ni cuando la
persona se está despidiendo («gracias», «ok, chau»): ahí insistir molesta.
"""
from __future__ import annotations

import re
import unicodedata
from datetime import date

from event_agent.schemas import Contexto, DiaEvento, Intencion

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
    # Solo el inicio, como el bot del CRM: la hora de fin no es algo que haya que decir.
    if d.inicio:
        partes.append(f"a las {d.inicio}")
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


def saludo(ctx: Contexto, pasado: bool = False) -> str:
    """A un «hola» se le contesta, no se le pasa al equipo: y se dice qué se puede pedir.

    Si su evento ya pasó no se ofrece «dónde y a qué hora»: se dice que pasó.
    """
    if pasado:
        cola = f"Soy el asistente de RENASER. {ya_paso(ctx, sin_nombre=True)}"
        return _con(ctx, f"👋 ¡Hola, {_nombre(ctx)}! {cola}", f"👋 ¡Hola! {cola}")
    opciones = _lista([
        "tu entrada con el código QR",
        f"dónde y a qué hora es {_evento(ctx)}",
        "confirmar o cancelar tu asistencia",
    ])
    cola = f"Soy el asistente de RENASER. Te puedo ayudar con:\n{opciones}\n¿Qué necesitas?"
    return _con(ctx, f"👋 ¡Hola, {_nombre(ctx)}! {cola}", f"👋 ¡Hola! {cola}")


def evento_pasado(ctx: Contexto, hoy: date) -> bool:
    """Todos sus días quedaron atrás. Sin fechas no se puede saber: se asume que no pasó."""
    fechas = [d.fecha for d in ctx.dias if d.fecha]
    return bool(fechas) and max(fechas) < hoy


def ya_paso(ctx: Contexto, sin_nombre: bool = False) -> str:
    """Sin dirección ni horario a propósito: con ellos alguien podría ir y no encontrar nada."""
    ultimo = max((d for d in ctx.dias if d.fecha), key=lambda d: d.fecha)
    cola = (f"{_evento(ctx)} ya pasó (fue el {fecha_legible(ultimo.fecha)}). Si quieres venir a una "
            "próxima sesión, escríbenos por aquí y te ayudamos 🙌")
    if sin_nombre:
        return "Tu inscripción es a " + cola
    return _con(ctx, f"{_nombre(ctx)}, {cola}", cola[0].upper() + cola[1:])


# --------------------------------------------------------------- acciones --

def _acuse(ctx: Contexto, saludo: str, cola: str) -> str:
    return _con(ctx, f"{saludo}, {_nombre(ctx)}. {cola}", f"{saludo}. {cola}")


def confirmar(ctx: Contexto) -> str:
    cola = (f"Recibimos tu confirmación para {_evento(ctx)}. Si todo está en orden, antes del "
            "evento te llega por aquí tu entrada con el código QR.")
    return _con(ctx, f"✅ ¡Gracias, {_nombre(ctx)}! {cola}", f"✅ ¡Gracias! {cola}")


def cancelar(ctx: Contexto) -> str:
    return _acuse(ctx, "Entendido", f"Tomamos nota de que no podrás asistir a {_evento(ctx)}. "
                                    "Si cambias de planes, escríbenos por aquí.")


def reenviar_qr(ctx: Contexto) -> str:
    return _acuse(ctx, "🎟️ Claro", f"Si tu inscripción a {_evento(ctx)} sigue activa, "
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


# ------------------------------------------------------------ seguimiento --
# Preguntas que el bot sabe responder después (horario, ubicación) o abiertas y amables. Sin
# números ni datos: no le dan nada nuevo que revisar al output_guard.

_SEGUIMIENTO: dict[Intencion, str] = {
    Intencion.CONSULTAR_UBICACION: "¿Te paso también el horario?",
    Intencion.CONSULTAR_HORARIO: "¿Te paso también la ubicación?",
    Intencion.CONFIRMAR_ASISTENCIA: "¿Te paso la ubicación para que llegues sin problema?",
    Intencion.ELEGIR_DIAS: "¿Te paso la ubicación para que llegues sin problema?",
    Intencion.REENVIAR_QR: "¿Te ayudo con algo más para ese día?",
    Intencion.CANCELAR_ASISTENCIA: "¿Hay algo más en lo que te pueda ayudar?",
    Intencion.DAR_FEEDBACK: "¿Hay algo que te gustaría que mejoremos para la próxima?",
}

# Quien solo agradece o se despide está cerrando la conversación: no se le pregunta nada más.
_PALABRAS_CIERRE = {
    "gracias", "muchas", "mil", "muchisimas", "ok", "okey", "oka", "okis", "listo", "ya", "perfecto",
    "genial", "excelente", "buenisimo", "super", "dale", "vale", "entendido", "de", "acuerdo", "chau",
    "chao", "adios", "hasta", "luego", "pronto", "nos", "vemos", "bye", "bendiciones", "igualmente",
    "a", "ti", "usted", "y", "bueno", "bien",
}
_NUCLEO_CIERRE = {
    "gracias", "ok", "okey", "oka", "okis", "listo", "perfecto", "entendido", "dale", "vale", "chau",
    "chao", "adios", "luego", "vemos", "bye", "acuerdo", "bendiciones", "igualmente",
}


def _palabras(mensaje: str) -> list[str]:
    sin_tildes = "".join(c for c in unicodedata.normalize("NFD", mensaje.lower()) if not unicodedata.combining(c))
    return re.findall(r"[a-zñ]+", sin_tildes)


def es_cierre(mensaje: str | None) -> bool:
    """«gracias», «ok, chau», «listo, nos vemos 👍»: solo palabras de despedida o acuerdo."""
    palabras = _palabras(mensaje or "")
    if not palabras:
        # Solo emojis o signos («👍», «🙏»): también es cerrar.
        return bool((mensaje or "").strip()) and "?" not in (mensaje or "")
    return all(p in _PALABRAS_CIERRE for p in palabras) and any(p in _NUCLEO_CIERRE for p in palabras)


def _termina_en_pregunta(texto: str) -> bool:
    for c in reversed(texto.rstrip()):
        if c.isalnum() or c in "?.!":
            return c == "?"
    return False


def con_seguimiento(texto: str | None, intencion: Intencion, mensaje: str | None) -> str | None:
    """La respuesta con una pregunta corta al final, cuando es natural. Sin texto (handoff), en la
    baja, si ya termina en pregunta o si la persona se despide, queda igual."""
    if not texto or intencion not in _SEGUIMIENTO or es_cierre(mensaje) or _termina_en_pregunta(texto):
        return texto
    return f"{texto}\n{_SEGUIMIENTO[intencion]}"


def despedida(ctx: Contexto) -> str:
    """A quien agradece o se despide: corto, sin menú y sin otra pregunta."""
    return _con(ctx, f"¡De nada, {_nombre(ctx)}! 🙌 Aquí estoy si necesitas algo más.",
                "¡De nada! 🙌 Aquí estoy si necesitas algo más.")
