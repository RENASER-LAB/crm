"""Bienvenida y menú: quien saluda o pide información recibe opciones, no un «te escribe el equipo».

    «hola», «buenas tardes», «info», «menú»…  -> bienvenida con tres botones (o 1, 2, 3 por texto)
    📅 Próximos eventos -> los eventos que publica el CRM y otra vez el menú; sin eventos, la
                           captación (nombre → ciudad → grupo) para avisarle primero
    📝 Inscribirme      -> la inscripción del CRM (dominio/operaciones) si hay eventos con inscripción
                           abierta; si no, la misma captación
    🙋 Una persona      -> pasa al equipo

Como la captación: determinista, no gasta modelo y el paso se deduce del último mensaje que salió.
Lo que no es saludo ni respuesta al menú sigue su camino (operaciones, modelo).
"""

import re

from renaser_conversacion.dominio import captacion
from renaser_conversacion.dominio.contratos import Boton, ContenidoInteractivo
from renaser_conversacion.dominio.modelos import Propuesta
from renaser_conversacion.dominio.operaciones import PropuestaInteractiva, _inscribible, opcion_elegida

MODELO = "menu-v1"
# Marca fija al final del menú: con ella se sabe que la persona está respondiendo a las opciones.
MARCA = "Elige una opción o escríbeme tu consulta."
BIENVENIDA = "¡Hola! 👋 Soy el asistente de RENASER. ¿En qué te ayudo?\n\n" + MARCA
# WhatsApp corta los títulos a 20 caracteres (los emojis cuentan doble).
BOTONES = [
    Boton(id="menu:eventos", title="📅 Próximos eventos"),
    Boton(id="menu:inscribir", title="📝 Inscribirme"),
    Boton(id="menu:persona", title="🙋 Una persona"),
]
EVENTOS = "📅 Estos son nuestros próximos eventos:\n\n{lista}\n\n¿Te inscribo? " + MARCA
# Las dos terminan en la pregunta de la captación: el siguiente mensaje sigue ese recorrido.
SIN_EVENTOS = (
    "Estamos preparando las próximas fechas 📅. Déjame tus datos y te avisamos apenas abramos "
    "inscripciones.\n\nPara registrarte, " + captacion.PIDE_NOMBRE
)
SIN_INSCRIPCION = (
    "Por ahora no tenemos inscripción abierta por aquí. Déjame tus datos y te avisamos primero.\n\n"
    "Para registrarte, " + captacion.PIDE_NOMBRE
)
PERSONA = "¡Claro! 🙋 Ya le aviso al equipo: una persona te escribe por aquí lo antes posible."

# Solo saludos y pedidos genéricos de información; «hola, ¿cuánto cuesta?» no entra aquí.
DISPARA = frozenset(
    "hola holaa holaaa holi ola buenas buenos buen saludos hi hello info informacion información menu "
    "menú ayuda inicio".split()
)
ACOMPANA = frozenset(
    """dia día dias días tarde tardes noche noches que qué tal como cómo estas estás esta está quiero
    quisiera necesito deseo me das dan mas más por favor porfa gracias amigo amiga señorita joven""".split()
)
PALABRA = re.compile(r"[^\W\d_]+")
OPCIONES = {
    "eventos": re.compile(r"^(?:1|1️⃣|uno)\W*$|\b(?:eventos?|fechas?|pr[oó]xim[oa]s?|talleres?)\b", re.I),
    "inscribir": re.compile(r"^(?:2|2️⃣|dos)\W*$|\b(?:inscrib\w*|registr\w*|apunt\w*|participar)\b", re.I),
    "persona": re.compile(r"^(?:3|3️⃣|tres)\W*$", re.I),
}


def es_saludo(texto: str) -> bool:
    palabras = [p.lower() for p in PALABRA.findall(texto)]
    return (
        0 < len(texto.strip()) <= 60
        and any(p in DISPARA for p in palabras)
        and all(p in DISPARA or p in ACOMPANA for p in palabras)
    )


def bienvenida() -> PropuestaInteractiva:
    return PropuestaInteractiva(
        respuesta=BIENVENIDA,
        contenido=ContenidoInteractivo(type="interactive", body=BIENVENIDA, buttons=BOTONES),
        motivo="menu_bienvenida",
    )


def _opcion(turno: dict, anterior: str) -> str | None:
    entrada = turno["entradas"][-1]
    boton = opcion_elegida(entrada.get("contenido") or {})
    if boton.startswith("menu:"):
        return boton.split(":", 1)[1]
    if MARCA not in anterior or entrada.get("tipo") != "text":
        return None
    texto = (entrada.get("texto") or "").strip()
    if captacion.PIDE_PERSONA.search(texto):
        return "persona"
    return next((nombre for nombre, patron in OPCIONES.items() if patron.search(texto)), None)


def _eventos(turno: dict) -> list[dict]:
    return [p for p in turno["publicaciones"] if (p["contenido"] or {}).get("type") == "EVENTO"]


def atender(turno: dict, con_inscripcion: bool) -> Propuesta | None:
    """Propuesta del menú, o None. Si la persona eligió inscribirse y hay eventos con inscripción
    abierta, marca `turno["intencion"] = "inscribir"` y devuelve None: lo atiende operaciones."""
    anterior = captacion._ultimo_saliente(turno)
    opcion = _opcion(turno, anterior)
    if opcion == "persona":
        return Propuesta(respuesta=PERSONA, derivar=True, motivo="menu_pide_persona")
    if opcion == "eventos":
        eventos = _eventos(turno)
        if not eventos:
            return Propuesta(respuesta=SIN_EVENTOS, motivo="menu_sin_eventos")
        lista = "\n\n".join("• " + e["contenido"]["respuesta"] for e in eventos[:5])
        cuerpo = EVENTOS.format(lista=lista)
        if len(cuerpo) > 1024:
            cuerpo = EVENTOS.format(lista=lista[: 1024 - len(EVENTOS) - 10].rstrip() + "…")
        return PropuestaInteractiva(
            respuesta=cuerpo,
            contenido=ContenidoInteractivo(type="interactive", body=cuerpo, buttons=BOTONES),
            fuentes=[str(e["id"]) for e in eventos[:5]],
            motivo="menu_eventos",
        )
    if opcion == "inscribir":
        if con_inscripcion and any(_inscribible(p["contenido"]) for p in turno["publicaciones"]):
            turno["intencion"] = "inscribir"
            return None
        return Propuesta(respuesta=SIN_INSCRIPCION, motivo="menu_sin_inscripcion")
    textos = [e for e in turno["entradas"] if e["tipo"] == "text" and (e["texto"] or "").strip()]
    if textos and es_saludo(textos[-1]["texto"]):
        return bienvenida()
    return None
