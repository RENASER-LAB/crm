"""Las respuestas del bot por acción, y el menú de bienvenida.

El modelo ENTIENDE qué quiere la persona, con cualquier forma de decirlo, y elige una acción
(`Propuesta.accion`); aquí está el texto fijo de cada una (`por_accion`). Así no hay una regla por
frase: cien maneras de pedir una persona son una sola acción, PERSONA.

    SALUDO     -> bienvenida con tres botones (📅 Próximos eventos · 📝 Inscribirme · 🙋 Una persona)
    EVENTOS    -> los eventos que publica el CRM; sin eventos, la captación (nombre → ciudad → grupo)
    INSCRIBIR  -> la inscripción del CRM (dominio/operaciones) si hay eventos abiertos; si no, la captación
    TERCERO    -> que la otra persona escriba desde su número
    PERSONA    -> pasa al equipo
    RECLAMO    -> disculpas y pasa al equipo
    CORTESIA   -> «con gusto» y el menú
    BAJA       -> cómo darse de baja (la baja escrita tal cual la registra el ingreso)
    OTRO + datos -> agradece, anota los datos y ofrece el menú

Lo único determinista sin modelo es la interfaz: un saludo simple (para no gastar una llamada) y la
respuesta a los botones o a 1, 2 y 3 justo después del menú.
"""

import re

from renaser_conversacion.agentes.validadores import NOMBRE_EN_FRASE
from renaser_conversacion.dominio import captacion
from renaser_conversacion.dominio.contratos import Boton, ContenidoInteractivo
from renaser_conversacion.dominio.modelos import DatoCaptado, Propuesta
from renaser_conversacion.dominio.operaciones import (
    SIN_INSCRIPCION,
    PropuestaInteractiva,
    _inscribible,
    opcion_elegida,
    proxima_fecha,
)

MODELO = "menu-v1"
# Marca fija al final del menú: con ella se sabe que la persona está respondiendo a las opciones.
MARCA = "Elige una opción o escríbeme tu consulta."
BIENVENIDA = "¡Hola! 👋 Soy el asistente de RENASER. ¿En qué te ayudo?\n\n" + MARCA
SALUDO_CON_NOMBRE = "¡Hola, {nombre}! 👋 Soy el asistente de RENASER. ¿En qué te ayudo?\n\n" + MARCA
# Spec 038 (FR-22): con nombre de asistente y sin bienvenida propia, el número se presenta con ese nombre. La
# variable se resuelve al despachar, con el nombre vigente. Sin nombre se conservan los textos de arriba.
BIENVENIDA_CON_ASISTENTE = "¡Hola! 👋 Soy {asistente}. ¿En qué te ayudo?\n\n" + MARCA
SALUDO_CON_NOMBRE_Y_ASISTENTE = "¡Hola, {nombre}! 👋 Soy {{asistente}}. ¿En qué te ayudo?\n\n" + MARCA
# WhatsApp corta los títulos a 20 caracteres (los emojis cuentan doble).
BOTONES = [
    Boton(id="menu:eventos", title="📅 Próximos eventos"),
    Boton(id="menu:inscribir", title="📝 Inscribirme"),
    Boton(id="menu:persona", title="🙋 Una persona"),
]
EVENTOS = "📅 Estos son nuestros próximos eventos:\n\n{lista}\n\n¿Te inscribo? " + MARCA
# Termina en la pregunta de la captación: el siguiente mensaje sigue ese recorrido.
SIN_EVENTOS = (
    "Estamos preparando las próximas fechas 📅. Déjame tus datos y te avisamos apenas abramos "
    "inscripciones.\n\nPara registrarte, " + captacion.PIDE_NOMBRE
)
# Sin inscripción abierta y con el nombre ya dicho («…, mi nombre es Kelin Merma»): no se le vuelve a
# pedir. Empieza como el agradecimiento de la captación y termina en su pregunta por la ciudad, así el
# siguiente mensaje cierra con el grupo de su ciudad.
SIN_INSCRIPCION_CON_NOMBRE = (
    "¡Gracias, {nombre}! Por ahora no tenemos inscripción abierta por aquí; te avisamos primero "
    "apenas abramos.\n\n" + captacion.PIDE_CIUDAD
)
PERSONA = "¡Claro! 🙋 Ya le aviso al equipo: una persona te escribe por aquí lo antes posible."
RECLAMO = (
    "Lamento la molestia 🙏. Le paso tu caso al equipo para que lo revise; una persona te escribe "
    "por aquí lo antes posible."
)
TERCERO = (
    "Para inscribir a otra persona, pídele que nos escriba desde su propio WhatsApp 🙏: así la "
    "inscripción y su entrada quedan a su nombre.\n\n" + MARCA
)
CORTESIA = "¡Con gusto! 😊 Si necesitas algo más, aquí estoy.\n\n" + MARCA
BAJA = (
    "Si quieres dejar de recibir mensajes nuestros, escribe la palabra BAJA y no te volvemos a escribir 🙏."
)
DATOS = "¡Gracias{nombre}! Ya anoté tus datos 🙌. ¿En qué te ayudo?\n\n" + MARCA
# Lo que el modelo no puede confirmar (o no entendió): el bot no se calla ni pasa solo a una persona;
# ofrece el menú y que la persona elija hablar con alguien.
NO_LO_SE = (
    "Te leo 🙏. Eso no lo puedo resolver por aquí, pero puedo ayudarte con esto. Si prefieres, toca "
    "«🙋 Una persona» y alguien del equipo te escribe.\n\n" + MARCA
)

