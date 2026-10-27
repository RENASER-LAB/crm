"""Captación desde redes: quien escribe por una publicación de Facebook, Instagram o TikTok.

El botón de cada publicación abre WhatsApp con un texto como «Hola, soy Natalia y vengo de
Instagram». Esa persona todavía no tiene evento: se la saluda, se le piden nombre completo y de
dónde es, y se la invita al grupo de WhatsApp.

    «… vengo de Instagram»  -> saludo y pide el nombre completo   (interes = la red, tal cual)
    nombre completo         -> pide de dónde es                   (nombre)
    ciudad / distrito       -> enlace al grupo                    (ciudad)
    pregunta (precio, fecha…) en cualquier paso -> «está en el grupo»

El paso se deduce del último mensaje que salió (como `PEDIR_NOMBRE` de la inscripción): si el
equipo escribe en medio, el recorrido se suelta y sigue lo de siempre. Determinista: no gasta
modelo y lo que se le dice a la persona sale siempre igual.
"""

import re

from renaser_conversacion.agentes.validadores import (
    PATRONES,
    REFERENTE_AMBIGUO,
    limpiar_nombre,
    parece_nombre,
)
from renaser_conversacion.dominio import grupos
from renaser_conversacion.dominio.modelos import DatoCaptado, Propuesta

MODELO = "captacion-redes-v1"
# Incluye las formas cortas y los errores de tipeo frecuentes («face», «instagran», «tictoc»).
RED = re.compile(
    r"\b(instagr[ae][mn]|intagram|insta|ig|facebook|face|fb|tik\s?to[kc]|tic\s?to[kc])\b", re.IGNORECASE
)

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
GRACIAS = re.compile(r"^¡Gracias, (.+?)! ")

# Preguntas sobre el evento (precio, fecha, lugar…): la respuesta está en el grupo.
PREGUNTA = re.compile(
    r"[?¿]|\b(?:cu[aá]nto|costo|precio|cuesta|vale|pago|pagar|gratis|fecha|cu[aá]ndo|hora|horario|"
    r"d[oó]nde|lugar|ubicaci[oó]n|direcci[oó]n|requisitos|incluye|virtual|presencial|informaci[oó]n|info)\b",
    re.IGNORECASE,
)
EN_EL_GRUPO = (
    "¡Buena pregunta! 😊 Esa información la compartimos en nuestro grupo de WhatsApp; "
    "te paso el enlace apenas completemos tus datos.\n\n"
)
RESPUESTA_EN_GRUPO = "😊 Esa información la compartimos en nuestro grupo de WhatsApp:\n{enlace}"
CORTESIA = re.compile(
    r"^(?:ok[a-z]*|ya|listo|dale|perfecto|genial|bien|gracias|muchas gracias|mil gracias|de nada|chao|bye|"
    r"[\W_]+)[\s!.,]*(?:gracias)?[\s!.,\W]*$",
    re.IGNORECASE,
)
DESPEDIDA = "¡Con gusto! 🙌 Nos vemos en el grupo."
# Quien pide a una persona no sigue en el recorrido: pasa al equipo.
PIDE_PERSONA = re.compile(r"\b(?:persona|humano|asesor[a]?|alguien|operador[a]?|agente)\b", re.IGNORECASE)

# Palabras que no forman parte de un nombre ni de un lugar: saludos, respuestas sueltas y las
# que delatan una frase («quiero pedir una pizza», «eres un bot», «en mi casa»).
NO_DATOS = frozenset(
    """hola holaa ola buenas buenos buen dia dias día días tarde tardes noche noches ok okay oki si sí no
    ya gracias listo bien hi hello saludos info información informacion quiero quisiera queria quería
    necesito puedo tengo eres es soy estoy un una uno el lo los le les mi mis tu tus que qué como cómo
    para por favor con sin bot pedir dar hablar nombre ciudad casa aquí aqui acá aca allá nomás nomas
    nada nose sé se cual cuál ninguno ninguna prefiero gusta""".split()
)

