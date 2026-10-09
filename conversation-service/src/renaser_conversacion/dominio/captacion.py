"""Captación desde redes: quien escribe por una publicación de Facebook, Instagram o TikTok.

El botón de cada publicación abre WhatsApp con un texto como «Hola, soy Natalia y vengo de
Instagram». Esa persona todavía no tiene evento: se la saluda, se le piden nombre completo y de
dónde es, y se la invita al grupo de WhatsApp.

    «… vengo de Instagram»  -> saludo y pide el nombre completo   (interes = la red, tal cual)
    nombre completo         -> pide de dónde es                   (nombre)
    ciudad / distrito       -> enlace al grupo                    (ciudad)

El paso se deduce del último mensaje que salió (como `PEDIR_NOMBRE` de la inscripción): si el
equipo escribe en medio, el recorrido se suelta y sigue lo de siempre. Determinista: no gasta
modelo y lo que se le dice a la persona sale siempre igual.
"""

import re

from renaser_conversacion.agentes.validadores import PATRONES, REFERENTE_AMBIGUO
from renaser_conversacion.dominio.modelos import DatoCaptado, Propuesta

MODELO = "captacion-redes-v1"
RED = re.compile(r"\b(instagram|insta|facebook|fb|tik\s?tok)\b", re.IGNORECASE)
NOMBRES_RED = {"instagram": "Instagram", "insta": "Instagram", "facebook": "Facebook", "fb": "Facebook"}

SALUDO = (
    "¡Hola! 😊 Qué alegría que nos escribas desde {red}. Te damos la bienvenida a RENASER.\n\n"
    "Para registrarte, ¿me compartes tu nombre completo?"
)
# Marcas fijas al final de cada pregunta: con ellas se sabe en qué paso va la persona.
PIDE_NOMBRE = "¿me compartes tu nombre completo?"
PIDE_NOMBRE_OTRA_VEZ = "¿Me escribes tu nombre y apellido? Por ejemplo: Natalia Pérez."
PIDE_CIUDAD = "¿De dónde nos escribes? Cuéntame tu ciudad o distrito."
PIDE_CIUDAD_OTRA_VEZ = "¿Me dices solo el nombre de tu ciudad o distrito? Por ejemplo: Arequipa."
GRUPO = (
    "¡Listo{nombre}! 🙌 Ya tenemos tus datos.\n\n"
    "Te invito a nuestro grupo de WhatsApp, ahí compartimos los próximos eventos y novedades:\n{enlace}"
)
SIN_GRUPO = "¡Listo{nombre}! 🙌 Ya tenemos tus datos. En breve el equipo te comparte el enlace del grupo."
OTRA_VEZ_GRUPO = (
    "¡Hola de nuevo! 😊 Ya tenemos tus datos. Este es el enlace de nuestro grupo de WhatsApp:\n{enlace}"
)
# Lo que dicen todos los mensajes de cierre: quien lo recibió ya completó el recorrido.
YA_REGISTRADO = "Ya tenemos tus datos."
# Palabras que no son un nombre aunque lleguen solas cuando se pide («hola», «buenas tardes»).
NO_NOMBRES = frozenset(
    "hola holaa ola buenas buenos buen dia dias día días tarde tardes noche noches ok okay oki si sí no "
    "gracias listo bien hi hello saludos info información informacion".split()
)
GRACIAS = re.compile(r"^¡Gracias, (.+?)! ")

NOMBRE = re.compile(r"^[^\W\d_]+(?:[ '-][^\W\d_]+){0,5}$")
PREFIJO_NOMBRE = re.compile(r"^(?:hola[,!. ]*)?(?:me llamo|mi nombre es|soy)\s+", re.IGNORECASE)
CIUDAD = re.compile(r"^[^\W\d_]+(?:[ '\-,.]+[^\W\d_]+){0,7}\.?$")
PREFIJO_CIUDAD = re.compile(
    r"^(?:soy de|vivo en|estoy en|(?:te |les )?escribo desde|desde|de)\s+", re.IGNORECASE
)


def _red(texto: str) -> str | None:
    m = RED.search(texto)
    return m.group(1) if m else None


def _ultimo_saliente(turno: dict) -> str:
    salientes = [m for m in turno["historial"] if m["direccion"] == "SALIENTE"]
    return (salientes[-1]["texto"] or "") if salientes else ""


def _texto(turno: dict) -> dict | None:
    """La última entrada de texto; un botón u otro tipo no es de este recorrido."""
    textos = [e for e in turno["entradas"] if e["tipo"] == "text" and (e["texto"] or "").strip()]
    return textos[-1] if textos else None


