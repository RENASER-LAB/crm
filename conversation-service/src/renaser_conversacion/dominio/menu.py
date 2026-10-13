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

from renaser_conversacion.agentes.validadores import REFERENTE_AMBIGUO
from renaser_conversacion.dominio import captacion
from renaser_conversacion.dominio.contratos import Boton, ContenidoInteractivo
from renaser_conversacion.dominio.modelos import Propuesta
from renaser_conversacion.dominio.operaciones import (
    INTENCION_INSCRIPCION,
    PropuestaInteractiva,
    _inscribible,
    opcion_elegida,
)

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
# Lo que el modelo no puede confirmar (o no entendió): el bot no se calla ni pasa solo a una persona;
# ofrece el menú y que la persona elija hablar con alguien.
NO_LO_SE = (
    "Mmm, eso no lo tengo confirmado todavía 🙏. ¿Te ayudo con algo de esto? Si prefieres, toca "
    "«🙋 Una persona» y alguien del equipo te escribe.\n\n" + MARCA
)
# Un reclamo necesita a alguien del equipo: se pide disculpas y pasa a una persona.
QUEJA = re.compile(
    r"\b(?:no\s+me\s+(?:lleg[oó]|llega|llegaron|lleg[oa]n)|(?:me\s+)?cobr\w*\s+(?:doble|dos\s+veces|de\s+m[aá]s)|"
    r"estafa\w*|reclamo|queja|no\s+(?:pude|puedo)\s+(?:entrar|ingresar)|"
    r"cancel\w*\s+(?:mi\s+)?(?:inscripci[oó]n|registro|cupo)|devoluci[oó]n|reembolso|"
    r"me\s+equivoqu[eé]|corregir\s+mi|cambiar\s+mi\s+(?:nombre|correo|n[uú]mero|fecha))\b",
    re.IGNORECASE,
)
QUEJA_RESPUESTA = (
    "Lamento la molestia 🙏. Le paso tu caso al equipo para que lo revise; una persona te escribe "
    "por aquí lo antes posible."
)
# Pedir a una persona en cualquier momento (no solo desde el menú).
QUIERE_PERSONA = re.compile(
    r"(?:\b(?:hablar|comun[ií]c\w*|conversar|contact\w*|p[aá]s[ae]me|p[aá]senme|derív\w*|deriv\w*)\b.{0,25}"
    r"\b(?:persona|humano|asesor[a]?|alguien|operador[a]?|agente|representante|el\s+equipo)\b)|"
    r"^\W*(?:un[a]?\s+)?(?:asesor[a]?|operador[a]?|agente|humano|persona\s+real)\W*$|"
    r"\b(?:me\s+pueden\s+(?:llamar|atender)|ll[aá]m[ae]nme|ll[aá]mame|quiero\s+una\s+llamada)\b",
    re.IGNORECASE,
)
# Inscribir a otra persona: la inscripción y el QR van a nombre de quien escribe.
VERBO_INSCRIBIR = re.compile(r"\b(?:inscrib\w*|registr\w*|apunt\w*)\b", re.IGNORECASE)
TERCERO = re.compile(
    r"\b(?:a\s+mi|mi)\s+(?:herman[oa]|amig[oa]|mam[aá]|pap[aá]|madre|padre|espos[oa]|hij[oa]|pareja|"
    r"novi[oa]|prim[oa]|t[ií][oa]|compañer[oa]|vecin[oa]|jefe|jefa)\b|\b(?:la|lo|las|los)\s+puedes\s+inscribir\b",
    re.IGNORECASE,
)
TERCERO_RESPUESTA = (
    "Para inscribir a otra persona, pídele que nos escriba desde su propio WhatsApp 🙏: así la "
    "inscripción y su entrada quedan a su nombre.\n\n" + MARCA
)
# Preguntas por eventos, fechas o lugar: sin eventos publicados se sigue con la captación.
PREGUNTA_EVENTO = re.compile(
    r"\b(?:eventos?|pr[oó]xim[oa]s?|fechas?|cu[aá]ndo|d[oó]nde|lugar|ubicaci[oó]n|direcci[oó]n|hora|"
    r"horarios?|presencial|virtual|dura|duraci[oó]n|talleres?|sedes?|s[aá]bado|domingo|ciudad)\b",
    re.IGNORECASE,
)
CORTESIA_RESPUESTA = "¡Con gusto! 😊 Si necesitas algo más, aquí estoy.\n\n" + MARCA
RISA = re.compile(r"^\W*(?:j+a+(?:j+a+)*|j+e+(?:j+e+)*|ha(?:ha)+|xd+|lol)\W*$", re.IGNORECASE)
# «¿Quién eres?», «quien sos», «¿eres un bot?»: se presenta con el menú.
QUIEN = re.compile(
    r"\b(?:qui[eé]n\s+(?:eres|sos|es|habla|me\s+escribe)|qu[eé]\s+eres|"
    r"eres\s+(?:un\s+)?(?:bot|robot|humano|persona)|con\s+qui[eé]n\s+hablo)\b",
    re.IGNORECASE,
)