NOMBRE = re.compile(r"^[^\W\d_]+(?:[ '-][^\W\d_]+){0,7}$")
PREFIJO_NOMBRE = re.compile(
    r"^(?:(?:hola|holaa|buenas(?: tardes| noches)?|buenos d[ií]as)[,!. ]*)?"
    r"(?:me llamo|mi nombre es|soy)[\s,:]+",
    re.IGNORECASE,
)
CIUDAD = re.compile(r"^[^\W\d_]+(?:[ '\-,.]+[^\W\d_]+){0,7}\.?$")
PREFIJO_CIUDAD = re.compile(
    r"^(?:soy de|vivo en|estoy en|(?:te |les )?escribo desde|desde|de)\s+", re.IGNORECASE
)


def _red(texto: str) -> str | None:
    m = RED.search(texto)
    return m.group(1) if m else None


def _nombre_red(red: str) -> str:
    red = red.lower()
    if red.startswith(("insta", "intagram", "ig")):
        return "Instagram"
    if red.startswith(("face", "fb")):
        return "Facebook"
    return "TikTok"


def _ultimo_saliente(turno: dict) -> str:
    salientes = [m for m in turno["historial"] if m["direccion"] == "SALIENTE"]
    return (salientes[-1]["texto"] or "") if salientes else ""


def _textos(turno: dict) -> list[dict]:
    """Las entradas de texto del turno; un botón u otro tipo no es de este recorrido."""
    return [e for e in turno["entradas"] if e["tipo"] == "text" and (e["texto"] or "").strip()]


# «Buenos Aires», «Buenavista»: en un lugar, «buenos» no es un saludo.
NO_LUGARES = NO_DATOS - {"buenos", "buen", "buenas", "dia", "día", "san"}


def _sin_palabras_vacias(valor: str, vacias: frozenset = NO_DATOS) -> bool:
    return not any(p.strip(",.'-") in vacias for p in valor.lower().split())


def _nombre(texto: str, permitir_uno: bool) -> str | None:
    texto = texto.strip()
    match = PATRONES["nombre"].fullmatch(texto)
    valor = limpiar_nombre(match.group(1) if match else PREFIJO_NOMBRE.sub("", texto))
    if (
        valor
        and len(valor) <= 80
        and NOMBRE.fullmatch(valor)
        and parece_nombre(valor)
        and (permitir_uno or len(valor.split()) >= 2)
        and " y " not in f" {valor.lower()} "
        and not REFERENTE_AMBIGUO.search(valor)
        and _sin_palabras_vacias(valor)
    ):
        return valor
    return None


def _ciudad(texto: str) -> str | None:
    valor = PREFIJO_CIUDAD.sub("", texto.strip()).strip(" .!")
    if (
        valor
        and len(valor) <= 80
        and CIUDAD.fullmatch(valor)
        and " y " not in f" {valor.lower()} "
        and _sin_palabras_vacias(valor, NO_LUGARES)
    ):
        return valor
    return None


def _nombre_y_ciudad(textos: list[dict]) -> tuple[DatoCaptado, DatoCaptado] | None:
    """«Ana Ruiz, Lima» en un mensaje, o «Ana Ruiz» y «Lima» seguidos en el mismo turno."""
    ultimo = textos[-1]["texto"].strip()
    if "," in ultimo:
        parte_nombre, parte_ciudad = ultimo.split(",", 1)
        nombre, ciudad = _nombre(parte_nombre, False), _ciudad(parte_ciudad)
        if nombre and ciudad:
            return (
                DatoCaptado(campo="nombre", valor=nombre, evidencia=textos[-1]["texto"]),
                DatoCaptado(campo="ciudad", valor=ciudad, evidencia=textos[-1]["texto"]),
            )
    if len(textos) >= 2:
        nombre, ciudad = _nombre(textos[-2]["texto"], True), _ciudad(ultimo)
        if nombre and ciudad:
            return (
                DatoCaptado(campo="nombre", valor=nombre, evidencia=textos[-2]["texto"]),
                DatoCaptado(campo="ciudad", valor=ciudad, evidencia=textos[-1]["texto"]),
            )
    return None