# Saludo simple sin modelo: solo palabras de saludo («hola», «buenas tardes», «info»…).
DISPARA = frozenset(
    "hola holaa holaaa holi ola buenas buenos buen saludos hi hello info informacion información menu "
    "menú ayuda inicio".split()
)
ACOMPANA = frozenset(
    """dia día dias días tarde tardes noche noches que qué tal como cómo estas estás esta está quiero
    quisiera necesito deseo me das dan mas más por favor porfa""".split()
)
PALABRA = re.compile(r"[^\W\d_]+")
NUMEROS = {
    "eventos": re.compile(r"^(?:1|1️⃣)\W*$"),
    "inscribir": re.compile(r"^(?:2|2️⃣)\W*$"),
    "persona": re.compile(r"^(?:3|3️⃣)\W*$"),
}


def es_saludo(texto: str) -> bool:
    palabras = [p.lower() for p in PALABRA.findall(texto)]
    return (
        0 < len(texto.strip()) <= 60
        and any(p in DISPARA for p in palabras)
        and all(p in DISPARA or p in ACOMPANA for p in palabras)
    )


def _con_menu(cuerpo: str, motivo: str, datos: list[DatoCaptado] | tuple = ()) -> PropuestaInteractiva:
    return PropuestaInteractiva(
        respuesta=cuerpo,
        contenido=ContenidoInteractivo(type="interactive", body=cuerpo, buttons=BOTONES),
        datos=list(datos),
        motivo=motivo[:500],
    )


def bienvenida_propia(turno: dict | None) -> str | None:
    """La bienvenida que el dueño del número escribió en la consola (spec 025), con la marca del menú al
    final; None si no escribió ninguna y se usa la de siempre."""
    texto = ((turno or {}).get("cuenta_bienvenida") or "").strip()
    return f"{texto}\n\n{MARCA}" if texto else None


def _con_asistente(turno: dict | None) -> bool:
    return bool(((turno or {}).get("cuenta_asistente_nombre") or "").strip())


def bienvenida_por_defecto(turno: dict | None = None, nombre: str | None = None) -> str:
    """La bienvenida cuando el número no escribió la suya: con el nombre de su asistente si lo tiene (FR-22),
    y la de siempre si no. La bienvenida propia nunca pasa por aquí: manda sobre todas. Sin `nombre`, el que
    ya se le conoce (`turno["nombre_conocido"]`): a quien ya dio sus datos no se le saluda como a un
    desconocido."""
    conocido = (turno or {}).get("nombre_conocido")
    nombre = nombre or (captacion._de_cortesia(conocido) if conocido else None)
    if _con_asistente(turno):
        return SALUDO_CON_NOMBRE_Y_ASISTENTE.format(nombre=nombre) if nombre else BIENVENIDA_CON_ASISTENTE
    return SALUDO_CON_NOMBRE.format(nombre=nombre) if nombre else BIENVENIDA


def bienvenida(turno: dict | None = None) -> PropuestaInteractiva:
    return _con_menu(bienvenida_propia(turno) or bienvenida_por_defecto(turno), "menu_bienvenida")


def no_lo_se(motivo: str = "") -> PropuestaInteractiva:
    return _con_menu(NO_LO_SE, "menu_no_lo_se: " + motivo if motivo else "menu_no_lo_se")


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
    return _con_menu(cuerpo, f"menu_medio_{tipo}: {motivo}")


def _opcion(turno: dict, anterior: str) -> str | None:
    """Un botón del menú, o 1, 2 o 3 justo después de él."""
    entrada = turno["entradas"][-1]
    boton = opcion_elegida(entrada.get("contenido") or {})
    if boton.startswith("menu:"):
        return boton.split(":", 1)[1].removeprefix("otros_")  # «Ver otros eventos» de la lista de recorridos
    if MARCA not in anterior or entrada.get("tipo") != "text":
        return None
    texto = (entrada.get("texto") or "").strip()
    return next((nombre for nombre, patron in NUMEROS.items() if patron.match(texto)), None)


def _eventos(turno: dict) -> list[dict]:
    """Los eventos publicados, el más próximo primero."""
    eventos = [p for p in turno["publicaciones"] if (p["contenido"] or {}).get("type") == "EVENTO"]
    return sorted(eventos, key=lambda p: proxima_fecha(p["contenido"].get("facts") or {}))