# Solo saludos y pedidos genéricos de información; «hola, ¿cuánto cuesta?» no entra aquí.
DISPARA = frozenset(
    "hola holaa holaaa holi ola buenas buenos buen saludos hi hello info informacion información menu "
    "menú ayuda inicio".split()
)
ACOMPANA = frozenset(
    """dia día dias días tarde tardes noche noches que qué tal como cómo estas estás esta está quiero
    quisiera necesito deseo me das dan pasas pasan envias envías mandas mas más por favor porfa gracias
    amigo amiga señorita joven del de sobre los las el evento eventos detalle detalles""".split()
)
# «detalles?», «¿me cuentas?»: pedidos genéricos que también abren el menú.
GENERICO = re.compile(
    r"^\W*(?:detalles?|m[aá]s\s+info\w*|me\s+cuentas|cu[eé]ntame|y\s+eso\s+qu[eé]\s+es)\W*$", re.I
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


def _con_menu(cuerpo: str, motivo: str) -> PropuestaInteractiva:
    return PropuestaInteractiva(
        respuesta=cuerpo,
        contenido=ContenidoInteractivo(type="interactive", body=cuerpo, buttons=BOTONES),
        motivo=motivo[:500],
    )


def no_lo_se(motivo: str = "") -> PropuestaInteractiva:
    return _con_menu(NO_LO_SE, "menu_no_lo_se: " + motivo if motivo else "menu_no_lo_se")


def _sin_letras(texto: str) -> bool:
    """«👋», «👍», «?», «...»: nada que leer."""
    return bool(texto.strip()) and not re.search(r"[^\W_]", texto)


def medio_sin_texto(tipo: str, motivo: str = "", detalle: str = "") -> PropuestaInteractiva:
    """Nota de voz o sticker: no se pasa a una persona por eso; se pide escribirlo y se ofrece el menú.
    `detalle` dice por qué no se pudo usar el audio («porque dura más de 60 segundos»)."""
    if tipo == "audio":
        cuerpo = (
            f"Recibí tu nota de voz 🎧, pero no pude procesarla{detalle}. ¿Me escribes tu consulta?\n\n"
            if detalle
            else "Recibí tu nota de voz 🎧, pero por ahora no puedo escucharla. ¿Me escribes tu consulta?\n\n"
        ) + MARCA
    else:
        cuerpo = "¡Gracias! 😊 ¿En qué te ayudo?\n\n" + MARCA
    return PropuestaInteractiva(
        respuesta=cuerpo,
        contenido=ContenidoInteractivo(type="interactive", body=cuerpo, buttons=BOTONES),
        motivo=f"menu_medio_{tipo}: {motivo}"[:500],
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


def _pide_inscribirse(turno: dict) -> bool:
    """«Quiero inscribirme» escrito a mano (la misma intención que reconoce operaciones)."""
    entrada = turno["entradas"][-1]
    texto = entrada.get("texto") or ""
    return entrada.get("tipo") == "text" and bool(
        INTENCION_INSCRIPCION.search(texto) and not REFERENTE_AMBIGUO.search(texto)
    )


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
    entrada = turno["entradas"][-1]
    texto = (entrada.get("texto") or "").strip() if entrada.get("tipo") == "text" else ""
    if opcion is None and texto:
        # Antes que nada, lo que necesita a alguien del equipo.
        if QUEJA.search(texto):
            return Propuesta(respuesta=QUEJA_RESPUESTA, derivar=True, motivo="menu_queja")
        if QUIERE_PERSONA.search(texto):
            return Propuesta(respuesta=PERSONA, derivar=True, motivo="menu_pide_persona")
        if VERBO_INSCRIBIR.search(texto) and (TERCERO.search(texto) or REFERENTE_AMBIGUO.search(texto)):
            return _con_menu(TERCERO_RESPUESTA, "menu_inscribir_a_otro")
    if opcion is None and _pide_inscribirse(turno):
        opcion = "inscribir"
        if con_inscripcion and any(_inscribible(p["contenido"]) for p in turno["publicaciones"]):
            return None  # «quiero inscribirme» con eventos abiertos: lo atiende operaciones tal cual
    if opcion == "inscribir":
        if con_inscripcion and any(_inscribible(p["contenido"]) for p in turno["publicaciones"]):
            turno["intencion"] = "inscribir"
            return None
        return Propuesta(respuesta=SIN_INSCRIPCION, motivo="menu_sin_inscripcion")
    if not texto:
        return None
    if es_saludo(texto) or GENERICO.fullmatch(texto) or (len(texto) <= 60 and QUIEN.search(texto)):
        return bienvenida()
    if _sin_letras(texto) or RISA.fullmatch(texto) or captacion.CORTESIA.fullmatch(texto):
        # «👋» o «?» de entrada abren el menú; «ok», «gracias» o «jaja» después de algo, cortesía.
        hubo_antes = any(m["direccion"] == "SALIENTE" for m in turno["historial"])
        return _con_menu(CORTESIA_RESPUESTA, "menu_cortesia") if hubo_antes else bienvenida()
    if PREGUNTA_EVENTO.search(texto) and not turno["publicaciones"]:
        # Sin nada publicado (ni eventos ni preguntas frecuentes) el modelo no tiene qué decir: se
        # sigue la conversación y se capta. Con conocimiento publicado responde el modelo.
        return Propuesta(respuesta=SIN_EVENTOS, motivo="menu_pregunta_sin_eventos")
    return None
