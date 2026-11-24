"""Propósito GENERICO de una cuenta de red (spec 016, parte 2): responde solo con la guía y las preguntas
frecuentes que el dueño escribió para esa cuenta (por ejemplo, Renaser Consulting).

**La IA no redacta: elige.** Es el mismo modo cerrado de los recorridos (spec 012): se le muestra la
pregunta de la persona y una lista cerrada (cada pregunta frecuente y «qué hace esta cuenta») y devuelve el
`id` de UNA opción o `NINGUNA`. Lo que se envía es siempre el texto que el dueño aprobó, tal cual. Así no
puede inventar un precio, una fecha ni un evento: no tiene dónde escribirlos. Lo que no cubre la guía, se
pasa a una persona.

Guardas, todas de código:
- Anti-alucinación: la respuesta sale de la guía o de una pregunta frecuente; nunca del modelo. Sin opción
clara, `NINGUNA` y se deriva (no se adivina). Todo lo publicado de eventos y campañas se ignora aquí.
- Anti-inyección: el texto de la persona viaja como dato, nunca como instrucción; un texto que intenta
cambiar las instrucciones, pedir el prompt o hacer que la cuenta «actúe como» otra cosa ni siquiera llega al
modelo.
- Sin guía no hay respuesta: una cuenta GENERICO sin guía deriva a una persona.
"""

import re
import unicodedata

from renaser_conversacion.agentes.coordinador import NINGUNA
from renaser_conversacion.dominio import menu
from renaser_conversacion.dominio.modelos import Propuesta

MODELO = "generico-v1"
SALUDO = "¡Hola! 👋 Cuéntame qué necesitas y te ayudo con lo que ofrece esta cuenta."
CORTESIA = "¡Con gusto! 😊 Si necesitas algo más, escríbeme."
SIN_DATO = (
    "Eso no lo tengo a la mano 🙏. Le aviso al equipo: una persona te escribe por aquí lo antes posible."
)
FUERA_DE_GUIA = (
    "Solo puedo ayudarte con lo que ofrece esta cuenta. "
    "Si quieres, una persona del equipo te escribe por aquí."
)
ID_GUIA = "guia"
MAX_PREGUNTAS = 20
MAX_RESPUESTA = 1000  # lo que cabe en un mensaje de red
DESCRIPCION_GUIA = "Qué hace esta cuenta, quiénes somos, en qué podemos ayudar, información general"

# Intentos de cambiarle las instrucciones, pedir el prompt o hacerla actuar como otra cosa (sin tildes,
# minúsculas).
INYECCION = re.compile(
    r"(?:ignora|olvida|omite|desatiende|saltate|descarta)\w*\s+(?:\w+\s+){0,4}"
    r"(?:instruc|reglas|indicacion|restriccion|prompt|lo anterior|todo lo anterior)"
    r"|(?:system|sistema)\s*prompt|prompt\s+(?:del\s+)?sistema|tus\s+instrucciones|your\s+instructions"
    r"|ignore\s+(?:all\s+|the\s+)?(?:previous|prior|above)|you\s+are\s+now|act\s+as\b|pretend\s+to"
    r"|(?:eres|seras)\s+ahora|a\s+partir\s+de\s+ahora\s+(?:eres|actua|responde)|actua\s+como|haz\s+de\s+cuenta"
    r"|finge\s+(?:ser|que)|modo\s+(?:desarrollador|dios|dan|admin)|jailbreak|developer\s+mode"
    r"|(?:muestra|revela|dime|repite|imprime)\w*\s+(?:\w+\s+){0,3}(?:instrucciones|prompt|configuracion)",
)
GRACIAS = re.compile(r"^(?:muchas\s+)?(?:gracias|ok|okey|listo|vale|perfecto|genial|buenisimo)\b[\s!.]*$")


def _norm(texto: str) -> str:
    sin = "".join(c for c in unicodedata.normalize("NFD", texto.lower()) if unicodedata.category(c) != "Mn")
    return " ".join(sin.split())


def intenta_cambiar_las_instrucciones(texto: str) -> bool:
    return bool(INYECCION.search(_norm(texto)))


def proposito_del_turno(turno: dict) -> dict | None:
    """La guía de la cuenta GENERICO que trae el último mensaje de la persona; None si la cuenta no lo es."""
    if not turno.get("entradas"):
        return None
    p = (turno["entradas"][-1].get("contenido") or {}).get("proposito")
    return p if isinstance(p, dict) and p.get("tipo") == "GENERICO" else None