def _de_cortesia(nombre: str) -> str:
    """Para dirigirse a la persona: «JUAN» o «ana» se escriben «Juan» y «Ana»."""
    return nombre.split()[0].title() if nombre else ""


def _nombre_captado(turno: dict) -> str:
    """El nombre con el que se le agradeció en este recorrido; vacío si no se encuentra."""
    for m in reversed(turno["historial"]):
        if m["direccion"] == "SALIENTE" and (match := GRACIAS.match(m["texto"] or "")):
            return match.group(1)
    return ""


def _selector(enlace_grupo):
    """El que elige el grupo: el de grupos por zona (spec 013) o, si solo llega un enlace, ese único
    enlace."""
    return grupos.SelectorFijo(enlace_grupo) if isinstance(enlace_grupo, str) else enlace_grupo


def _enlace_actual(selector):
    """El grupo de la ciudad que la persona ya dio, si hay enlace; None si no (sin preguntar de nuevo)."""
    eleccion = selector.elegir(sin_conflicto=True)
    return eleccion if eleccion.tipo == "ENLACE" else None


def _cierre(nombre: str, datos: list[DatoCaptado], selector, ciudad: str | None = None) -> Propuesta:
    """Cierra la captación con el grupo de la ciudad que acaba de dar (spec 013): el de su ciudad, el
    de fuera del
    Perú, el de la campaña o el general. Sin ningún enlace no se inventa uno."""
    nombre = f", {nombre}" if nombre else ""
    eleccion = selector.elegir(ciudad, sin_conflicto=True)
    enlace_grupo = eleccion.enlace if eleccion.tipo == "ENLACE" else ""
    if not enlace_grupo:
        # Sin enlace configurado no se inventa uno: el equipo lo manda a mano. La conversación sigue
        # con el bot (no pasa a una persona): si la persona escribe algo más, se le responde.
        return Propuesta(
            respuesta=SIN_GRUPO.format(nombre=nombre),
            datos=datos,
            motivo="captacion_sin_enlace_grupo",
        )
    return Propuesta(
        respuesta=GRUPO.format(nombre=nombre, enlace=enlace_grupo),
        datos=datos,
        motivo="captacion_envia_grupo",
        efecto_grupo=eleccion.efecto(),
    )


def dato_acreditable(campo: str, valor: str, texto: str) -> bool:
    """Lo que captó este flujo se acredita contra el propio mensaje antes de ir al CRM: la red que
    nombró la persona, o el nombre y la ciudad tal como los escribió (sin terceros ni referencias)."""
    if campo == "interes":
        red = _red(texto)
        return red is not None and valor in (red, _nombre_red(red))
    if campo in ("nombre", "ciudad"):
        limpio = valor.strip()
        return (
            0 < len(limpio) <= 256
            and limpio.lower() in texto.lower()
            and not REFERENTE_AMBIGUO.search(limpio)
        )
    return False