def _eventos_o_captacion(turno: dict, motivo: str, datos=()) -> Propuesta:
    eventos = _eventos(turno)
    if not eventos:
        return Propuesta(respuesta=SIN_EVENTOS, datos=list(datos), motivo=motivo + "_sin_eventos")
    lista = "\n\n".join("• " + e["contenido"]["respuesta"] for e in eventos[:5])
    cuerpo = EVENTOS.format(lista=lista)
    if len(cuerpo) > 1024:
        cuerpo = EVENTOS.format(lista=lista[: 1024 - len(EVENTOS) - 10].rstrip() + "…")
    propuesta = _con_menu(cuerpo, motivo, datos)
    return propuesta.model_copy(update={"fuentes": [str(e["id"]) for e in eventos[:5]]})


def _inscribir(turno: dict, con_inscripcion: bool, motivo: str, datos=()) -> Propuesta | None:
    """None con eventos de inscripción abierta: marca la intención y la atiende operaciones."""
    if con_inscripcion and any(_inscribible(p["contenido"]) for p in turno["publicaciones"]):
        turno["intencion"] = "inscribir"
        return None
    datos = list(datos)
    if not any(d.campo == "nombre" for d in datos):
        datos += _nombre_en_frase(turno)
    nombre = next((captacion._de_cortesia(d.valor) for d in datos if d.campo == "nombre"), "")
    respuesta = SIN_INSCRIPCION_CON_NOMBRE.format(nombre=nombre) if nombre else SIN_INSCRIPCION
    return Propuesta(respuesta=respuesta, datos=datos, motivo=motivo)


def _nombre_en_frase(turno: dict) -> list[DatoCaptado]:
    """El nombre dicho dentro de una frase del turno («…, mi nombre es Kelin Merma.»), si lo hay."""
    for entrada in reversed(captacion._textos(turno)):
        if (m := NOMBRE_EN_FRASE.search(entrada["texto"])) and captacion._nombre(m.group(1), False):
            return [DatoCaptado(campo="nombre", valor=m.group(1), evidencia=entrada["texto"])]
    return []


def atender(turno: dict, con_inscripcion: bool) -> Propuesta | None:
    """La interfaz sin modelo: los botones del menú (o 1, 2, 3) y el saludo simple."""
    opcion = _opcion(turno, captacion._ultimo_saliente(turno))
    if opcion == "persona":
        return Propuesta(respuesta=PERSONA, derivar=True, motivo="menu_pide_persona")
    if opcion == "eventos":
        return _eventos_o_captacion(turno, "menu_eventos")
    if opcion == "inscribir":
        return _inscribir(turno, con_inscripcion, "menu_sin_inscripcion")
    entrada = turno["entradas"][-1]
    if entrada.get("tipo") == "text" and es_saludo(entrada.get("texto") or ""):
        return bienvenida(turno)
    return None


def por_accion(propuesta: Propuesta, turno: dict, con_inscripcion: bool) -> Propuesta | None:
    """El texto fijo de la acción que eligió el modelo, con los datos que captó. None: se queda la
    propuesta del modelo (texto aprobado o respaldo) o, si `turno["intencion"]`, la atiende operaciones."""
    accion, datos = propuesta.accion, propuesta.datos
    nombre = next((captacion._de_cortesia(d.valor) for d in datos if d.campo == "nombre"), "")
    motivo = f"accion_{accion.lower()}"
    if accion == "SALUDO":
        propia = bienvenida_propia(turno)
        cuerpo = propia or bienvenida_por_defecto(turno, nombre)
        return _con_menu(cuerpo, motivo, datos)
    if accion == "EVENTOS":
        return _eventos_o_captacion(turno, motivo, datos)
    if accion == "INSCRIBIR":
        return _inscribir(turno, con_inscripcion, motivo, datos)
    if accion == "TERCERO":
        return _con_menu(TERCERO, motivo, datos)
    if accion == "PERSONA":
        return Propuesta(respuesta=PERSONA, derivar=True, datos=datos, motivo=motivo)
    if accion == "RECLAMO":
        return Propuesta(respuesta=RECLAMO, derivar=True, datos=datos, motivo=motivo)
    if accion == "CORTESIA":
        hubo_antes = any(m["direccion"] == "SALIENTE" for m in turno["historial"])
        return _con_menu(
            CORTESIA if hubo_antes else (bienvenida_propia(turno) or bienvenida_por_defecto(turno)),
            motivo,
            datos,
        )
    if accion == "BAJA":
        return Propuesta(respuesta=BAJA, datos=datos, motivo=motivo)
    if accion == "OTRO" and datos:
        return _con_menu(DATOS.format(nombre=f", {nombre}" if nombre else ""), "accion_datos", datos)
    return None