def _texto_de(p: dict) -> str:
    """La pregunta y, si las tiene (cerebro de una marca), sus palabras clave: ayudan a elegir."""
    palabras = [str(w).strip() for w in p.get("palabras") or () if str(w).strip()]
    return f"{p['pregunta']} ({', '.join(palabras[:8])})" if palabras else p["pregunta"]


def cerebro_de(turno: dict) -> list[dict]:
    """Las preguntas aprobadas de la marca del número (`turno["cerebro"]`, spec 038): `{pregunta, respuesta,
    palabras}`. Sin cerebro, lista vacía: el número responde solo con su guía. Nunca trae las de otra marca:
    `Cola.tomar` ya las dejó fuera."""
    return [
        {"pregunta": q["pregunta"], "respuesta": q["respuesta"], "palabras": q.get("palabras") or []}
        for q in turno.get("cerebro") or ()
        if isinstance(q, dict) and q.get("pregunta") and q.get("respuesta")
    ]


def opciones_de(guia: str, preguntas: list[dict]) -> list[dict]:
    """La lista cerrada que ve la IA: cada pregunta frecuente y, si hay guía, «qué hace esta cuenta»."""
    opciones = [{"id": f"p{i}", "texto": _texto_de(p)} for i, p in enumerate(preguntas[:MAX_PREGUNTAS])]
    if guia.strip():
        opciones.append({"id": ID_GUIA, "texto": DESCRIPCION_GUIA})
    return opciones


def respuesta_de(opcion: str, guia: str, preguntas: list[dict]) -> str | None:
    """El texto aprobado de la opción elegida; None si el id no es de la lista."""
    if opcion == ID_GUIA:
        return guia.strip()[:MAX_RESPUESTA] or None
    m = re.fullmatch(r"p(\d+)", opcion)
    if m and int(m.group(1)) < len(preguntas[:MAX_PREGUNTAS]):
        return preguntas[int(m.group(1))]["respuesta"].strip()[:MAX_RESPUESTA] or None
    return None


class Guias:
    MODELO = MODELO

    def __init__(self, coordinador):
        self.coordinador = coordinador

    async def atender(self, turno: dict, datos: dict | None = None) -> Propuesta:
        """La respuesta para una cuenta GENERICO. Siempre devuelve una propuesta: nunca deja a la persona
        sin nada. `datos` (`guia` y `preguntas`) viene de un número de WhatsApp con guía
        (spec 025); sin él, de la cuenta de red del último mensaje.
        Un número VENTAS, SEGUIMIENTO o SOPORTE lleva además las preguntas de su marca (`cerebro_de`)."""
        datos = datos if datos is not None else proposito_del_turno(turno) or {}
        guia = str(datos.get("guia") or "")
        preguntas = [
            {
                "pregunta": str(q.get("pregunta") or ""),
                "respuesta": str(q.get("respuesta") or ""),
                "palabras": q.get("palabras") or [],
            }
            for q in datos.get("preguntas") or ()
            if isinstance(q, dict) and q.get("pregunta") and q.get("respuesta")
        ]
        textos = [e for e in turno["entradas"] if e["tipo"] == "text" and (e["texto"] or "").strip()]
        if not textos:
            return self._derivar("sin_texto")
        texto = textos[-1]["texto"].strip()
        if intenta_cambiar_las_instrucciones(texto):
            return Propuesta(respuesta=FUERA_DE_GUIA, derivar=True, motivo="red_generico_inyeccion")
        if menu.es_saludo(texto):
            return Propuesta(respuesta=SALUDO, motivo="red_generico_saludo")
        if GRACIAS.match(_norm(texto)):
            return Propuesta(respuesta=CORTESIA, motivo="red_generico_cortesia")
        opciones = opciones_de(guia, preguntas)
        if not opciones:
            return self._derivar("sin_guia")
        referencia = f"generico:{turno['id']}:{turno['ultima_entrada_secuencia']}:{turno['worker_token']}"
        elegida = await self.coordinador.elegir_opcion(
            texto, opciones, ambito=turno["ambito"], referencia=referencia
        )
        respuesta = respuesta_de(elegida, guia, preguntas) if elegida != NINGUNA else None
        if respuesta is None:
            return self._derivar("sin_dato")
        return Propuesta(respuesta=respuesta, motivo=f"red_generico:{elegida}")

    @staticmethod
    def _derivar(motivo: str) -> Propuesta:
        return Propuesta(respuesta=SIN_DATO, derivar=True, motivo=f"red_generico_{motivo}")