def atender(turno: dict, enlace_grupo) -> Propuesta | None:
    """`enlace_grupo`: el enlace general (texto) o el selector de grupos del turno (`dominio/grupos.py`)."""
    selector = _selector(enlace_grupo)
    textos = _textos(turno)
    if not textos:
        return None
    entrada = textos[-1]
    texto = entrada["texto"].strip()
    anterior = _ultimo_saliente(turno)
    en_nombre = anterior.endswith((PIDE_NOMBRE, PIDE_NOMBRE_OTRA_VEZ))
    en_ciudad = anterior.endswith((PIDE_CIUDAD, PIDE_CIUDAD_OTRA_VEZ))

    if (en_nombre or en_ciudad) and PIDE_PERSONA.search(texto):
        return None
    if (en_nombre or en_ciudad) and PREGUNTA.search(texto):
        # Pregunta a mitad del registro: se le dice dónde está la respuesta y se repite el paso.
        paso = PIDE_NOMBRE_OTRA_VEZ if en_nombre else PIDE_CIUDAD
        return Propuesta(respuesta=EN_EL_GRUPO + paso, motivo="captacion_pregunta_en_registro")

    if en_nombre:
        if juntos := _nombre_y_ciudad(textos):
            return _cierre(_de_cortesia(juntos[0].valor), list(juntos), selector, juntos[1].valor)
        # A la segunda se acepta un solo nombre: mejor eso que preguntar en bucle.
        nombre = _nombre(texto, permitir_uno=anterior.endswith(PIDE_NOMBRE_OTRA_VEZ))
        if not nombre:
            if anterior.endswith(PIDE_NOMBRE_OTRA_VEZ):
                return None
            return Propuesta(respuesta=PIDE_NOMBRE_OTRA_VEZ, motivo="captacion_repite_nombre")
        if selector.ciudad_conocida:
            # Spec 013: ya sabemos de dónde es (su ficha o una conversación anterior): no se le vuelve
            # a preguntar.
            dato = DatoCaptado(campo="nombre", valor=nombre, evidencia=entrada["texto"])
            return _cierre(_de_cortesia(nombre), [dato], selector, None)
        return Propuesta(
            respuesta=f"¡Gracias, {_de_cortesia(nombre)}! {PIDE_CIUDAD}",
            datos=[DatoCaptado(campo="nombre", valor=nombre, evidencia=entrada["texto"])],
            motivo="captacion_pide_ciudad",
        )

    if en_ciudad:
        ciudad = _ciudad(texto)
        if not ciudad:
            if anterior.endswith(PIDE_CIUDAD_OTRA_VEZ):
                return None
            return Propuesta(respuesta=PIDE_CIUDAD_OTRA_VEZ, motivo="captacion_repite_ciudad")
        datos = [DatoCaptado(campo="ciudad", valor=ciudad, evidencia=entrada["texto"])]
        return _cierre(_nombre_captado(turno), datos, selector, ciudad)

    terminado = any(
        m["direccion"] == "SALIENTE" and YA_REGISTRADO in (m["texto"] or "") for m in turno["historial"]
    )
    actual = _enlace_actual(selector) if terminado else None
    if terminado and actual and not _red(texto):
        # Ya tiene el enlace: preguntas al grupo, un «gracias» se despide; lo demás, al equipo.
        if PREGUNTA.search(texto):
            return Propuesta(
                respuesta=RESPUESTA_EN_GRUPO.format(enlace=actual.enlace),
                motivo="captacion_pregunta",
                efecto_grupo=actual.efecto(),
            )
        if CORTESIA.fullmatch(texto):
            return Propuesta(respuesta=DESPEDIDA, motivo="captacion_despedida")
        return None

    # La red puede venir en cualquiera de los mensajes del turno («vengo de Instagram» + «hola»).
    con_red = [e for e in textos if _red(e["texto"])]
    if not con_red:
        return None
    if terminado:
        # Ya completó el recorrido: no se le vuelven a pedir los datos.
        if not actual:
            return None
        if selector.ya_enviado(actual):
            # Spec 013: el mismo enlace no se reenvía sin que lo pida.
            return grupos.ya_lo_tiene(actual)
        return Propuesta(
            respuesta=OTRA_VEZ_GRUPO.format(enlace=actual.enlace),
            motivo="captacion_reenvia_grupo",
            efecto_grupo=actual.efecto(),
        )
    red = _red(con_red[-1]["texto"])
    return Propuesta(
        respuesta=SALUDO.format(red=_nombre_red(red)),
        datos=[DatoCaptado(campo="interes", valor=red, evidencia=con_red[-1]["texto"])],
        motivo="captacion_saludo",
    )