def _nombre(texto: str, permitir_uno: bool) -> str | None:
    match = PATRONES["nombre"].fullmatch(texto)
    valor = (match.group(1) if match else PREFIJO_NOMBRE.sub("", texto)).strip(" .!")
    if (
        valor
        and len(valor) <= 80
        and NOMBRE.fullmatch(valor)
        and (permitir_uno or len(valor.split()) >= 2)
        and " y " not in f" {valor.lower()} "
        and not REFERENTE_AMBIGUO.search(valor)
        and not any(p in NO_NOMBRES for p in valor.lower().split())
    ):
        return valor
    return None


def _ciudad(texto: str) -> str | None:
    valor = PREFIJO_CIUDAD.sub("", texto.strip()).strip(" .!")
    if valor and len(valor) <= 80 and CIUDAD.fullmatch(valor) and " y " not in f" {valor.lower()} ":
        return valor
    return None


def _nombre_captado(turno: dict) -> str:
    """El nombre con el que se le agradeció en este recorrido; vacío si no se encuentra."""
    for m in reversed(turno["historial"]):
        if m["direccion"] == "SALIENTE" and (match := GRACIAS.match(m["texto"] or "")):
            return match.group(1)
    return ""


def atender(turno: dict, enlace_grupo: str) -> Propuesta | None:
    entrada = _texto(turno)
    if entrada is None:
        return None
    texto = entrada["texto"].strip()
    anterior = _ultimo_saliente(turno)

    if anterior.endswith((PIDE_NOMBRE, PIDE_NOMBRE_OTRA_VEZ)):
        # A la segunda se acepta un solo nombre: mejor eso que preguntar en bucle.
        nombre = _nombre(texto, permitir_uno=anterior.endswith(PIDE_NOMBRE_OTRA_VEZ))
        if not nombre:
            if anterior.endswith(PIDE_NOMBRE_OTRA_VEZ):
                return None
            return Propuesta(respuesta=PIDE_NOMBRE_OTRA_VEZ, motivo="captacion_repite_nombre")
        primero = nombre.split()[0]
        return Propuesta(
            respuesta=f"¡Gracias, {primero}! {PIDE_CIUDAD}",
            datos=[DatoCaptado(campo="nombre", valor=nombre, evidencia=entrada["texto"])],
            motivo="captacion_pide_ciudad",
        )

    if anterior.endswith((PIDE_CIUDAD, PIDE_CIUDAD_OTRA_VEZ)):
        ciudad = _ciudad(texto)
        if not ciudad:
            if anterior.endswith(PIDE_CIUDAD_OTRA_VEZ):
                return None
            return Propuesta(respuesta=PIDE_CIUDAD_OTRA_VEZ, motivo="captacion_repite_ciudad")
        nombre = _nombre_captado(turno)
        nombre = f", {nombre}" if nombre else ""
        datos = [DatoCaptado(campo="ciudad", valor=ciudad, evidencia=entrada["texto"])]
        if not enlace_grupo:
            # Sin enlace configurado no se inventa uno: el equipo lo manda a mano.
            return Propuesta(
                respuesta=SIN_GRUPO.format(nombre=nombre),
                datos=datos,
                derivar=True,
                motivo="captacion_sin_enlace_grupo",
            )
        return Propuesta(
            respuesta=GRUPO.format(nombre=nombre, enlace=enlace_grupo),
            datos=datos,
            motivo="captacion_envia_grupo",
        )

    # La red puede venir en cualquiera de los mensajes del turno («vengo de Instagram» + «hola»).
    con_red = [e for e in turno["entradas"] if e["tipo"] == "text" and _red(e["texto"] or "")]
    if not con_red:
        return None
    if any(m["direccion"] == "SALIENTE" and YA_REGISTRADO in (m["texto"] or "") for m in turno["historial"]):
        # Ya completó el recorrido: no se le vuelven a pedir los datos.
        if not enlace_grupo:
            return None
        return Propuesta(
            respuesta=OTRA_VEZ_GRUPO.format(enlace=enlace_grupo), motivo="captacion_reenvia_grupo"
        )
    red = _red(con_red[-1]["texto"])
    nombre_red = NOMBRES_RED.get(red.lower(), "TikTok")
    return Propuesta(
        respuesta=SALUDO.format(red=nombre_red),
        datos=[DatoCaptado(campo="interes", valor=red, evidencia=con_red[-1]["texto"])],
        motivo="captacion_saludo",
    )
