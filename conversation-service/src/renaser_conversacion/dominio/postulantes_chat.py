"""Lo que lee y escribe el chat de postulantes (spec 014): la lista «Ver opciones», los textos fijos,
la detección del texto de salida y de vuelta, el respaldo sin IA y las respuestas que el código compone
con los hechos de EX (ficha, etapa, plazos y resultado).

El código pone el texto; la IA solo elige la acción y los temas. Nada de aquí inventa una condición, una
fecha o un resultado: un dato ausente se dice tal cual («aún no está publicado») y un resultado solo
sale si EX lo confirmó. Los mensajes respetan los límites de WhatsApp: cuerpo de 1024 caracteres con
lista o botones, hasta 10 filas (título ≤ 24, descripción ≤ 72) y hasta 3 botones (≤ 20).
"""

import re
import unicodedata
from dataclasses import dataclass, field
from datetime import datetime, timedelta, timezone

from renaser_conversacion.dominio import menu
from renaser_conversacion.dominio.contrato_ex import Accion, ContextoEX, ListadoEX, NovedadEX, Resumen
from renaser_conversacion.dominio.contratos import Boton, ContenidoInteractivo, Fila
from renaser_conversacion.dominio.modelos import Propuesta
from renaser_conversacion.dominio.operaciones import PropuestaInteractiva, opcion_elegida

LIMITE = 1024
PREFIJO = "postulante:"
VER_OPCIONES = "Ver opciones"
ELEGIR = "Elige una opción en «Ver opciones» 👇"
# Lima no tiene horario de verano: un desfase fijo evita depender de tzdata en la imagen.
LIMA = timezone(timedelta(hours=-5), "America/Lima")

FILAS = (
    Fila(id="postulante:proceso", title="📋 Mi proceso", description="Cómo va tu postulación"),
    Fila(
        id="postulante:vacante",
        title="💼 Sobre la vacante",
        description="Funciones, requisitos y condiciones",
    ),
    Fila(id="postulante:etapas", title="🧭 Etapas del proceso", description="Qué sigue y qué te toca hacer"),
    Fila(id="postulante:eventos", title="📅 Eventos de RENASER", description="Talleres y eventos próximos"),
    Fila(id="postulante:dudas", title="❓ Dudas del proceso", description="Preguntas frecuentes"),
    Fila(
        id="postulante:persona",
        title="🙋 Hablar con alguien",
        description="Una persona del equipo te escribe",
    ),
    Fila(
        id="postulante:baja", title="🔕 Dejar de recibir", description="Ya no te enviaremos avisos por aquí"
    ),
)
BOTON = {
    "ingresar": Boton(id="postulante:ingresar", title="Ver cómo ingresar"),
    "mas": Boton(id="postulante:mas", title="Ver más"),
    "etapas": Boton(id="postulante:etapas", title="Ver etapas"),
    "proceso": Boton(id="postulante:proceso", title="Mi proceso"),
    "persona": Boton(id="postulante:persona", title="Hablar con alguien"),
}

# ------------------------------------------------------------------ textos fijos

TITULO_NOVEDADES = "*Tu proceso en RENASER* 💼"
SALUDO_BIENVENIDA = "¡Hola, {nombre}! 👋 Ya estamos conectados."
TE_AVISAREMOS = "Te avisaremos por aquí cuando te toque hacer algo."
MAS_NOVEDADES = "Y {n} más: míralas en el portal, en «Mis procesos»."
UNA_MAS = "Y 1 más: mírala en el portal, en «Mis procesos»."
OTRAS_POSTULACIONES = "Tienes más postulaciones: míralas en el portal, en «Mis procesos»."
SIN_EX = (
    "Ahora no podemos consultar tu proceso 😕. Inténtalo en unos minutos o revisa el portal, en "
    "«Mis procesos»."
)
NO_TE_ENTENDI = "No estoy seguro de haberte entendido 🤔. Elige una opción o escríbelo de otra forma."
BAJA = (
    "Para dejar de recibir avisos de tu proceso por aquí, escribe BAJA o elige «🔕 Dejar de recibir» en "
    "«Ver opciones»."
)
CORTESIA = "¡Con gusto! 😊 Si necesitas algo más, escríbeme."
DUDAS = "❓ *Dudas frecuentes*\n\nPuedes preguntarme, por ejemplo:\n{preguntas}\n\nEscríbeme tu duda 👇"
SIN_DUDAS = "Escríbeme tu duda y te ayudo 👇. Si prefieres, elige «🙋 Hablar con alguien» en «Ver opciones»."
ACLARAR = "¿Sobre cuál de tus postulaciones quieres saber?"
VER_POSTULACIONES = "Ver postulaciones"
SIN_ACCESO = "Esa postulación ya no está disponible por aquí."
SIN_V2 = (
    "Por ahora no puedo consultar por aquí los detalles de la vacante ni de sus etapas. Puedes verlos en "
    "el portal, en «Mis procesos», o pedir que te escriba una persona del equipo."
)
SIN_V2_RESULTADO = (
    "Por ahora no puedo confirmar por aquí el resultado de tu postulación. Revisa el portal, en «Mis "
    "procesos», o pide que te escriba una persona del equipo."
)
EX_NO_CONFIRMA = (
    "Ahora no puedo confirmar la información de tu postulación 😕. Inténtalo en unos minutos o revisa el "
    "portal, en «Mis procesos»."
)
SIN_ACCION = "Por ahora no tienes una acción pendiente."
ABRIR_NO_INICIA = "Abrir el enlace no inicia la prueba: empieza solo cuando tú la comiences en el portal."
PIDE_TEMA = "Pregúntame por un tema, como requisitos, horario o beneficios."
SIN_PLAZO_RESPUESTA = (
    "No hay un plazo publicado para la respuesta. Si quieres, puedes consultarlo con el equipo."
)
RECORRIDO_PREVISTO = "Es el recorrido previsto: cada etapa depende del resultado de la anterior."

# ------------------------------------------------------------------ propuestas


def recortar(cuerpo: str, limite: int = LIMITE) -> str:
    """Último resguardo: con los límites del contrato nunca hace falta, pero un cuerpo largo no debe
    tumbar el turno."""
    return cuerpo if len(cuerpo) <= limite else cuerpo[: limite - 1].rstrip() + "…"


def con_lista(cuerpo: str, motivo: str, fuentes=()) -> PropuestaInteractiva:
    cuerpo = recortar(cuerpo)
    contenido = ContenidoInteractivo(
        type="interactive", body=cuerpo, button_text=VER_OPCIONES, rows=list(FILAS)
    )
    return PropuestaInteractiva(
        respuesta=cuerpo, contenido=contenido, motivo=_motivo(motivo), fuentes=list(fuentes)
    )


def con_botones(cuerpo: str, botones: list[str], motivo: str, fuentes=()) -> Propuesta:
    """Hasta 3 botones de respuesta rápida; sin botones, texto."""
    elegidos = list(dict.fromkeys(botones))[:3]
    if not elegidos:
        return texto(cuerpo, motivo, fuentes)
    cuerpo = recortar(cuerpo)
    contenido = ContenidoInteractivo(type="interactive", body=cuerpo, buttons=[BOTON[b] for b in elegidos])
    return PropuestaInteractiva(
        respuesta=cuerpo, contenido=contenido, motivo=_motivo(motivo), fuentes=list(fuentes)
    )


def con_filas(cuerpo: str, filas: list[Fila], boton: str, motivo: str) -> PropuestaInteractiva:
    cuerpo = recortar(cuerpo)
    contenido = ContenidoInteractivo(type="interactive", body=cuerpo, button_text=boton, rows=filas)
    return PropuestaInteractiva(respuesta=cuerpo, contenido=contenido, motivo=_motivo(motivo))


def texto(cuerpo: str, motivo: str, fuentes=()) -> Propuesta:
    return Propuesta(respuesta=cuerpo, motivo=_motivo(motivo), fuentes=list(fuentes))


def _motivo(motivo: str) -> str:
    return motivo if ":" in motivo or motivo in MOTIVOS_EXACTOS else "postulantes:" + motivo


MOTIVOS_EXACTOS = frozenset({"postulante_pide_persona", "ia_no_disponible"})


def persona() -> Propuesta:
    return Propuesta(respuesta=menu.PERSONA, derivar=True, motivo="postulante_pide_persona")


# ------------------------------------------------------------------ novedades y bienvenida


def bloque(vacante: str, texto_bloque: str) -> str:
    return f"📌 *{vacante}*\n{texto_bloque}"


def _mas(n: int) -> str:
    return UNA_MAS if n == 1 else MAS_NOVEDADES.format(n=n)


def ajustar(
    cabecera: str, bloques: list[str], pie: list[str], limite: int = LIMITE, remite: bool = False
) -> str:
    """Cabecera, los bloques que quepan en orden y el pie. Si alguno no cabe, «Y {n} más…» tras los que
    entraron, salvo que el pie ya remita al portal (`remite`): el mensaje remite una sola vez a «Mis
    procesos». El primero entra siempre: con los límites del contrato un bloque no pasa de ~370."""
    partes = [cabecera] if cabecera else []
    for i in range(len(bloques), -1, -1):
        resto = len(bloques) - i
        mas = [_mas(resto)] if resto and not remite else []
        cuerpo = "\n\n".join([*partes, *bloques[:i], *mas, *pie])
        if len(cuerpo) <= limite or i <= 1:
            return cuerpo
    return "\n\n".join([*partes, *pie])


def cuerpo_novedades(novedades: list[NovedadEX]) -> str:
    return ajustar(TITULO_NOVEDADES, [bloque(n.vacante, n.texto) for n in novedades], [ELEGIR])


def cuerpo_bienvenida(nombre: str, novedades: list[NovedadEX]) -> str:
    return ajustar(
        SALUDO_BIENVENIDA.format(nombre=nombre),
        [bloque(n.vacante, n.texto) for n in novedades],
        [TE_AVISAREMOS, ELEGIR],
    )


def cuerpo_sin_ex() -> str:
    return SIN_EX + "\n\n" + ELEGIR


# ------------------------------------------------------------------ lo que escribe la persona


def _sin_tildes(texto_libre: str) -> str:
    """Minúsculas y sin tildes, con sus signos."""
    return "".join(
        c
        for c in unicodedata.normalize("NFD", (texto_libre or "").lower())
        if unicodedata.category(c) != "Mn"
    )


def normalizar(texto_libre: str) -> str:
    """Minúsculas, sin tildes, signos ni emojis, con los espacios colapsados."""
    return " ".join(re.sub(r"[^a-z0-9ñ ]", " ", _sin_tildes(texto_libre)).split())


def _plano(palabras) -> frozenset[str]:
    return frozenset(normalizar(" ".join(palabras)).split())


SALIDA_CLAVE = frozenset({"menu", "inicio", "eventos", "evento"})
SALIDA_RESTO = (
    _plano(menu.DISPARA) | _plano(menu.ACOMPANA) | {"ver", "los", "sus", "proximos", "el", "la", "de"}
)
SALIDA_RESTO = SALIDA_RESTO | {"renaser"}


def texto_salida(texto_libre: str) -> str | None:
    """«menu» (bienvenida general) o «eventos» (los próximos eventos) si el texto pide salir al flujo
    normal (punto 20); None si no. «¿Cómo va mi postulación a Asistente de Eventos?» no lo es."""
    plano = normalizar(texto_libre)
    palabras = plano.split()
    if not palabras or len(plano) > 60 or not SALIDA_CLAVE & set(palabras):
        return None
    if not all(p in SALIDA_CLAVE or p in SALIDA_RESTO for p in palabras):
        return None
    return "eventos" if {"eventos", "evento"} & set(palabras) else "menu"


# Una petición explícita sobre la postulación propia (punto 23): lo propio («mi postulación», «mi
# vacante», «me descartaron») y no solo la palabra, que puede ser el nombre de un evento.
VUELTA = re.compile(
    r"\b(?:mis? (?:postulacion(?:es)?|vacantes?|candidatura|proceso de seleccion)"
    r"|mis? procesos?(?! de (?:inscripcion|compra|pago|registro))"
    r"|me (?:descartaron|seleccionaron|contrataron|eligieron|aceptaron|rechazaron)"
    r"|en que etapa (?:voy|estoy)|sigo en (?:el )?proceso|postule)\b"
)
TRAMITE_EVENTO = re.compile(r"\b(?:inscri\w*|evento\w*|entrada\w*|qr|taller\w*|ticket\w*|asiento\w*)\b")
EXPLICITO = re.compile(r"\bmis? (?:postulacion|vacante)")


def es_texto_vuelta(texto_libre: str) -> bool:
    """¿Pide consultar su postulación o su vacante de EX? Solo así sale del modo flujo normal."""
    plano = normalizar(texto_libre)
    if not plano or (TRAMITE_EVENTO.search(plano) and not EXPLICITO.search(plano)):
        return False
    return bool(VUELTA.search(plano))


def es_saludo_simple(texto_libre: str) -> bool:
    return menu.es_saludo(texto_libre) and texto_salida(texto_libre) is None


PERSONA_PALABRAS = frozenset(
    "persona asesor asesora alguien humano humana operador operadora llamada llamar".split()
)


def respaldo(texto_libre: str) -> str:
    """Sin IA (punto 13): PERSONA, EVENTOS o PROCESO por palabras del texto normalizado."""
    plano = normalizar(texto_libre)
    if PERSONA_PALABRAS & set(plano.split()) or "hablar con" in plano:
        return "PERSONA"
    if texto_salida(texto_libre):
        return "EVENTOS"
    return "PROCESO"


def opcion_postulante(entradas: list[dict]) -> str | None:
    """El id `postulante:…` de la última respuesta de la lista o de un botón del chat de postulantes."""
    for entrada in reversed(entradas):
        if entrada.get("tipo") in ("interactive", "button"):
            elegido = opcion_elegida(entrada.get("contenido") or {})
            if elegido.startswith(PREFIJO):
                return elegido.removeprefix(PREFIJO)
    return None


def boton_general(entradas: list[dict]) -> bool:
    """Un botón o una respuesta interactiva que no es del chat de postulantes («📝 Inscribirme»,
    recorridos, grupos, plantillas, Flows): sale al flujo normal."""
    return any(
        e.get("tipo") in ("interactive", "button")
        and not opcion_elegida(e.get("contenido") or {}).startswith(PREFIJO)
        for e in entradas
    )


def texto_del_turno(entradas: list[dict]) -> str:
    return " ".join((e.get("texto") or "").strip() for e in entradas if e.get("tipo") == "text").strip()


def mencion_unica(texto_libre: str, resumenes: list[Resumen]) -> str | None:
    """La postulación cuyo título nombra la persona, si es una sola (los títulos repetidos no valen)."""
    plano = f" {normalizar(texto_libre)} "
    hallados = [r for r in resumenes if f" {normalizar(r.vacante.titulo)} " in plano]
    return hallados[0].postulacionRef if len(hallados) == 1 else None


# Lo que acompaña a una postulación escrita sin pedir otra cosa: «la de Contador», «Contador, por favor».
RELLENO_SELECCION = frozenset(
    """a al de del el la las los lo en para por favor porfa porfavor sobre esa ese esta este quiero saber
    opcion postulacion vacante puesto me refiero es si ok okey gracias y una un mi pues hola elijo escojo
    era seria""".split()
)
# Una frase de intención no elige una postulación aunque nombre una palabra de su título: pedir una persona
# («quiero un asesor», «un asesor por favor», «alguien del equipo»: PERSONA, punto 11), la baja, el menú o
# los eventos. Esas palabras del título son genéricas: solas no la eligen («asesor» con «Asesor de Ventas»).
INTENCION = re.compile(
    r"\b(?:un|una|algun|alguna|otro|otra|con|a)\s+(?:persona|asesor|asesora|humano|humana|operador|operadora)s?\b"
    r"|\b(?:alguien|hablar|llamada|llamar|llamenme|llamame|baja)\b|\bdejar de recibir\b"
)
GENERICAS_SELECCION = PERSONA_PALABRAS | SALIDA_CLAVE | frozenset({"baja", "equipo"})


def seleccion_escrita(texto_libre: str, resumenes: list[Resumen]) -> str | None:
    """Punto 34: la postulación que la persona elige escribiéndola tras «¿Sobre cuál…?»: su referencia, o su
    título o su dato distintivo con solo palabras de relleno («la de Contador», «la de San Isidro»). Si el
    texto pide otra cosa («¿y el sueldo de Contador?») es otra pregunta; si encaja con varias, no elige. Una
    frase de intención («quiero un asesor») no elige, ni una sola palabra genérica del título («asesor»),
    salvo que la persona escriba el título completo («Asesor de Ventas»)."""
    crudo = (texto_libre or "").strip()
    por_ref = [r.postulacionRef for r in resumenes if r.postulacionRef == crudo]
    if por_ref:
        return por_ref[0]
    plano = normalizar(texto_libre)
    if INTENCION.search(plano):
        return None
    palabras = plano.split()
    candidatas = []
    for r in resumenes:
        propias = set(normalizar(f"{r.vacante.titulo} {r.vacante.distintivo or ''}").split())
        propias -= RELLENO_SELECCION
        titulo = set(normalizar(r.vacante.titulo).split()) - RELLENO_SELECCION
        nombradas = {p for p in palabras if p in propias}
        if (
            palabras
            and all(p in propias or p in RELLENO_SELECCION for p in palabras)
            and (nombradas - GENERICAS_SELECCION or (titulo and titulo <= nombradas))
        ):
            candidatas.append(r.postulacionRef)
    return candidatas[0] if len(candidatas) == 1 else None


# ------------------------------------------------------------------ dudas frecuentes


def faqs_postulantes(publicaciones: list[dict]) -> list[dict]:
    return [p for p in publicaciones if es_faq_postulantes(p)]


def es_faq_postulantes(publicacion: dict) -> bool:
    return (publicacion.get("contenido") or {}).get("publico") == "POSTULANTES"


def _alta(publicacion: dict) -> str:
    # El id de la pregunta es un UUIDv7: su orden es el de alta.
    hechos = (publicacion.get("contenido") or {}).get("facts") or {}
    return str(hechos.get("faq_id") or publicacion.get("entidad_externa") or publicacion.get("id"))


def dudas(faqs: list[dict]) -> PropuestaInteractiva:
    preguntas = []
    for faq in sorted(faqs, key=_alta)[:5]:
        pregunta = " ".join(
            str(((faq.get("contenido") or {}).get("facts") or {}).get("pregunta") or "").split()
        )
        if not pregunta:
            continue
        candidata = DUDAS.format(preguntas="\n".join([*preguntas, "• " + pregunta]))
        if len(candidata) > LIMITE:
            break
        preguntas.append("• " + pregunta)
    if not preguntas:
        return con_lista(SIN_DUDAS, "dudas_sin_faq")
    return con_lista(DUDAS.format(preguntas="\n".join(preguntas)), "dudas")


def cuerpo_faq(faqs: list[dict]) -> str:
    """Las respuestas aprobadas de unas FAQ, tal cual, una por línea."""
    respuestas = [str((f.get("contenido") or {}).get("respuesta") or "") for f in faqs]
    return "\n".join(r for r in respuestas if r)


def respuesta_faq(faqs: list[dict], fuentes: list[str]) -> Propuesta | None:
    por_id = {str(f["id"]): f for f in faqs}
    cuerpo = cuerpo_faq([por_id[f] for f in dict.fromkeys(fuentes)])
    if not cuerpo or len(cuerpo) > 4096:
        return None
    if len(cuerpo) + 2 + len(ELEGIR) <= LIMITE:
        return con_lista(cuerpo + "\n\n" + ELEGIR, "duda", fuentes)
    return texto(cuerpo, "duda", fuentes)


# ------------------------------------------------------------------ fechas

MESES = "enero febrero marzo abril mayo junio julio agosto septiembre octubre noviembre diciembre".split()


def fecha(momento: datetime) -> str:
    """«17 de octubre», en hora de Lima."""
    local = momento.astimezone(LIMA)
    return f"{local.day} de {MESES[local.month - 1]}"


def fecha_hora(momento: datetime, ahora: datetime) -> str:
    """«20 de octubre a las 23:59» u «hoy a las 11:45», en hora de Lima. Sin cuentas regresivas."""
    local = momento.astimezone(LIMA)
    dia = "hoy" if local.date() == ahora.astimezone(LIMA).date() else f"el {fecha(momento)}"
    return f"{dia} a las {local:%H:%M}"


# ------------------------------------------------------------------ respuestas con hechos de EX

# Campo de la ficha → (emoji, título, sujeto, femenino, plural)
CAMPOS = {
    "descripcion": ("📝", "Descripción", "La descripción", True, False),
    "proposito": ("🎯", "Propósito del puesto", "El propósito del puesto", False, False),
    "responsabilidades": ("🧩", "Funciones", "Las funciones", True, True),
    "requisitos": ("✅", "Requisitos", "Los requisitos", False, True),
    "ubicacion": ("📍", "Ubicación", "La ubicación", True, False),
    "modalidad": ("🏢", "Modalidad", "La modalidad", True, False),
    "horario": ("🕘", "Horario", "El horario", False, False),
    "remuneracion": ("💰", "Sueldo", "El sueldo", False, False),
    "tipoContrato": ("📄", "Tipo de contrato", "El tipo de contrato", False, False),
    "beneficios": ("🎁", "Beneficios", "Los beneficios", False, True),
}
TEMAS_FICHA = frozenset({*CAMPOS, "resumen"})
TEMAS_ETAPA = frozenset({"etapa", "accion", "siguiente", "procedimiento", "plazos", "duracion", "ingreso"})
TEMAS = TEMAS_FICHA | TEMAS_ETAPA | {"resultado"}
# Los hechos de una postulación que solo EX confirma (punto 33): una FAQ no los sustituye. Quedan fuera
# la presentación general («cuéntame más») y cuánto suele tardar el proceso, que una FAQ aprobada puede
# responder (AC-07).
TEMAS_HECHO = TEMAS - {"resumen", "duracion"}
POR_DEFECTO = {"VACANTE": ["resumen"], "ETAPA": ["etapa", "accion"], "RESULTADO": ["resultado"]}

# Cómo se nombra cada hecho de EX en el texto normalizado (sin tildes ni signos), en este orden. Es la red de
# seguridad determinista del punto 33 para las formas habituales, no una cobertura exhaustiva: la puerta
# principal son los temas que marca la IA (temas_de_la_ia).
#
# Los días de trabajo («se trabaja los sábados», «trabajan de lunes a sábado», fines de semana) y la jornada
# («part time», «medio tiempo») también son el horario; trabajar desde casa, «home office» o a distancia, la
# modalidad; el distrito o la sede de trabajo, la ubicación (QA-014-09).
_DIAS_TRABAJO = (
    r"(?:lunes|martes|miercoles|jueves|viernes|sabados?|domingos?|fines? de semana|feriados|que dias)"
)
_TRABAJAR = r"(?:trabaj\w*|labor\w*|jornadas?|turnos?)"
# Actos con su propia hora, lugar, forma, plazo y requisitos (la entrevista, la inducción…; EVENTO) y las
# actividades de una etapa (la prueba, la evaluación…; ACTIVIDAD).
_NOMBRES_EVENTO = (
    r"(?:entrevistas?|induccion(?:es)?|capacitacion(?:es)?|reunion(?:es)?|videollamadas?|charlas?|cursos?"
    r"|talleres?|clases|ferias?)"
)
_NOMBRES_ACTIVIDAD = r"(?:pruebas?|evaluacion(?:es)?|examen(?:es)?|cuestionarios?|simulacion(?:es)?)"
# «Hasta cuándo» (o «hasta qué día / hora») solo es un plazo si la cláusula nombra de qué es: la prueba o la
# evaluación, la postulación o la convocatoria, la entrega o los documentos, otro acto del proceso (la
# entrevista, la firma; ese plazo no es de EX), o un verbo de la persona sobre esa tarea («hasta cuándo
# respondo / entrego / envío», «hasta cuándo tengo para responder»). En cualquier otro caso pregunta cuánto
# tarda el proceso, la otra duda que responde una FAQ (QA-014-24): «hasta cuándo tengo que esperar / se
# demoran». Con un verbo de aviso o respuesta de la empresa a la persona («me dicen algo», «me responden»,
# «me avisan», «me llaman», «me contactan», «tendré respuesta», «sabré si quedé», «salen los resultados», «se
# demoran», «tengo que esperar») también es la otra duda aunque nombre la prueba, la postulación o el proceso
# (QA-014-21/24).
_AVISAR = r"(?:respond|contest|llam|avis|escrib|contact|comunic|confirm|notific)"
_NOS_RESPONDEN = (
    rf"(?:(?:(?:me|nos) )?(?:van|va) a {_AVISAR}\w*|(?:me|nos) {_AVISAR}\w*|{_AVISAR}\w*(?:an|en)"
    r"|(?:(?:me|nos) )?(?:dan|daran|van a dar) (?:(?:una|la|el|los|mis|mi) )?(?:respuesta|resultados?)"
    r"|(?:(?:voy|vamos) a (?:tener|recibir)|tendre|tendremos|tengo|recibire|recibiremos|recibo)"
    r" (?:(?:una|la|alguna|algun|el|los|mi|mis) )?(?:respuestas?|resultados?|noticias|novedades)"
    r"|(?:voy|vamos) a saber|sabre|sabremos)\b"
)
_TAREA_DEL_PLAZO = (
    r"\b(?:"
    + _NOMBRES_ACTIVIDAD
    + r"|"
    + _NOMBRES_EVENTO
    + r"|postulacion(?:es)?|postular\w*|postulo|convocatorias?|entregas?|entregar\w*|entrego|documentos?"
    r"|papeles|tramites?|firma|firmar\w*|firmo"
    r"|respondo|contesto|envio|mando|subo|completo|termino|rindo|presento|resuelvo|hago|doy|empiezo"
    r"|(?:tengo|tendre|tendria|debo|debere|deberia|puedo|podre|podria|voy a|hay que|necesito)(?: que| para)?"
    r" (?:respond|contest|entreg|envi|mand|sub|complet|termin|rend|present|resolv|postul|firm|hac|d|empez"
    r"|inici|comenz)(?:ar|er|ir)\w*)\b"
)
_AVISO_DE_LA_EMPRESA = (
    rf"\b(?:{_NOS_RESPONDEN}"
    r"|(?:me|nos) (?:(?:van|va|tienen|tiene|pueden|puede|deben|debe|vuelven|vuelve) (?:a |que )?)?"
    r"(?:dic|dir|respond|contest|llam|avis|escrib|contact|comunic|confirm|notific|envi|mand|entreg)\w*"
    r"|sal(?:e|en|dra|dran|ga|gan)\b(?: \w+){0,2} (?:resultados?|notas?|respuestas?)"
    r"|(?:resultados?|notas?)(?: \w+){0,3} sal(?:e|en|dra|dran|ga|gan)"
    r"|(?:publican|publicaran|van a publicar) (?:los |mis )?resultados?"
    r"|(?:demor|tard)(?:a|an|ara|aran|aria|arian|ando)|esper\w*)\b"
)
_HASTA_CUANDO = r"\bhasta (?:cuando|que (?:dia|hora))\b"
# El aviso solo cuenta como el verbo de la pregunta («hasta cuándo me responden»), no dentro de una relativa
# que describe la tarea: «la prueba que me enviaron / mandaron / avisaron» sigue siendo la prueba (QA-014-27).
_RELATIVA_DE_LA_TAREA = rf"\b(?:{_NOMBRES_ACTIVIDAD}|{_NOMBRES_EVENTO}) que "
_AVISO_EN_LA_PREGUNTA = rf"(?:(?!{_RELATIVA_DE_LA_TAREA}).)*{_AVISO_DE_LA_EMPRESA}"
# Valores del horario y de los beneficios que se dicen con palabras: los días de trabajo, la jornada, el
# seguro… También son valores para una FAQ (_valores_concretos).
_DIAS_DEL_TRABAJO = (
    rf"\b{_TRABAJAR}(?:\s+\w+){{0,3}}?\s+{_DIAS_TRABAJO}\b|\b{_DIAS_TRABAJO}(?:\s+\w+){{0,3}}?\s+{_TRABAJAR}"
)
_JORNADA = r"\b(?:part ?time|full ?time|medio tiempo|tiempo (?:completo|parcial))\b"
_BENEFICIOS = (
    r"\b(?:eps|cts|gratificacion(?:es)?|utilidades)\b"
    r"|\bseguro (?:medico|de salud|de vida)\b|\b(?:tienen|tiene|dan|hay|ofrecen) seguro\b"
)
PATRONES_HECHO = tuple(
    (tema, re.compile(patron))
    for tema, patron in (
        (
            "horario",
            r"\bhorarios?\b(?! de atencion)|\bjornada\b|\bhora de (?:entrada|salida)\b"
            r"|\ba que hora (?:se |voy a |tendria que |tengo que )?(?:entr\w*|sal\w*|empiez\w*|comienz\w*"
            r"|termin\w*|trabaj\w*)|\bcuantas horas (?:se |voy a |tendria que |hay que )?trabaj\w*"
            rf"|{_DIAS_DEL_TRABAJO}"
            r"|\bdias (?:de trabajo|laborables|laborales|de descanso)\b"
            rf"|{_JORNADA}",
        ),
        (
            # El sueldo se pregunta de muchas formas: «¿cuánto voy a ganar?», «¿cuánto me pagarían?»,
            # «¿cuánto se gana?», «¿ganaré bien?» (QA-014-08).
            "remuneracion",
            r"\b(?:sueldos?|salarios?|remunera\w*|pagan|pagaran|pagarian|ganare|ganaria|cobrare|cobraria)\b"
            r"|\bcuanto (?:(?:me|nos|le|les|te|se) )?(?:(?:van|va|voy|vamos|iria|irian|iba|irias) a )?"
            r"(?:pag|gan)\w*|\b(?:voy|vamos|iria|irian|iba) a (?:ganar|cobrar)\b"
            r"|\bpago (?:mensual|quincenal|semanal)\b|\bcuanto es el pago\b",
        ),
        ("requisitos", r"\brequisitos?\b"),
        ("responsabilidades", r"\b(?:funciones|responsabilidades)\b"),
        (
            "beneficios",
            rf"\bbeneficios?\b|{_BENEFICIOS}",
        ),
        ("tipoContrato", r"\b(?:contrato|contratos|planilla|honorarios)\b"),
        (
            "ubicacion",
            r"\b(?:ubicacion|direccion|donde (?:es|son|queda|quedan|sera|seria|se trabaja|trabajare"
            r"|trabajaria|trabajaremos|(?:voy|vamos|iria|tendria|tengo) a trabajar))\b"
            r"|\b(?:en )?que (?:distrito|sede|zona|ciudad|provincia|local)\b"
            r"|\b(?:distrito|sede|local|centro|lugar) de trabajo\b",
        ),
        (
            "modalidad",
            r"\b(?:modalidad|presencial(?:es)?|semipresencial(?:es)?|remot[oa]s?|hibrid[oa]s?|virtual(?:es)?"
            r"|teletrabajo|home ?office|a distancia)\b|\bdesde (?:la |mi |tu |su )?casa\b"
            r"|\btrabaj\w* en (?:la |mi |tu |su )?casa\b",
        ),
        (
            # «A plazo fijo» o «plazo indeterminado» es el tipo de contrato, no un plazo de la prueba.
            "plazos",
            r"\bplazos?\b(?! (?:fijo|determinado|indeterminado))(?<!\ba plazo)"
            rf"|{_HASTA_CUANDO}(?!{_AVISO_EN_LA_PREGUNTA})(?=.*{_TAREA_DEL_PLAZO})"
            rf"|{_TAREA_DEL_PLAZO}(?=.*{_HASTA_CUANDO}(?!{_AVISO_EN_LA_PREGUNTA}))"
            r"|\b(?:fecha limite|vence|vencio)\b",
        ),
        ("ingreso", r"\bcomo (?:ingreso|ingresar|entro|entrar|accedo|acceder)\b"),
        ("procedimiento", r"\b(?:como es el proceso|etapas del proceso|cuales son las etapas)\b"),
        ("etapa", r"\b(?:en que etapa|que etapa|mi etapa|etapa actual|en que voy)\b"),
        ("siguiente", r"\b(?:que sigue|siguiente paso)\b"),
        ("accion", r"\b(?:que (?:tengo|debo) (?:que )?hacer|que me toca)\b"),
        (
            "resultado",
            r"\b(?:descart\w*|rechaz\w*|contratad[oa]s?|contrataron|seleccionad[oa]s?|seleccionaron"
            r"|no continu\w*|mi resultado|termino mi (?:proceso|postulacion))\b",
        ),
    )
)


# De quién es un dato que nombra el texto de la persona (punto 33; la red de seguridad sobre su pregunta para
# las formas habituales). Otros asuntos del proceso comparten palabras con la ficha, los plazos o el ingreso:
# «¿la entrevista es presencial?» o «¿qué documentos necesito para firmar el contrato?» no preguntan la
# modalidad ni el tipo de contrato de la vacante (QA-014-03). Pero nombrar un asunto cerca no le quita el dato
# a la vacante (QA-014-05): el asunto solo se lo lleva si es un dato que ese asunto puede tener, en la misma
# cláusula, y si la cláusula no nombra expresamente la vacante (nombra_la_vacante: «el puesto es…», «se
# trabaja», «el horario de trabajo», el tipo de contrato nombrado). Si no, el dato es de la vacante.
#
# Los sustantivos van con su determinante para no confundir el título de una vacante («Analista de Pruebas»,
# «Entrevistador de campo») con el asunto.
_DET = r"\b(?:la|las|el|los|del|al|un|una|mi|mis|tu|tus|su|sus|esta|esa|este|ese)\s+"
# Actos con su propia hora, lugar, forma, plazo y requisitos: la entrevista, la inducción, la firma…
EVENTO = re.compile(
    _DET + r"(?:" + _NOMBRES_EVENTO + r"|firma)\b"
    r"|\bfirm(?:ar|o|e|as|a|an|en|amos|emos|ara|are|aran|aremos|aria)\b"
)
# Las actividades de una etapa (punto 37): su modalidad, lugar, horario o requisitos no son los de la vacante,
# pero sus plazos y cómo ingresar sí son hechos de EX (`accion`).
ACTIVIDAD = re.compile(_DET + _NOMBRES_ACTIVIDAD + r"\b")
# En la pregunta aprobada de una FAQ, el asunto también se nombra sin determinante: «¿Qué días hay
# entrevistas?», «¿Qué horario hay para capacitación?», «¿Hay evaluaciones presenciales?» (QA-014-16). Solo en
# su pregunta, que dice de qué trata: la respuesta puede pedir «cursos de Excel» o «experiencia en pruebas»
# como requisito. Tras «de» es parte de un nombre («Analista de Pruebas»), salvo los días, el horario o la
# fecha de ese asunto («días de capacitación», «¿qué días son de capacitación?»).
_SUELTO = r"(?<!\bde )(?<!\bdel )\b"
_DE_UN_ASUNTO = r"\b(?:dias|horarios?|horas?|fechas?|turnos?|es|son|sera|seran|hay) (?:de|del|para) "
EVENTO_SUELTO = re.compile(rf"(?:{_SUELTO}|{_DE_UN_ASUNTO}){_NOMBRES_EVENTO}\b")
ACTIVIDAD_SUELTA = re.compile(rf"(?:{_SUELTO}|{_DE_UN_ASUNTO}){_NOMBRES_ACTIVIDAD}\b")
# Postular tiene sus propios plazos, que no son los de la prueba.
CONVOCATORIA = re.compile(_DET + r"convocatorias?\b|\bpostular\w*")
# El contrato como trámite (firmarlo, sus documentos) no es el tipo de contrato de la vacante…
TRAMITE_CONTRATO = re.compile(r"\bfirm\w*|\b(?:documentos?|papeles|tramites?)\b")
# Hecho → asuntos que, en la misma cláusula, se llevan ese dato. El sueldo, los beneficios y las funciones
# no son de una entrevista ni de una firma; la etapa, lo que sigue, lo que le toca y el resultado siempre son
# de la postulación. El plazo para entregar documentos tampoco es el de la prueba.
AJENOS = {
    **{tema: (EVENTO, ACTIVIDAD) for tema in ("horario", "ubicacion", "modalidad", "requisitos")},
    "tipoContrato": (TRAMITE_CONTRATO,),
    "plazos": (EVENTO, CONVOCATORIA, TRAMITE_CONTRATO),
    "ingreso": (EVENTO,),
}
# …salvo que se nombre el tipo, en cualquier lugar de la cláusula: «¿qué tipo de contrato voy a firmar?»,
# «¿el contrato es indefinido?», «¿el contrato que voy a firmar es indefinido?», «¿es indefinido el contrato
# que voy a firmar?» (QA-014-06).
TIPO_CONTRATO = re.compile(
    r"\b(?:tipos?|clase) de contratos?\b|\bque contratos?\b|\bplanilla\b|\bhonorarios\b|\blocacion\b"
    r"|\bindefinid[oa]s?\b|\btemporal(?:es)?\b|\bpermanentes?\b|\bplazo (?:fijo|determinado|indeterminado)\b"
    r"|\bcontratos? (?:(?:es|sera|seria) )?(?:a plazo|fijos?|laboral|cas"
    r"|por (?:obra|horas|servicios?|temporada|necesidad|suplencia))\b"
)
EXPRESOS = {"tipoContrato": TIPO_CONTRATO}
# El dato pegado a la vacante es de la vacante: «el horario de trabajo», «la modalidad del puesto».
DE_LA_VACANTE = re.compile(
    r"\s+(?:de|del)\s+(?:(?:la|mi|tu|su|esta|esa|este|ese)\s+)?(?:vacante|puesto|cargo|empleo|trabajo)\b"
)
# La vacante nombrada expresamente (nombra_la_vacante). (a) Trabajar conjugado: «se trabaja», «trabajas»,
# «trabajan», «trabajarás», «empiezas a trabajar» (no el infinitivo de una subordinada: «antes de empezar a
# trabajar»). (b) Un dato pegado a la vacante en cualquier lugar de la frase: «los días de trabajo», «el
# horario del puesto» (no «la entrevista de trabajo» ni «el contrato de trabajo», que son trámites). (c) La
# vacante como sujeto de lo que se dice de ella: «el puesto es», «los puestos son», «todas las vacantes
# tienen», «el puesto de Analista de Pruebas es», también con una relativa breve en medio («el puesto que te
# ofrecemos es», «el puesto al que postulas sí es», QA-014-23); no como complemento de otro asunto («para el
# puesto», «del puesto», «en el trabajo»), como objeto («si te dan el puesto, …») ni al publicarse («las
# vacantes se publican»). (b) y (c) también son marcadores explícitos de una FAQ de vacante.
TRABAJA = re.compile(
    r"\btrabaj(?:a|an|as|amos|e|en|es|emos|ara|aras|aran|aremos|are|aria|arias|arian|ando)\b"
    r"|\blabor(?:a|an|as|amos|ara|aras|aran|aremos|ando)\b"
    r"|\b(?:empiezas|empiezan|empieza|empezaras|empezaran|empezara|empezaremos|comienzas|comienzan|comienza"
    r"|comenzaras|comenzaran|comenzara|comenzaremos|pasas|pasan|pasaras|pasaran|vas|van|vamos|iras|iran)"
    r"\s+a\s+trabajar\b"
)
DATO_DE_LA_VACANTE = re.compile(
    r"\b(?:horarios?|dias|horas|jornadas?|turnos?|lugar|centro|sedes?|local|distrito|zona|modalidad|ubicacion"
    r"|direccion|sueldos?|salarios?|remuneracion|pago|requisitos?|funciones|responsabilidades|beneficios?)"
    + DE_LA_VACANTE.pattern
)
_PREPOSICION_DE_LA_RELATIVA = r"(?:al|del|a la|de la|en el|en la|para el|para la|por el|por la|con el|con la)"
# Una relativa breve de la vacante sujeto («que te ofrecemos», «al que postulas») y su verbo (QA-014-23).
_RELATIVA_Y_VERBO = (
    r"(?:\s+(?:"
    + _PREPOSICION_DE_LA_RELATIVA
    + r"\s+)?que(?:\s+(?!(?:la|las|el|los|un|una|al|del)\b)\w+){1,3}?)?"
    r"\s+(?:(?:no|si|tambien|solo|siempre|ya|se|te|les?|nos)\s+)*"
    r"(?:es|son|sera|seran|seria|serian|esta|estan|estara|estaran|queda|quedan|tiene|tienen|tendra|tendran"
    r"|incluye|incluyen|paga|pagan|ofrece|ofrecen|requiere|requieren|pide|piden|exige|exigen|cuenta|cuentan"
    r"|ubica|ubican|encuentra|encuentran|realiza|realizan)\b"
)
VACANTE_SUJETO = re.compile(
    r"\b(?:(?:todos|todas)\s+)?"
    r"(?:(?:la|las|el|los|esta|esa|este|ese|estas|esas|estos|esos|tu|tus|su|sus|mi|mis|nuestra|nuestro"
    r"|nuestras|nuestros)\s+|cada\s+)"
    r"(?:vacantes?|puestos?|cargos?|empleos?|trabajos?|plazas?)"
    r"(?:\s+(?:de|del|al|en|para)\s+\w+){0,3}" + _RELATIVA_Y_VERBO
)
_ANTES_COMPLEMENTO = re.compile(
    r"\b(?:a|al|ante|con|contra|de|del|desde|en|entre|hacia|hasta|para|por|segun|sin|sobre|tras)\s+"
    r"(?:(?:todos|todas)\s+)?$"
)


def nombra_la_vacante(frase: str) -> bool:
    """¿La frase (normalizada) nombra expresamente la vacante como dueña de lo que dice? Entonces sus datos
    son de la vacante aunque nombre otro asunto."""
    if TRABAJA.search(frase) or DATO_DE_LA_VACANTE.search(frase):
        return True
    return any(
        not _ANTES_COMPLEMENTO.search(frase[: sujeto.start()]) for sujeto in VACANTE_SUJETO.finditer(frase)
    )


# Una subordinada o una pregunta nueva abre otra cláusula, y el asunto que nombra no se lleva el dato de la
# principal: «¿qué horario tendré si paso la entrevista?», «¿cuánto pagan después de firmar el contrato?».
# Si la subordinada va primero sin coma («si paso la entrevista qué horario tendré»), la pregunta abre la
# principal; tras otra oración sin signos («ya pasé la entrevista cuál es el horario»), también (QA-014-07).
# «Cuando» abre la cláusula sin consumirse: también pregunta («¿cuál es el horario y cuándo me responden?»), y
# DURACION lo necesita para reconocer cuánto tarda el proceso (QA-014-15). Con una preposición delante
# («para cuándo», «en cuántos días», «de cuánto»), la cláusula se abre antes de la preposición, unida con «y»
# o sin ella («¿cuál es el horario y para cuándo me responden?», QA-014-19); «hasta cuándo» solo tras «y»,
# porque «la entrevista hasta cuándo es» pregunta por la entrevista.
_INTERROGATIVO_TIEMPO = r"(?:cuando|cuanto|cuanta|cuantos|cuantas)"
SUBORDINADA = re.compile(
    r"\b(?:si|apenas|porque|aunque|mientras|tras|una vez que"
    r"|(?:despues|antes|luego) de|al(?= \w+(?:ar|er|ir)\b)"
    r"|y(?= (?:que|cual|cuales|cuando|cuanto|cuanta|cuantos|cuantas|donde|como|a que|en que|hasta)\b"
    r"| (?:para|de|desde|en|a|por) " + _INTERROGATIVO_TIEMPO + r"\b))\b"
    r"|(?<!hasta )(?<!desde )(?<!para )(?<!de )(?<!\ben )(?<!\ba )(?<!por )(?=\bcuando\b)"
    r"|(?<!\by )(?=\b(?:para|de|desde|en|a|por) " + _INTERROGATIVO_TIEMPO + r"\b)"
)
# «Qué» solo abre una pregunta si va con un dato («qué horario»); suelto puede ser un relativo («la entrevista
# que tengo es presencial»), que sigue en la misma cláusula.
PREGUNTA = re.compile(
    r"\b(?:que (?:horarios?|jornada|sueldos?|salarios?|requisitos?|funciones|beneficios?|tipos?|clase"
    r"|contratos?|modalidad|ubicacion|direccion|plazos?|fecha|dias|distritos?|sedes?|zona|ciudad|provincia"
    r"|local)|cual|cuales|cuanto|cuanta|cuantos|cuantas|donde|a que hora|hasta cuando)\b"
)
# Pero un asunto dicho primero, sin verbo, es el sujeto de la pregunta que sigue: «la entrevista qué modalidad
# tiene», «¿la entrevista dónde es?», «la capacitación, ¿cuál es el horario?», «para la entrevista cuáles son
# los requisitos» preguntan por ese asunto, como «¿qué modalidad tiene la entrevista?» (QA-014-10). Con un
# verbo («ya pasé la entrevista cuál es el horario») la pregunta abre otra cláusula (QA-014-07).
_ASUNTOS = (
    r"(?:entrevistas?|induccion(?:es)?|capacitacion(?:es)?|firma|reunion(?:es)?|videollamadas?|charlas?|cursos?"
    r"|talleres?|clases|ferias?|pruebas?|evaluacion(?:es)?|examen(?:es)?|cuestionarios?|simulacion(?:es)?"
    r"|convocatorias?|documentos?|papeles|tramites?)"
)
ASUNTO_SOLO = re.compile(
    r"(?:(?:y|e|o|pero|bueno|oye|entonces|ahora|sobre|acerca de|respecto (?:a|de)|para|en|de|con)\s+)*"
    r"(?:la|las|el|los|del|al|un|una|mi|mis|tu|tus|su|sus|esta|esa|este|ese|estas|esas|estos|esos)\s+"
    + _ASUNTOS
    + r"(?:\s+(?:de|del|para)\s+(?:(?:la|el|los|las|mi|tu|su)\s+)?\w+)?"
)
# La vacante nombrada como sujeto: «¿cómo es el trabajo?», «el puesto qué horario tiene».
VACANTE_NOMBRADA = re.compile(_DET + r"(?:vacantes?|puestos?|cargos?|empleos?|trabajos?)\b")


def _frases(texto_libre: str) -> list[str]:
    frases: list[str] = []
    for frase in (normalizar(t) for t in re.split(r"[¿?¡!.,;:()\n]+", texto_libre or "")):
        if not frase:
            continue
        if frases and ASUNTO_SOLO.fullmatch(frases[-1]) and not VACANTE_NOMBRADA.search(frase):
            # «La entrevista: ¿dónde es?», «la entrevista, ¿es presencial?»: el asunto es el sujeto de la
            # frase que sigue, salvo que esta nombre la vacante («La entrevista. ¿El trabajo es presencial?»).
            frases[-1] = f"{frases[-1]} {frase}"
        else:
            frases.append(frase)
    return frases


# «¿La prueba que me enviaron hasta cuándo es?»: la tarea con una relativa breve también es el sujeto de
# «hasta cuándo» (QA-014-27).
ASUNTO_CON_RELATIVA = re.compile(ASUNTO_SOLO.pattern + r"\s+que\s+(?:me|nos|te)\s+\w+")


def _cortar_pregunta(clausula: str) -> list[str]:
    pregunta = PREGUNTA.search(clausula, 1)
    antes = clausula[: pregunta.start()].strip() if pregunta else ""
    if (
        pregunta is None
        or ASUNTO_SOLO.fullmatch(antes)
        or (pregunta[0] == "hasta cuando" and ASUNTO_CON_RELATIVA.fullmatch(antes))
    ):
        return [clausula]
    return [clausula[: pregunta.start()], clausula[pregunta.start() :]]


# En el texto de la persona, una subordinada habitual o condicional con trabajar sin coma («si estoy
# trabajando la entrevista puede ser virtual», «si trabajas el horario es…») termina con su grupo verbal,
# hasta el verbo, el asunto o el dato de la persona de la principal («cuando trabaje cuál será mi horario»):
# no decide de quién es el dato y la principal es otra cláusula (QA-014-25), como con coma. Empezar a
# trabajar es un momento y no se corta.
_DATO_NOMBRADO = (
    r"(?:horarios?|jornadas?|hora de (?:entrada|salida)|dias (?:de trabajo|laborables|laborales|de descanso)"
    r"|sueldos?|salarios?|remuneracion(?:es)?|contratos?|planilla|modalidad|ubicacion|direccion|sedes?"
    r"|distritos?|(?:lugar|centro) de trabajo|requisitos?|funciones|responsabilidades|beneficios?)"
)
DATO_DE_LA_PERSONA = re.compile(r"\btus?\s+" + _DATO_NOMBRADO + r"\b")
EMPEZAR_A_TRABAJAR = re.compile(r"(?i)\b(?:empiez|empez|comienz|comenz)\w*\s+a\s+trabajar\b")
FIN_DEL_GRUPO = re.compile(
    r"(?i)\b(?:es|son|sera|seran|seria|era|fue|dura|duran|durara|empieza|empiezan|comienza|comienzan|inicia"
    r"|inician|tiene|tienen|tendra|tendras|tienes|hay|habra|toca|tocara|recibes|recibiras|se|te|le|les|nos)\b"
    r"|" + _DET + _ASUNTOS + r"\b"
    r"|" + DATO_DE_LA_PERSONA.pattern
)
TRABAJAR_AL_INICIO = re.compile(
    r"(?:(?:cuando|mientras|apenas) )?(?:(?:estoy|estas|esta|este|estes|sigo|sigues|sigue|ya|se|te|recien) )*"
    r"(?:" + TRABAJA.pattern + r")"
)


def _cortar_trabajar(subordinada: str) -> list[str]:
    inicio = TRABAJAR_AL_INICIO.match(subordinada)
    if inicio is None or EMPEZAR_A_TRABAJAR.search(inicio[0]):
        return [subordinada]
    cortes = [
        marca.start()
        for marca in (
            FIN_DEL_GRUPO.search(subordinada, inicio.end()),
            PREGUNTA.search(subordinada, inicio.end()),
        )
        if marca
    ]
    return [subordinada[: min(cortes)], subordinada[min(cortes) :]] if cortes else [subordinada]


def _clausulas(texto_libre: str) -> list[str]:
    clausulas = []
    for frase in _frases(texto_libre):
        principal, *subordinadas = (c.strip() for c in SUBORDINADA.split(frase))
        for clausula in [principal, *(parte for s in subordinadas for parte in _cortar_trabajar(s))]:
            clausulas += _cortar_pregunta(clausula.strip())
    return [c.strip() for c in clausulas if c.strip()]


def _de_otro_asunto(tema: str, clausula: str, mencion: re.Match) -> bool:
    """¿El dato nombrado en la cláusula es de otro asunto del proceso? No, si la cláusula nombra expresamente
    la vacante (pegada al dato, el tipo de contrato nombrado o nombra_la_vacante); sí, si nombra un asunto que
    puede tener ese dato (AJENOS); si no, es de la vacante."""
    expreso = EXPRESOS.get(tema)
    if (
        # «El contrato de trabajo» es el trámite, no su tipo (como en DATO_DE_LA_VACANTE).
        (tema != "tipoContrato" and DE_LA_VACANTE.match(clausula, mencion.end()))
        or (expreso is not None and expreso.search(clausula))
        or nombra_la_vacante(clausula)
    ):
        return False
    return any(asunto.search(clausula) for asunto in AJENOS.get(tema, ()))


def _hechos(texto_libre: str) -> tuple[set[str], set[str]]:
    """Los hechos que nombra el texto de la persona, propios (de la vacante o de su postulación) y de otro
    asunto, cláusula por cláusula."""
    propios: set[str] = set()
    ajenos: set[str] = set()
    for clausula in _clausulas(texto_libre):
        for tema, patron in PATRONES_HECHO:
            for mencion in patron.finditer(clausula):
                (ajenos if _de_otro_asunto(tema, clausula, mencion) else propios).add(tema)
    return propios, ajenos


def _en_orden(temas: set[str]) -> list[str]:
    return [tema for tema, _ in PATRONES_HECHO if tema in temas]


def hechos_del_texto(texto_libre: str) -> tuple[list[str], set[str]]:
    """Los hechos de EX que nombra el texto de la persona, sin IA (la red de seguridad para las formas
    habituales), en el orden de PATRONES_HECHO, y aparte los que solo nombra como dato de otro asunto del
    proceso en la misma cláusula («¿la entrevista es presencial?», «firmar el contrato»): esos no son de la
    vacante ni de su etapa. Basta una mención de la vacante para que el dato sea suyo."""
    propios, ajenos = _hechos(texto_libre)
    return _en_orden(propios), ajenos - propios


def temas_del_texto(texto_libre: str) -> list[str]:
    """Los hechos de la vacante o de la postulación que nombra un texto (pregunta o FAQ), sin IA."""
    return hechos_del_texto(texto_libre)[0]


# Una cláusula sin contenido («en», «y», «hola») no puede pedir un tema.
RELLENO_CLAUSULA = frozenset(
    """a al de del en para por desde hasta con y e o u pero que si no hola buenas buenos oye ok bueno entonces
    porfa favor gracias""".split()
)


def temas_de_la_ia(texto_libre: str, temas: list[str]) -> list[str]:
    """Puerta de la IA (punto 33): los temas que marca son hechos de EX (TEMAS_HECHO) y, para ellos, EX
    manda siempre. Uno solo se descarta si el texto lo liga expresamente a otro asunto del proceso: lo nombra
    junto a ese asunto en la misma cláusula («¿la entrevista es presencial?», «la entrevista qué modalidad
    tiene») o, sin nombrarlo, todas las cláusulas que podrían pedirlo (las que no nombran otro hecho) nombran
    otro asunto (_pide_otro_asunto: «¿cómo es la entrevista?», «¿cómo llego a la entrevista?», «en cuánto
    tiempo me responden» frente a un plazo). Ninguna otra heurística (un aviso de la empresa, cómo se nombra
    el plazo) lo descarta (QA-014-27). Una cláusula sin otro asunto que nombra la vacante o la tarea («¿y el
    puesto?») impide descartarlo aunque otra lo nombre junto a otro asunto (QA-014-30)."""
    propios, ajenos = _hechos(texto_libre)
    libres = [c for c in _clausulas(texto_libre) if set(c.split()) - RELLENO_CLAUSULA and not _hechos(c)[0]]
    elegidos = []
    for tema in dict.fromkeys(temas):
        if tema not in TEMAS_HECHO:
            continue
        if tema in ajenos and tema not in propios:
            if not any(_deja_en_la_vacante(tema, c) for c in libres):
                continue
        elif tema not in propios and libres and all(_pide_otro_asunto(tema, c) for c in libres):
            continue
        elegidos.append(tema)
    return elegidos


# Cuánto tarda el proceso o cuándo responden: lo responde una FAQ aprobada, nunca es un dato de la vacante ni
# de la postulación (AC-07). «Cuándo me avisan / contactan / dan los resultados» también lo pregunta
# (QA-014-15), y «cuánto (debo / tengo que / me toca / hay que) esperar», «cuántos días tengo que esperar» o
# «cuánto falta para que me respondan» (QA-014-26). Para la puerta de la IA es otro asunto, como la
# entrevista.
DURACION = re.compile(
    r"\bcuanto (?:tiempo|(?:se )?(?:tarda|demora|dura)\w*)"
    r"|\bcuant(?:o|a|os|as)(?: (?:tiempo|dias|semanas|meses))? (?:(?:debo|debere|deberia|tengo que|tendre que"
    r"|tendria que|me toca|nos toca|hay que|habra que|(?:voy|vamos) a) )?(?:esper|demor)\w*"
    r"|\bcuanto (?:tiempo )?falta para que (?:me |nos )?(?:respond|contest|llam|avis|escrib|contact|comunic"
    r"|confirm|notific)\w*"
    r"|\bcuando (?:me |nos )?(?:(?:van|vas) a )?(?:respond|contest|llam|avis|escrib|contact|comunic|confirm"
    r"|notific)\w*"
    r"|\bcuando (?:me |nos )?(?:dan|daran|van a dar) (?:(?:una|la|el|los|mis|mi)\s+)?"
    r"(?:respuesta|resultados?)\b"
    r"|\b(?:duracion|demora) del proceso\b"
)


# El tiempo de la propia tarea no es cuánto tarda el proceso: «¿cuánto tiempo tengo para hacer la prueba?»,
# «¿cuánto tiempo me queda?» nombran la tarea o el tiempo de la persona, sin un aviso de la empresa como verbo
# de la pregunta («en cuánto tiempo me responden de la prueba», «cuánto tengo que esperar») (QA-014-30).
TIEMPO_DE_LA_TAREA = re.compile(
    rf"\b{_NOMBRES_ACTIVIDAD}\b"
    r"|\bcuanto tiempo (?:(?:me|nos) )?(?:tengo|tendre|tendria|tenemos|tendremos|queda|quedan|dan|daran)\b"
)


def _es_duracion(clausula: str) -> bool:
    return bool(DURACION.search(clausula)) and not (
        TIEMPO_DE_LA_TAREA.search(clausula) and not re.match(_AVISO_EN_LA_PREGUNTA, clausula)
    )


def _pide_otro_asunto(tema: str, clausula: str) -> bool:
    """¿La cláusula (normalizada) pregunta por otro asunto que puede tener ese dato (AJENOS) o por cuánto
    tarda el proceso (DURACION, no el tiempo de la propia tarea), sin nombrar expresamente la vacante?"""
    otro = any(asunto.search(clausula) for asunto in AJENOS.get(tema, ())) or _es_duracion(clausula)
    return otro and not nombra_la_vacante(clausula)


def _deja_en_la_vacante(tema: str, clausula: str) -> bool:
    """¿La cláusula, sin otro asunto para ese dato, nombra la vacante o la tarea de la etapa? «¿Y el
    puesto?», «¿y la prueba?» (para su plazo) piden el dato aunque otra cláusula lo nombre para otro
    asunto."""
    nombra = VACANTE_NOMBRADA.search(clausula) or nombra_la_vacante(clausula) or ACTIVIDAD.search(clausula)
    return bool(nombra) and not _pide_otro_asunto(tema, clausula)


def responde_otra_duda(texto_libre: str, faq: dict) -> bool:
    """Punto 10 y AC-07 ante una DUDA que también pide un dato de EX: ¿la FAQ elegida se entrega tal cual, en
    su propio bloque, junto al hecho de EX? Sí, siempre que sea del proceso (no de vacante, hechos_de_la_faq),
    sea cual sea la redacción de la persona y aunque la red no reconozca qué parte responde (decisión del
    usuario: confiar en las FAQ que cumplen la norma; QA-014-12/15/19/21/24/25/26). El texto ya no decide."""
    del texto_libre
    return not hechos_de_la_faq(faq)


# FAQ «de vacante» o «del proceso» (punto 33, AC-33). Decisión del usuario: las FAQ «Postulantes de EX» son
# dudas generales del proceso y se confía en las que cumplen esa norma. Se clasifica cada FAQ por su texto
# aprobado (pregunta y respuesta), de forma determinista, sin mirar la redacción de la persona. Es «de
# vacante» solo si:
# (i) su respuesta tiene un marcador explícito de un dato del trabajo con su valor: «el puesto / los puestos
#     es / son…», «se trabaja…», «trabajas de / los / en…», trabajar desde casa o remoto, «el horario de
#     trabajo / del puesto es…», «el horario laboral es…», un posesivo de la persona con su valor («tu horario
#     / sede / sueldo / contrato / jornada es / será…», «tu horario laboral / centro de labores será…») o un
#     importe de sueldo. Nombrar el dato sin su valor no basta («Cada vacante tiene sus propios requisitos»,
#     QA-014-29); o
# (ii) su pregunta pide directamente un dato de la vacante (o pregunta por el trabajo) sin nombrar otro
#     asunto del proceso: «¿Cuál es el horario?», «¿Cuánto pagan?», «¿Es remoto?», «¿Qué tipo de
#     contrato?», «¿Cómo son los puestos?».
# Cualquier otra es «del proceso» y se entrega tal cual. Una subordinada («si / cuando trabajas…»), otro
# asunto (la entrevista, la capacitación…) o un valor suelto sin marcador no la hacen de vacante. Lo que
# afirma una FAQ de vacante son los datos de la ficha (CAMPOS) o los plazos de la prueba.
TEMAS_DE_LA_FAQ = frozenset({*CAMPOS, "plazos"})
# Los valores de un dato que se reconocen en el texto sin tildes y con sus signos: una hora y un importe.
HORA = re.compile(
    r"\b\d{1,2}[:.h][0-5]\d\b|\b\d{1,2} ?(?:am|pm|a\. ?m\.?|p\. ?m\.?|hrs?)(?![a-z])|\ba las \d{1,2}\b"
    r"|\b(?:de|desde) (?:las )?\d{1,2} (?:a|hasta) (?:las )?\d{1,2}\b(?! ?(?:dias|semanas|meses|anos|horas))"
)
IMPORTE = re.compile(r"\bs/\.? ?\d|\$ ?\d|\b(?:usd|us\$) ?\d|\b(?:soles|dolares)\b")
# Atender, la atención o abrir la oficina («¿Qué días abren?») son de la atención, no del trabajo.
ATENCION = re.compile(r"\batend\w*|\batencion\b|\babr(?:en|imos)\b")
# Un importe es un costo, no un sueldo, si la FAQ habla de lo que cuesta algo.
COSTO = re.compile(r"\bcuest(?:a|an)\b|\bcostos?\b|\bprecios?\b|\bgratu\w*|\bgratis\b|\btarifas?\b")
# Un rango de días también es un valor del horario: los nombres («lunes a viernes»), tres letras («lun-vie»,
# «lun. a sáb.») o la inicial en mayúscula («L-V», «de L a S») (QA-014-14).
_DIA_RANGO = r"(lunes|martes|miercoles|jueves|viernes|sabados?|domingos?|lun|mar|mie|jue|vie|sab|dom)\.?"
RANGO_DIAS = re.compile(
    r"\b" + _DIA_RANGO + r"(?:\s+(?:a|al|hasta(?: el)?)\s+|\s*[-–]\s*)" + _DIA_RANGO + r"(?![a-z])"
)
# Las iniciales solo son días con un rango claro (desde el lunes: «L-V», «L a S»; o «de M a S») o si la
# oración o su pregunta hablan de días, horario o semana. Nunca junto a unas tallas o prendas («en tallas S-M
# y L», «polos S-M»), si la pregunta trata de tallas o del uniforme («¿Dan uniforme para trabajar?») ni en una
# serie de más de dos letras («S-M-L») (QA-014-18).
RANGO_INICIALES = re.compile(
    r"(?<![\w/][-–])(?<![\w/])(?P<de>\b[dD]e\s+)?([LMXJVSD])\.?(?:\s+(?:a|al)\s+|\s*[-–]\s*)([LMXJVSD])\.?"
    r"(?![\w/])(?!\s*[-–]\s*\w)"
)
CONTEXTO_DIAS = re.compile(r"\b(?:dias?|horarios?|semanas?|semanal\w*|turnos?|jornadas?)\b")
_TALLAS = (
    r"(?:tallas?|tamanos?|medidas?|uniformes?|polos?|poleras?|camisas?|chalecos?|zapatos?|botas?|xs|xl|xxl)"
)
TALLAS = re.compile(r"\b" + _TALLAS + r"\b")
TALLAS_ANTES = re.compile(r"\b" + _TALLAS + r"(?:\s+\w+){0,2}\s*$")
INICIALES = {
    "L": "lunes",
    "M": "martes",
    "X": "miercoles",
    "J": "jueves",
    "V": "viernes",
    "S": "sabado",
    "D": "domingo",
}
# Un aviso o una publicación tampoco es el horario: «Te llamamos de lunes a viernes», «¿Qué días salen nuevas
# vacantes?».
AVISO = re.compile(
    r"\b(?:llam|escrib|respond|contest|comunic|contact|avis|notific|envi|publica|revis|atend)\w*"
    r"|\bsal(?:e|en|dra|dran)\s+(?:(?:las|los|nuevas?|nuevos|mas|otras?|otros)\s+)*"
    r"(?:vacantes?|convocatorias?|ofertas?|puestos?|plazas?)\b"
)


def _rangos_dias(texto_libre: str, contexto: str = "") -> list[tuple[str, str]]:
    """Los rangos de días que nombra un texto, con el nombre completo de cada extremo. `contexto` es la
    pregunta de la FAQ (normalizada), que también dice si se habla de días o de tallas."""
    completo = {d[:3]: d for d in ("lunes", "martes", "miercoles", "jueves", "viernes", "sabado", "domingo")}
    rangos = [(completo[a[:3]], completo[b[:3]]) for a, b in RANGO_DIAS.findall(_sin_tildes(texto_libre))]
    if TALLAS.search(contexto):
        return rangos
    con_mayusculas = _con_mayusculas(texto_libre)
    dias = bool(CONTEXTO_DIAS.search(f"{normalizar(texto_libre)} {contexto}"))
    return rangos + [
        (INICIALES[m[2]], INICIALES[m[3]])
        for m in RANGO_INICIALES.finditer(con_mayusculas)
        if (dias or m[2] == "L" or m["de"])
        and not TALLAS_ANTES.search(normalizar(con_mayusculas[: m.start()]))
    ]


# Otros asuntos del proceso para una FAQ: otro acto (la entrevista, la capacitación…), una actividad de la
# etapa (la prueba), la atención, la convocatoria, un trámite o un aviso. En su pregunta, también sin
# determinante («¿Qué días hay entrevistas?», QA-014-16).
ASUNTOS_DEL_VALOR = (EVENTO, ACTIVIDAD, ATENCION, CONVOCATORIA, TRAMITE_CONTRATO, AVISO)
ASUNTOS_SUELTOS = (EVENTO_SUELTO, ACTIVIDAD_SUELTA)
OTROS_ASUNTOS = (*ASUNTOS_DEL_VALOR, *ASUNTOS_SUELTOS)
# El plazo de la prueba es de EX: la prueba no es otro asunto para él, la entrevista o la convocatoria sí.
ASUNTOS_DEL_PLAZO = (EVENTO, CONVOCATORIA, TRAMITE_CONTRATO, EVENTO_SUELTO)


# Un lugar de trabajo como valor: «Todos los puestos son en San Isidro», «Trabajarás en la sede de
# Miraflores», «Tu sede será la de Miraflores». Se lee con sus mayúsculas (sin tildes): un nombre propio o un
# sitio con su nombre, tras un verbo de lugar; no un canal digital ni un requisito («experiencia en
# Excel»).
_SITIO = r"(?:distrito|sedes?|ciudad|provincia|zona|local|oficinas?|region|departamento)"
LUGAR = re.compile(
    r"(?i:\b(?:es|son|sera|seran|queda|quedan|esta|estan|ubica|ubican|ubicad[oa]s?|trabaj\w*|labor\w*)\s+en\s+"
    r"(?:(?:el|la|los|las|nuestra|nuestro|nuestras|nuestros)\s+)?)"
    # Un sitio solo es un valor con su nombre propio: «en la sede de Miraflores», no «en la oficina más
    # cercana» (QA-014-33).
    r"(?:(?i:" + _SITIO + r"\s+(?:de\s+)?))?[A-ZÑ]\w+"
    # «Tu sede será la de Miraflores» (QA-014-22).
    r"|(?i:\b"
    + _SITIO
    + r"\s+(?:es|son|sera|seran|seria|queda|quedara)\s+(?:la|el|las|los)\s+de\s+)[A-ZÑ]\w+"
)
NO_LUGAR = re.compile(
    r"\b(?:portal|enlace|link|correo|whatsapp|web|pagina|plataforma|app|aplicacion|mis procesos|linea"
    r"|experiencia|conocimientos?|manejo|dominio|estudios|titulo|cursos?|carrera|bachiller|certificad\w*)\b"
)
# Los nombres de lugar, para comparar con la ubicación que publica EX: «En nuestra sede de Miraflores» →
# «Miraflores»; «son en San Juan de Lurigancho» → «San Juan de Lurigancho»; «en Arequipa y Trujillo», los dos.
_NOMBRE = r"[A-ZÑ]\w+(?:\s+(?:(?i:de|del|la|las|los)\s+)?[A-ZÑ]\w+)*"
NOMBRE_LUGAR = re.compile(
    r"(?i:\ben\s+(?:(?:el|la|los|las|nuestra|nuestro|nuestras|nuestros)\s+)?(?:"
    + _SITIO
    + r"\s+)?(?:de\s+)?)"
    r"(" + _NOMBRE + r"(?:(?:\s*,\s*|\s+(?i:y|e|o)\s+)" + _NOMBRE + r")*)"
)


def _con_mayusculas(texto_libre: str) -> str:
    """Sin tildes, pero con sus mayúsculas: «San Isidro» sigue siendo un nombre propio."""
    return "".join(
        c for c in unicodedata.normalize("NFD", texto_libre or "") if unicodedata.category(c) != "Mn"
    )


def _oraciones(texto_libre: str) -> list[str]:
    """Las oraciones de un texto sin cortar «S/. 3 000», «8:00» ni «3.000»."""
    return [o for o in re.split(r"(?<=[.!?;])\s+(?=[A-ZÁÉÍÓÚÑ¿¡])|\n+", texto_libre or "") if o.strip()]


def _partes_faq(faq: dict) -> tuple[str, list[str], str]:
    contenido = faq.get("contenido") or {}
    return (
        str((contenido.get("facts") or {}).get("pregunta") or ""),
        [str(p) for p in contenido.get("palabras") or []],
        str(contenido.get("respuesta") or ""),
    )


# (i) Marcadores explícitos de un dato del trabajo, en la oración en minúsculas sin tildes y con sus signos
# (_alineado): trabajar conjugado con su complemento («se trabaja los sábados», «trabajas de 9:00 a 18:00»,
# «trabajarás en la sede…», «empiezas a trabajar de lunes a viernes»), trabajar desde casa o remoto, el dato
# pegado a la vacante con su verbo («el horario de trabajo es…»), el posesivo de la persona con su verbo («tu
# horario será…») y la vacante como sujeto (VACANTE_SUJETO: «los puestos son…», «el puesto paga…»).
_TRABAJA_CON_VALOR = (
    r"(?:se\s+trabaja|trabaj(?:a|an|as|amos|ara|aras|aran|aremos|are|aria|arias|arian)"
    r"|labor(?:a|an|as|amos|ara|aras|aran)"
    r"|(?:empiezas|empiezan|empieza|empezaras|empezaran|empezara|comienzas|comienzan|comienza|comenzaras"
    r"|comenzaran|comenzara|pasas|pasan|pasaras|pasaran|vas|van|iras|iran)\s+a\s+trabajar)"
)
_ES = (
    r"\s+(?:es|son|sera|seran|seria|serian|esta|estan|estara|estaran|queda|quedara|va\s+a\s+ser|incluye"
    r"|incluyen|incluira|incluiran)\b"
)
# El dato de un posesivo de la persona, con su tema. «Laboral» o «de trabajo / de labores» detrás también lo
# liga al trabajo: «tu horario laboral», «tu jornada laboral», «tu centro de labores» (QA-014-28).
_LABORAL = r"(?:laborales|laboral|laborables|de\s+(?:trabajo|labores|labor))"
DATO_DEL_POSESIVO = {
    "horario": r"horarios?|jornadas?|turnos?|dias\s+" + _LABORAL + r"|hora\s+de\s+(?:entrada|salida)",
    "remuneracion": r"sueldos?|salarios?|remuneracion(?:es)?|pago",
    "tipoContrato": r"contratos?",
    "modalidad": r"modalidad",
    "ubicacion": r"sedes?|distritos?|ubicacion|direccion|(?:lugar|centro)\s+" + _LABORAL,
    "requisitos": r"requisitos?",
    "responsabilidades": r"funciones|responsabilidades",
    "beneficios": r"beneficios?",
}
MARCADORES = (
    # Con palabras en medio antes del valor: «trabajas siempre de lunes a viernes», «trabajarás 100 % remoto»
    # (QA-014-35).
    re.compile(r"\b" + _TRABAJA_CON_VALOR + r"\b"),
    re.compile(
        r"\btrabaj\w*\s+(?:(?:desde|en)\s+(?:la\s+|mi\s+|tu\s+|su\s+)?casa|remot[oa]s?|a\s+distancia"
        r"|home\s+office)\b"
    ),
    re.compile(DATO_DE_LA_VACANTE.pattern + _ES),
    # «El horario laboral es…», «el centro de labores será…», como «el horario de trabajo es…».
    re.compile(r"\b(?:horarios?|jornadas?|turnos?|dias|lugar|centro|sedes?)\s+" + _LABORAL + _ES),
    # «Los beneficios incluyen / son…», como «tus beneficios incluyen…»: solo con un beneficio concreto.
    re.compile(r"\b(?:los|el)\s+beneficios?" + _ES),
)
_DATOS_DEL_POSESIVO = "|".join(rf"(?P<{tema}>{dato})" for tema, dato in DATO_DEL_POSESIVO.items())
POSESIVO = re.compile(r"\btus?\s+(?:" + _DATOS_DEL_POSESIVO + r")(?:\s+" + _LABORAL + r")?" + _ES)
# (i) Tras un marcador, también el posesivo, solo cuenta un VALOR concreto del dato, en la misma oración
# (QA-014-29/32/33/34): uno de las listas cerradas de cada dato (_valores_concretos). Cualquier otra palabra
# no es un valor y deja la FAQ en el proceso: nombrar el dato sin valor remite a la ficha de cada vacante
# («Cada vacante tiene sus propios requisitos», «Cada puesto tiene su propio horario y sueldo») y lo que se
# dice del trámite tampoco es un valor («Tu contrato será enviado a tu correo», «Tu contrato es digital», «tu
# pago es por depósito en cuenta», «Tu sede será la más cercana a tu domicilio», «Tu horario está sujeto a
# cambios»).
#
# Las listas que se reconocen solas, además de una hora o un rango de días (HORA, _rangos_dias), un importe
# de sueldo (_sueldo), un lugar nombrado (LUGAR) y las clases de la modalidad y del tipo de contrato
# (CATEGORIAS): los días o la jornada de trabajo y los turnos; el pago con su periodo, el sueldo mínimo y las
# comisiones con su número; los beneficios concretos.
_TURNOS = (
    r"(?:manana|tarde|noche|rotativ[oa]s?|partid[oa]s?|corrid[oa]s?|nocturn[oa]s?|diurn[oa]s?|flexibles?)"
)
_PERIODO_DEL_PAGO = (
    r"(?:al mes|por mes|mensual(?:es)?|a la quincena|por quincena|quincenal(?:es)?|a la semana|por semana"
    r"|semanal(?:es)?|al dia|por dia|diari[oa]s?|por hora|la hora)"
)
VALORES = {
    "horario": re.compile(
        rf"{_DIAS_DEL_TRABAJO}|{_JORNADA}|\b(?:turnos?|horarios?|jornadas?)\s+(?:de\s+(?:la\s+)?)?{_TURNOS}\b"
        r"|\b\d+ horas (?:semanales|diarias|al dia|a la semana|por semana|por dia)\b"
    ),
    "remuneracion": re.compile(
        rf"\b\d+(?:[ .,]\d+)*\s+(?:(?:soles|dolares)\s+)?{_PERIODO_DEL_PAGO}\b"
        r"|\b(?:sueldo|salario|remuneracion)\s+minim[oa](?:\s+vital)?\b|\brmv\b"
        r"|\bcomision(?:es)?\s+(?:(?:de|del|hasta|el)\s+)*\d|\b\d+\s+(?:de\s+)?comision"
    ),
    "beneficios": re.compile(
        r"\b(?:eps|cts|essalud|sctr|gratificacion(?:es)?|utilidades|asignacion familiar|vacaciones|bonos?"
        r"|bonificacion(?:es)?|alimentacion|refrigerios?)\b|\bmovilidad\b(?! propia)"
        r"|\b(?:beneficios?|los) de ley\b"
        r"|\bseguro (?:medico|de salud|de vida|social|contra accidentes|complementario)\b"
        r"|\b(?:tienen|tiene|dan|damos|hay|ofrecen|ofrecemos|incluye|incluyen|con) (?:seguro|comida)\b"
    ),
}
# El dato con su verbo («tu horario será…», «los requisitos del puesto son…», «tus beneficios incluyen…»).
DATO_CON_PREDICADO = re.compile(
    r"\b(?:"
    + _DATOS_DEL_POSESIVO
    + r")(?:\s+"
    + _LABORAL
    + r")?(?:"
    + DE_LA_VACANTE.pattern
    + r")?\s+(?:es|son|sera|seran|seria|serian|va\s+a\s+ser|incluye|incluyen|incluira|incluiran|como)\b"
)
# Las listas que solo cuentan tras su dato con su verbo, porque solas son ambiguas («mañana te llamamos», «es
# seguro que…», «según tu experiencia»): «Tu horario será partido» o «flexible», «tu turno es de noche», «tus
# días laborales son los sábados», «tu sueldo será el mínimo», «tu contrato será por 3 meses», «tus
# beneficios incluyen seguro», «los requisitos del puesto son secundaria completa y Excel». Cuentan en
# cualquier lugar de lo que sigue en la misma oración, también con palabras en medio («tu horario será
# siempre rotativo», «tu contrato será inicialmente por 3 meses», «tus beneficios incluyen también seguro»,
# QA-014-35), salvo tras un participio, que dice qué se hace con el dato y no cómo es («Tu horario será
# coordinado mañana…», «Tus beneficios serán explicados en el almuerzo de bienvenida»).
_VALORES_DEL_DATO = {
    "horario": rf"(?:turnos?\s+(?:de\s+(?:la\s+)?)?)?{_TURNOS}"
    r"|lunes|martes|miercoles|jueves|viernes|sabados?|domingos?|fines? de semana",
    "remuneracion": r"minim[oa](?: vital)?|rmv",
    # La duración del contrato con su preposición: «por 3 meses», «de 6 meses»; no «llega en 2 días».
    "tipoContrato": r"(?:por|de|a|durante) \d+ (?:dias|semanas|meses|mes|anos|ano)",
    "beneficios": r"seguro|comida|almuerzos?|desayunos?",
    "requisitos": r"secundaria|primaria|estudios|tecnic[oa]s?|universitari[oa]s?|bachiller\w*"
    r"|titul(?:o|ad[oa])s?|egresad[oa]s?|experiencia|dni|carne|carnet|mayor(?:es)? de|edad|excel|word"
    r"|office|ofimatica|computacion|ingles|licencias?|brevete|disponibilidad|certificad\w*|antecedentes"
    r"|vacunad[oa]s?|cv|curriculum|conocimientos?|manejo",
}
VALORES_DEL_DATO = {
    tema: re.compile(r"\b(?:" + valores + r")\b") for tema, valores in _VALORES_DEL_DATO.items()
}
PARTICIPIO = re.compile(r"\b[a-zñ]{2,}(?:ad|id)(?:o|a|os|as)\b")
# Las funciones, tareas en infinitivo al empezar lo que se dice de ellas (no es una lista cerrada): «Tus
# funciones serán atender llamadas y registrar pedidos»; no «serán explicadas», «son por definir» ni «son las
# de tu puesto».
FUNCIONES = re.compile(r"(?:(?:el|la|los|las)\s+)?(?!(?:ser|estar|haber|tener)\b)[a-zñ]{2,}(?:ar|er|ir)\b")


def _valor_del_dato(tema: str, resto: str) -> bool:
    """¿Lo que sigue al dato con su verbo, en la misma oración (normalizado), da un valor de su lista?"""
    if tema == "responsabilidades":
        return bool(FUNCIONES.match(resto))
    return any(not PARTICIPIO.search(resto[: m.start()]) for m in VALORES_DEL_DATO[tema].finditer(resto))


# La ubicación tras su dato es un lugar nombrado tras «en» (NOMBRE_LUGAR, en _valores_concretos): «Tu sede
# será asignada en Miraflores»; no «Tu sede será la más cercana a tu domicilio».

# Un marcador dentro de una subordinada no cuenta: «Si trabajas de día, …», «cuando trabajas en
# Miraflores», «el día que trabajas…». Se mira con sus tildes: «Sí, trabajas de lunes a viernes» no es una
# subordinada.
SUBORDINADA_DELANTE = re.compile(
    r"(?:^|\W)(?:si|cuando|mientras|apenas|aunque|porque|que|en\s+cuanto)\s+"
    r"(?:(?:ya|tú|tu|usted|ustedes|no|recién|recien|aún|aun|todavía|todavia|se|te)\s+)*$"
)
# (ii) Una pregunta por los días también pide el horario («¿Qué días hay que ir?»).
QUE_DIAS = re.compile(r"\bque dias\b")


def _alineado(texto_libre: str) -> str:
    """Minúsculas sin tildes, carácter por carácter: la misma longitud que el texto, con sus signos."""
    return "".join(unicodedata.normalize("NFD", c.lower())[0] for c in texto_libre)


def _sueldo(texto_libre: str) -> bool:
    """Un importe que no es lo que cuesta algo («Cuesta S/ 50»)."""
    return bool(IMPORTE.search(_sin_tildes(texto_libre)) and not COSTO.search(normalizar(texto_libre)))


def _valores_concretos(texto_libre: str, pregunta: str) -> set[str]:
    """Los datos de la ficha a los que un texto da un valor de su lista cerrada (QA-014-29/33/34): una hora
    o un rango de días, los días, la jornada o el turno de trabajo (horario), un importe o el pago con su
    periodo (sueldo), un lugar nombrado (ubicación), una modalidad, un tipo de contrato o un beneficio
    concreto (VALORES, CATEGORIAS) y, tras el dato con su verbo, los valores que solos son ambiguos
    (VALORES_DEL_DATO).
    No basta nombrar el dato ni decir algo de él que no está en su lista. `pregunta` (normalizada) dice si se
    habla de días o de tallas."""
    plano = normalizar(texto_libre)
    temas = {tema for tema, patron in VALORES.items() if patron.search(plano)}
    # Con sus signos: «…su propio horario, como verás en el portal» no dice cómo es el horario.
    con_signos = _sin_tildes(texto_libre)
    con_mayusculas = _con_mayusculas(texto_libre)
    for m in DATO_CON_PREDICADO.finditer(con_signos):
        resto = normalizar(con_signos[m.end() :])
        for tema, dato in m.groupdict().items():
            if not dato:
                continue
            if tema in VALORES_DEL_DATO or tema == "responsabilidades":
                valor = _valor_del_dato(tema, resto)
            else:
                valor = tema == "ubicacion" and bool(NOMBRE_LUGAR.search(con_mayusculas[m.end() :]))
                valor = valor and not NO_LUGAR.search(resto)
            if valor:
                temas.add(tema)
    if HORA.search(con_signos) or _rangos_dias(texto_libre, pregunta):
        temas.add("horario")
    if _sueldo(texto_libre):
        temas.add("remuneracion")
    if LUGAR.search(_con_mayusculas(texto_libre)) and not NO_LUGAR.search(plano):
        temas.add("ubicacion")
    return temas | {tema for tema, clases in CATEGORIAS.items() if _clases(texto_libre, clases)}


def _de_la_respuesta(oracion: str, pregunta: str) -> set[str]:
    """(i) Los datos del trabajo que una oración de la respuesta afirma con un marcador explícito fuera de una
    subordinada: los valores concretos desde el marcador hasta el final de la oración (no los de otro asunto
    que van antes: «La capacitación es de 9:00 a 13:00 y luego trabajas en la sede de Miraflores»; no el dato
    nombrado sin valor, QA-014-29), también tras el posesivo («Tu contrato será enviado…» o «Tu contrato es
    digital…» no dan ningún valor, QA-014-32/33). Tras el posesivo solo cuentan los valores de su propio
    dato: «Tu contrato es virtual y lo firmas en línea» habla de la firma, no de la modalidad (QA-014-33). Un
    importe de sueldo es su propio marcador, salvo que la pregunta hable de un costo."""
    texto = unicodedata.normalize("NFC", oracion)
    base = _alineado(texto)
    marcas = [m for patron in (*MARCADORES, POSESIVO) for m in patron.finditer(base)]
    marcas += [m for m in VACANTE_SUJETO.finditer(base) if not _ANTES_COMPLEMENTO.search(base[: m.start()])]
    temas = set()
    for marca in marcas:
        if SUBORDINADA_DELANTE.search(texto[: marca.start()].lower()):
            continue
        valores = _valores_concretos(texto[marca.start() :], pregunta)
        if marca.re is POSESIVO:
            valores &= {tema for tema, dato in marca.groupdict().items() if dato}
        temas |= valores
    if _sueldo(texto) and not COSTO.search(pregunta):
        temas.add("remuneracion")
    return temas


def _de_la_pregunta(pregunta: str) -> tuple[set[str], bool]:
    """(ii) Los datos que pide directamente la pregunta aprobada sin nombrar otro asunto, y si pregunta por el
    trabajo: un dato de su ficha, la vacante («¿Cómo son los puestos?») o trabajar conjugado («¿Cuándo se
    trabaja?»). Entonces los valores de su respuesta, en las oraciones sin otro asunto, son de la vacante."""
    plano = normalizar(pregunta)
    pedidos = {tema for tema, patron in PATRONES_HECHO if tema in TEMAS_DE_LA_FAQ and patron.search(plano)}
    if QUE_DIAS.search(plano) or HORA.search(_sin_tildes(pregunta)) or _rangos_dias(pregunta):
        pedidos.add("horario")
    pedidos = {
        tema
        for tema in pedidos
        if not any(a.search(plano) for a in (ASUNTOS_DEL_PLAZO if tema == "plazos" else OTROS_ASUNTOS))
    }
    otro = any(asunto.search(plano) for asunto in OTROS_ASUNTOS)
    del_trabajo = bool(pedidos & CAMPOS.keys()) or (
        not otro and bool(VACANTE_NOMBRADA.search(plano) or TRABAJA.search(plano))
    )
    return pedidos, del_trabajo


def _valor_pedido(tema: str, oracion: str) -> bool:
    """El dato que pide la pregunta hace de dato para su respuesta: un valor de su lista cerrada cuenta sin
    repetirlo («¿Qué requisitos piden?» → «Secundaria completa y DNI.», «¿Dónde se trabaja?» → «En nuestra
    sede de Miraflores.»). Las funciones no tienen lista cerrada."""
    plano = normalizar(oracion)
    if tema == "ubicacion":
        return bool(NOMBRE_LUGAR.search(_con_mayusculas(oracion))) and not NO_LUGAR.search(plano)
    return tema in VALORES_DEL_DATO and _valor_del_dato(tema, plano)


def hechos_de_la_faq(faq: dict) -> list[str]:
    """Los datos de una vacante que afirma una FAQ «de vacante» (TEMAS_DE_LA_FAQ, en el orden de
    PATRONES_HECHO); vacío si es «del proceso». Un dato de la ficha solo cuenta con un valor de su lista
    cerrada en la respuesta (_valores_concretos): tras un marcador explícito en la misma oración (i) o, si la
    pregunta es del trabajo (ii), en una oración sin otro asunto. Pedir el dato sin que la respuesta dé un
    valor no la hace de vacante: «¿Dónde veo el horario?» → «En el portal…» se entrega (QA-014-36). El
    plazo de la prueba, que no tiene lista, cuenta con solo pedirlo. Las palabras clave solo sirven para
    encontrar la FAQ."""
    pregunta, _, respuesta = _partes_faq(faq)
    contexto = normalizar(pregunta)
    pedidos, del_trabajo = _de_la_pregunta(pregunta)
    temas = pedidos - CAMPOS.keys()
    for oracion in _oraciones(respuesta):
        temas |= _de_la_respuesta(oracion, contexto)
        if del_trabajo and not any(asunto.search(normalizar(oracion)) for asunto in ASUNTOS_DEL_VALOR):
            temas |= _valores_concretos(oracion, contexto)
            temas |= {tema for tema in pedidos if _valor_pedido(tema, oracion)}
    return [tema for tema in _en_orden(temas) if tema in TEMAS_DE_LA_FAQ]


# ¿Lo que afirma la FAQ es lo mismo que publica EX para la postulación elegida? Entonces no la contradice y
# no se registra nada (QA-014-03). Se comparan valores normalizados: horas, días (con sus rangos y los fines
# de semana) y jornada, importes, los nombres de lugar y las categorías de la modalidad y del tipo de
# contrato. Un campo que EX no publica (o un sueldo oculto: NO_PUBLICADO sin texto), un plazo o un texto
# libre que no se puede comparar con seguridad cuentan como contradicción: manda EX.
DIAS = ("lunes", "martes", "miercoles", "jueves", "viernes", "sabado", "domingo")
_DIA = "(" + "|".join(DIAS) + ")s?"
JORNADAS = {
    "parcial": r"\bpart[ -]?time\b|\bmedio tiempo\b|\btiempo parcial\b",
    "completa": r"\bfull[ -]?time\b|\btiempo completo\b",
}
_MERIDIANO = r"(a\.? ?m\.?|p\.? ?m\.?)"
HORAS_VALOR = (
    re.compile(r"\b(\d{1,2})[:.h]([0-5]\d)\b\s*" + _MERIDIANO + "?"),
    re.compile(r"\b(\d{1,2})()\s*" + _MERIDIANO + r"(?![a-z])"),
    re.compile(
        r"\b(?:de|desde|a|hasta|las)\s+(\d{1,2})()()\b"
        r"(?!\s*(?:[:.h]\d|[ap]\.? ?m(?![a-z])|dias|semanas|meses|anos|horas|minutos))"
    ),
)
IMPORTE_VALOR = re.compile(r"\d{1,3}(?:[ .,]\d{3})+(?:[.,]\d{1,2})?(?!\d)|\d+(?:[.,]\d{1,2})?(?!\d)")
PERIODOS = {
    "mes": r"\bal mes\b|\bmensual\w*|\bpor mes\b",
    "quincena": r"\bquincena\w*|\bquincenal\w*",
    "semana": r"\bsemanal\w*|\bpor semana\b|\ba la semana\b",
    "dia": r"\bpor dia\b|\bdiari[oa]s?\b|\bal dia\b",
    "hora": r"\bpor hora\b|\bla hora\b",
}
MONEDAS = {"soles": r"\bs/|\bsoles?\b|\bpen\b", "dolares": r"\$|\bdolares\b|\busd\b"}
CATEGORIAS = {
    "modalidad": {
        "presencial": r"\bpresencial(?:es)?\b",
        "remoto": r"\bremot[oa]s?\b|\bvirtual(?:es)?\b|\bteletrabajo\b|\bhome ?office\b"
        r"|\bdesde (?:la |mi |tu |su )?casa\b|\ben (?:la |mi |tu |su )?casa\b|\ba distancia\b",
        "hibrido": r"\bhibrid[oa]s?\b|\bsemipresencial(?:es)?\b|\bmixt[oa]\b",
    },
    "tipoContrato": {
        "indefinido": r"\bindefinid\w*|\bindeterminad\w*|\bpermanentes?\b",
        "temporal": r"\btemporal(?:es)?\b|\bplazo (?:fijo|determinado)\b|\ba plazo\b(?! indeterminado)"
        r"|\bpor (?:temporada|obra"
        r"|necesidad|suplencia)\b",
        "planilla": r"\bplanilla\b",
        "honorarios": r"\bhonorarios\b|\blocacion\b",
        "cas": r"\bcas\b",
        "practicas": r"\bpracticas?\b|\bpracticantes?\b|\bmodalidad formativa\b",
    },
}


def _horas(texto_libre: str) -> set[str]:
    plano = _sin_tildes(texto_libre)
    horas = set()
    for patron in HORAS_VALOR:
        for m in patron.finditer(plano):
            hora, minutos, meridiano = int(m.group(1)), int(m.group(2) or 0), (m.group(3) or "")[:1]
            if meridiano == "p" and hora < 12:
                hora += 12
            elif meridiano == "a" and hora == 12:
                hora = 0
            horas.add(f"{hora}:{minutos:02d}")
    return horas


def _importe(numero: str) -> str:
    """«S/ 3 000», «3,000», «3.000» → «3000»; «1,200.50» → «1200.50»."""
    entero, decimales = re.fullmatch(r"(.*?)(?:[.,](\d{1,2}))?", numero).groups()
    valor = str(int(re.sub(r"\D", "", entero) or 0))
    return f"{valor}.{decimales.ljust(2, '0')}" if decimales and int(decimales) else valor


def _clases(texto_libre: str, clases: dict[str, str]) -> set[str]:
    plano = _sin_tildes(texto_libre)
    return {clase for clase, patron in clases.items() if re.search(patron, plano)}


def _dias(texto_libre: str) -> set[str]:
    """Los días de trabajo que nombra un texto: «de lunes a viernes» (o «L-V», «lun. a vie.») son los cinco;
    los fines de semana, sábado y domingo."""
    plano = normalizar(texto_libre)
    dias = {d for d in re.findall(r"\b" + _DIA + r"\b", plano)}
    for desde, hasta in _rangos_dias(texto_libre):
        i, j = DIAS.index(desde), DIAS.index(hasta)
        dias |= {DIAS[k % 7] for k in range(i, j + 1 if j >= i else j + 8)}
    if re.search(r"\bfines? de semana\b", plano):
        dias |= {"sabado", "domingo"}
    return dias


def _lugares(texto_libre: str) -> set[str]:
    return {
        normalizar(lugar)
        for lista in NOMBRE_LUGAR.findall(_con_mayusculas(texto_libre))
        for lugar in re.split(r"\s*,\s*|\s+(?:y|e|o)\s+", lista)
        if lugar.strip()
    }


def _mismo_valor(tema: str, dice_la_faq: str, dice_ex: str) -> bool:
    if tema == "horario":
        # Cada parte que la FAQ dice (horas, días, jornada) tiene que ser la de EX, y alguna tiene que decir.
        partes = [
            (_horas(dice_la_faq), _horas(dice_ex)),
            (_dias(dice_la_faq), _dias(dice_ex)),
            (_clases(dice_la_faq, JORNADAS), _clases(dice_ex, JORNADAS)),
        ]
        return any(de_la_faq for de_la_faq, _ in partes) and all(
            de_la_faq == de_ex for de_la_faq, de_ex in partes if de_la_faq
        )
    if tema == "ubicacion":
        # Los lugares que nombra la FAQ están en la ubicación de EX («San Isidro» en «Av. Rivera 123, San
        # Isidro»); otro lugar, o uno que EX no publica, la contradice.
        lugares, ex = _lugares(dice_la_faq), f" {normalizar(dice_ex)} "
        if lugares:
            return all(f" {lugar} " in ex for lugar in lugares)
    if tema == "remuneracion":
        importes = {_importe(n) for n in IMPORTE_VALOR.findall(_sin_tildes(dice_la_faq))}
        importes_ex = {_importe(n) for n in IMPORTE_VALOR.findall(_sin_tildes(dice_ex))}
        if not importes or importes != importes_ex:
            return False
        for clases in (PERIODOS, MONEDAS):
            de_la_faq, de_ex = _clases(dice_la_faq, clases), _clases(dice_ex, clases)
            if de_la_faq and de_ex and de_la_faq != de_ex:
                return False
        return True
    if tema in CATEGORIAS:
        clases = _clases(dice_la_faq, CATEGORIAS[tema])
        return bool(clases) and clases == _clases(dice_ex, CATEGORIAS[tema])
    return normalizar(dice_la_faq) == normalizar(dice_ex)


def coincide_con_ex(faq: dict, c: ContextoEX) -> bool:
    """¿Cada dato de la vacante que afirma la FAQ (hechos_de_la_faq) es el que EX publica para esta
    postulación? Solo se compara con un campo PUBLICADO: un sueldo oculto o un dato no publicado nunca
    coincide, y nada de esta comparación llega al postulante."""
    afirmados = hechos_de_la_faq(faq)
    respuesta = _partes_faq(faq)[2]
    for tema in afirmados:
        if tema not in CAMPOS:
            return False
        valor = getattr(c.vacante.ficha, tema)
        if valor.estado != "PUBLICADO" or not valor.texto or not _mismo_valor(tema, respuesta, valor.texto):
            return False
    return bool(afirmados)


def faq_por_comparar(faq: dict) -> dict:
    """Lo que hace falta de una FAQ aprobada para compararla con la postulación que se elija después (la
    pregunta pendiente, QA-014-13): su id, su pregunta y su respuesta. Nada de esto llega al postulante."""
    pregunta, _, respuesta = _partes_faq(faq)
    return {"id": str(faq.get("id")), "pregunta": pregunta, "respuesta": respuesta}


def faqs_por_comparar(guardadas) -> list[dict]:
    """Las FAQ de la pregunta pendiente (faq_por_comparar), con la forma de una FAQ para coincide_con_ex."""
    return [
        {
            "id": str(f["id"]),
            "contenido": {
                "respuesta": str(f.get("respuesta") or ""),
                "facts": {"pregunta": f.get("pregunta")},
            },
        }
        for f in guardadas or []
        if isinstance(f, dict) and f.get("id")
    ]


def texto_faq(faq: dict) -> str:
    """Pregunta, palabras clave y respuesta de una FAQ, cada una en su línea (frases distintas)."""
    contenido = faq.get("contenido") or {}
    partes = [
        str((contenido.get("facts") or {}).get("pregunta") or ""),
        *(str(p) for p in contenido.get("palabras") or []),
        str(contenido.get("respuesta") or ""),
    ]
    return "\n".join(partes)


NOMBRE_ACCION = {
    "EVALUACION_INICIAL": "evaluación inicial",
    "PRUEBA_PUESTO": "prueba del puesto",
    "CUESTIONARIO_TECNICO": "cuestionario técnico",
    "SIMULACION": "simulación",
    "VALIDACION": "validación",
    "OTRA": "actividad",
}


def _participio(femenino: bool, plural: bool, raiz: str = "publicad") -> str:
    return raiz + ("a" if femenino else "o") + ("s" if plural else "")


def campo_ausente(nombre: str, estado: str, vacante: str) -> str:
    """Un dato que EX no publica, dicho tal cual: ni «No te entendí» ni una cifra de otra vacante."""
    _, _, sujeto, femenino, plural = CAMPOS[nombre]
    verbo = "están" if plural else "está"
    if estado == "NO_APLICA":
        return f"{sujeto} no {'aplican' if plural else 'aplica'} en *{vacante}*."
    if estado == "POR_DEFINIR":
        return f"{sujeto} de *{vacante}* {verbo} por definirse. Si quieres, puedes consultarlo con el equipo."
    return (
        f"{sujeto} de *{vacante}* aún no {verbo} {_participio(femenino, plural)}. "
        "Si quieres, puedes consultarlo con el equipo."
    )


def _campo(c: ContextoEX, nombre: str) -> str:
    valor = getattr(c.vacante.ficha, nombre)
    emoji, titulo, *_ = CAMPOS[nombre]
    if valor.estado == "PUBLICADO":
        return f"{emoji} *{titulo}*\n{valor.texto}"
    return campo_ausente(nombre, valor.estado, c.vacante.titulo)


def _publicado(c: ContextoEX, nombre: str) -> str | None:
    valor = getattr(c.vacante.ficha, nombre)
    return valor.texto if valor.estado == "PUBLICADO" else None


CORTE = "\x00"  # separa la presentación breve de lo que se ve con «Ver más»


def _resumen(c: ContextoEX) -> list[str]:
    bloques = []
    if descripcion := _publicado(c, "descripcion"):
        bloques.append(descripcion)
    if funciones := _publicado(c, "responsabilidades"):
        bloques.append(f"*Funciones*\n{funciones}")
    if requisitos := _publicado(c, "requisitos"):
        bloques.append(f"*Requisitos*\n{requisitos}")
    condiciones = []
    lugar = " · ".join(t for t in (_publicado(c, "ubicacion"), _publicado(c, "modalidad")) if t)
    if lugar:
        condiciones.append(f"📍 {lugar}")
    if horario := _publicado(c, "horario"):
        condiciones.append(f"🕘 {horario}")
    sueldo = _publicado(c, "remuneracion")
    condiciones.append(f"💰 Sueldo: {sueldo}" if sueldo else "💰 Sueldo: no publicado")
    # Juntas si son breves; si no, una por bloque para que ninguna se corte al paginar.
    juntas = "\n".join(condiciones)
    bloques.extend([juntas] if len(juntas) <= 600 else condiciones)
    bloques.append(PIDE_TEMA)
    bloques.append(CORTE)
    for nombre in ("proposito", "tipoContrato", "beneficios"):
        if publicado := _publicado(c, nombre):
            bloques.append(f"*{CAMPOS[nombre][1]}*\n{publicado}")
    faltan = [
        CAMPOS[n][1].lower()
        for n in ("descripcion", "responsabilidades", "requisitos", "tipoContrato", "beneficios")
        if getattr(c.vacante.ficha, n).estado in ("NO_PUBLICADO", "POR_DEFINIR")
    ]
    if faltan:
        lista = faltan[0] if len(faltan) == 1 else ", ".join(faltan[:-1]) + " y " + faltan[-1]
        bloques.append(f"*Aún sin publicar:* {lista}. Si quieres, puedes consultarlo con el equipo.")
    return bloques


def _accion_texto(a: Accion | None, ahora: datetime) -> str:
    if a is None:
        return SIN_ACCION
    nombre = NOMBRE_ACCION[a.tipo]
    if a.estado == "VENCIDA":
        limite = a.entregarAntesDe or a.empezarAntesDe
        cuando = f" el {fecha(limite)}" if limite else ""
        return f"Nada por ahora. La {nombre} venció{cuando} y ya no está disponible."
    if a.estado == "COMPLETADA":
        return f"Ya completaste la {nombre}. {SIN_ACCION}"
    lineas = [a.instrucciones]
    if a.estado == "EN_CURSO" and a.entregarAntesDe:
        lineas.append(
            f"⏰ Tienes hasta {_negrita_hora(a.entregarAntesDe, ahora)} (hora de Lima) para entregarla."
        )
    elif a.estado == "HABILITADA" and a.empezarAntesDe:
        lineas.append(f"⏰ Puedes empezarla hasta {_negrita_hora(a.empezarAntesDe, ahora)} (hora de Lima).")
    return "\n".join(lineas)


def _negrita_hora(momento: datetime, ahora: datetime) -> str:
    """«el *20 de octubre a las 23:59*» u «hoy a las *11:45*»."""
    local = momento.astimezone(LIMA)
    if local.date() == ahora.astimezone(LIMA).date():
        return f"hoy a las *{local:%H:%M}*"
    return f"el *{fecha(momento)} a las {local:%H:%M}*"


def _situacion(c: ContextoEX, ahora: datetime) -> str:
    """El título y la línea de la situación; la línea se omite si «qué te toca» ya la dice."""
    texto = c.situacion.texto.strip()
    repetida = bool(texto) and texto in _accion_texto(c.accion, ahora)
    return c.situacion.titulo.rstrip(" .") + "." + ("" if repetida else " " + c.situacion.texto)


def _etapa(c: ContextoEX, ahora: datetime) -> str:
    etapa = c.etapa_actual()
    # Siempre sale junto a «¿Qué te toca hacer?» (componer lo añade): no se repite la frase.
    momento = _situacion(c, ahora)
    if etapa is None:
        return f"Tu postulación sigue en curso.\n{momento}"
    return f"Estás en *{etapa.nombre}*.\n{etapa.explicacion}\n{momento}"


def _convocatoria(c: ContextoEX) -> str | None:
    conv = c.vacante.convocatoria
    if conv.estado == "CERRADA" and c.situacion.estado == "ACTIVA" and conv.cerradaEn:
        return f"La convocatoria cerró el {fecha(conv.cerradaEn)}, pero tu postulación sigue en curso."
    return None


def _procedimiento(c: ContextoEX) -> list[str]:
    if not c.procedimiento:
        return [f"*{c.vacante.titulo}* no tiene etapas publicadas por ahora."]
    lineas = []
    for e in sorted(c.procedimiento, key=lambda e: e.orden):
        if e.estado == "HECHA":
            lineas.append(f"✅ {e.nombre}")
        elif e.estado == "ACTUAL" and c.situacion.estado == "ACTIVA":
            lineas.append(f"▶️ *{e.nombre}* (estás aquí)\n{e.explicacion}")
        else:
            lineas.append(f"◻️ {e.nombre}")
    return ["\n".join(lineas), f"{RECORRIDO_PREVISTO} {SIN_PLAZO_RESPUESTA}"]


def _siguiente(c: ContextoEX, ahora: datetime) -> list[str]:
    previstas = sorted((e for e in c.procedimiento if e.estado == "PREVISTA"), key=lambda e: e.orden)
    bloques = []
    if c.situacion.estado == "ACTIVA" and previstas:
        bloques.append(
            f"*¿Qué sigue?*\nLa siguiente etapa prevista es *{previstas[0].nombre}*. Avanzar a ella depende "
            "del resultado de la etapa actual."
        )
    elif c.situacion.estado == "ACTIVA" and any(e.estado == "ACTUAL" for e in c.procedimiento):
        # Desde la V95 de EX una vacante termina en cualquier etapa: sin previstas, la actual es la última.
        bloques.append(f"*¿Qué sigue?*\n{_ultima_etapa(c)}")
    bloques.append(f"*¿Qué te toca hacer?*\n{_accion_texto(c.accion, ahora)}")
    return bloques


def _ultima_etapa(c: ContextoEX) -> str:
    if any(e.estado == "ACTUAL" and e.codigo == "DECISION" for e in c.procedimiento):
        return "Esta es la última etapa del proceso: el equipo está revisando tus resultados y te avisaremos."
    return (
        "Esta es la última etapa del proceso. Cuando la termines, el equipo revisará tus resultados "
        "y te avisaremos."
    )


def _plazos(c: ContextoEX, ahora: datetime) -> str:
    a, vacante = c.accion, c.vacante.titulo
    if a is None:
        return f"Ahora no tienes una prueba pendiente en *{vacante}*, así que no corre ningún plazo."
    nombre = NOMBRE_ACCION[a.tipo]
    if a.estado == "VENCIDA":
        limite = a.entregarAntesDe or a.empezarAntesDe
        cuando = f" el {fecha_hora(limite, ahora)} (hora de Lima)" if limite else ""
        return f"La {nombre} de *{vacante}* venció{cuando}. Ya no está disponible."
    if a.estado == "COMPLETADA":
        return f"Ya completaste la {nombre} de *{vacante}*: no tienes un plazo pendiente."
    lineas = [f"⏰ *Plazos de tu {nombre}* · {vacante}"]
    if a.estado == "EN_CURSO":
        if a.entregarAntesDe:
            lineas.append(
                f"Ya la empezaste. Tienes hasta {_negrita_hora(a.entregarAntesDe, ahora)} (hora de Lima) "
                "para entregarla."
            )
        else:
            lineas.append("Ya la empezaste. Esta prueba no tiene una fecha límite de entrega publicada.")
        return "\n\n".join(lineas)
    if a.empezarAntesDe:
        lineas.append(
            f"*Para empezar:* puedes empezarla hasta {_negrita_hora(a.empezarAntesDe, ahora)} (hora de Lima)."
        )
    else:
        lineas.append("*Para empezar:* esta prueba no tiene una fecha límite publicada para empezarla.")
    if a.modalidad == "CRONOMETRADA" and a.duracionMinutos:
        lineas.append(
            f"*Para terminar:* cuando la empieces tendrás *{a.duracionMinutos} minutos*; el reloj no se "
            "detiene al cerrar la página."
        )
    elif a.modalidad == "PLAZO_ABIERTO" and a.plazoDias:
        dias = "1 día" if a.plazoDias == 1 else f"{a.plazoDias} días"
        lineas.append(f"*Para terminar:* cuando la empieces tendrás *{dias}* para terminarla.")
    else:
        lineas.append("*Para terminar:* no hay un tiempo publicado para terminarla.")
    return "\n".join([lineas[0], "", *lineas[1:]])


def _duracion(c: ContextoEX) -> str:
    a = c.accion
    if a and a.abierta and a.modalidad == "CRONOMETRADA" and a.duracionMinutos:
        nombre = NOMBRE_ACCION[a.tipo]
        return f"La {nombre} dura *{a.duracionMinutos} minutos* desde que la empiezas. {SIN_PLAZO_RESPUESTA}"
    return SIN_PLAZO_RESPUESTA


TEXTO_RESULTADO = {
    "CONTRATADO": "Tu postulación a *{vacante}* terminó con tu contratación 🎉. Revisa el portal, en «Mis "
    "procesos», para ver los siguientes pasos.",
    "NO_CONTINUA": (
        "Gracias por tu interés en *{vacante}*. En esta ocasión tu postulación no continuará en el proceso."
    ),
    "CERRADA": "Tu postulación a *{vacante}* se cerró el {fecha}. Si tienes dudas, escríbenos por aquí.",
}
CORTO_RESULTADO = {
    "CONTRATADO": "Terminó con tu contratación 🎉.",
    "NO_CONTINUA": "En esta ocasión tu postulación no continuará en el proceso.",
    "CERRADA": "Tu postulación se cerró.",
}


def texto_resultado(tipo: str, vacante: str, cuando: datetime, explicacion: str | None = None) -> str:
    principal = TEXTO_RESULTADO[tipo].format(vacante=vacante, fecha=fecha(cuando))
    if tipo != "CERRADA":
        principal += f" Lo registramos el {fecha(cuando)}."
    return principal + (f"\n\n{explicacion}" if explicacion else "")


def _resultado(c: ContextoEX) -> str:
    if c.resultado is not None:
        r = c.resultado
        return texto_resultado(r.tipo, c.vacante.titulo, r.fecha, r.explicacion)
    etapa = c.etapa_actual()
    lineas = [f"Tu postulación a *{c.vacante.titulo}* sigue en curso."]
    if etapa:
        lineas[0] += f" Estás en *{etapa.nombre}*."
    conv = c.vacante.convocatoria
    if conv.estado == "CERRADA" and conv.cerradaEn:
        lineas.append(
            f"La convocatoria cerró el {fecha(conv.cerradaEn)}, pero eso no termina tu postulación."
        )
    return "\n".join(lineas)


def partes_ingreso(c: ContextoEX) -> tuple[str, list[str], str]:
    """El cuerpo, los botones y el motivo de «Ver cómo ingresar» (ingreso)."""
    a = c.accion
    if a is None or not a.abierta or a.enlace is None:
        return (
            f"Ahora no tienes una prueba abierta en *{c.vacante.titulo}*.",
            ["proceso"],
            "ingresar_sin_prueba",
        )
    return (
        f"*Cómo ingresar a tu prueba* 🔐\n\n👉 {a.enlace}\n\n{a.ingreso}\n\n{ABRIR_NO_INICIA}",
        [],
        "ingresar",
    )


def ingreso(c: ContextoEX) -> Propuesta:
    """«Ver cómo ingresar»: el enlace fijo de «Mis procesos» y cómo entrar. No inicia nada en EX."""
    cuerpo, botones, motivo = partes_ingreso(c)
    return con_botones(cuerpo, botones, motivo, [fuente(c)])


def fuente(c: ContextoEX) -> str:
    return f"ex:{c.postulacionRef}:r{c.revisionContexto}"


@dataclass
class Pieza:
    """Una respuesta compuesta: los bloques (atómicos: nunca se corta una condición ni una fecha) y los
    botones útiles. `desde` es la continuación de «Ver más» (None: ya no queda nada)."""

    cuerpo: str
    botones: list[str] = field(default_factory=list)
    desde: int | None = None


def componer(
    c: ContextoEX, temas: list[str], ahora: datetime, desde: int = 0, distinguir: bool = False
) -> Pieza:
    """Responde lo preguntado con los hechos de UNA postulación: cada tema en su bloque, en el orden
    pedido, con el nombre de la vacante. Lo que no cabe en 1024 caracteres queda para «Ver más»."""
    temas = [t for t in dict.fromkeys(temas) if t in TEMAS and t != "ingreso"] or ["etapa", "accion"]
    if "etapa" in temas and not {"accion", "siguiente"} & set(temas):
        # «¿En qué etapa voy?»: la etapa, qué significa y qué le toca hacer ahora (punto 37).
        temas.insert(temas.index("etapa") + 1, "accion")
    bloques: list[str] = []
    ficha = [t for t in temas if t in TEMAS_FICHA]
    if len(ficha) == 1 and len(temas) == 1 and ficha[0] != "resumen":
        valor = getattr(c.vacante.ficha, ficha[0])
        if valor.estado != "PUBLICADO":
            # Un dato ausente se dice directamente y se ofrece consultar al equipo.
            return Pieza(campo_ausente(ficha[0], valor.estado, c.vacante.titulo), ["persona", "proceso"])
    for tema in temas:
        if tema == "resumen":
            bloques.extend(_resumen(c))
        elif tema in CAMPOS:
            bloques.append(_campo(c, tema))
        elif tema == "etapa":
            bloques.append(_resultado(c) if c.resultado else _etapa(c, ahora))
        elif tema == "accion":
            if not c.resultado:
                bloques.append(f"*¿Qué te toca hacer?*\n{_accion_texto(c.accion, ahora)}")
        elif tema == "siguiente":
            bloques.extend([_resultado(c)] if c.resultado else _siguiente(c, ahora))
        elif tema == "procedimiento":
            bloques.extend(_procedimiento(c))
        elif tema == "plazos":
            bloques.append(_resultado(c) if c.resultado else _plazos(c, ahora))
        elif tema == "duracion":
            bloques.append(_duracion(c))
        elif tema == "resultado":
            bloques.append(_resultado(c))
    if conv := _convocatoria(c):
        if any(t in TEMAS_ETAPA for t in temas):
            bloques.append(conv)
    bloques = list(dict.fromkeys(bloques))
    nombre = c.vacante.titulo + (f" · {c.vacante.distintivo}" if distinguir and c.vacante.distintivo else "")
    cabecera = f"*{nombre}* 💼" if ficha else f"*Tu postulación a {nombre}* 💼"
    if temas == ["plazos"] or (
        bloques and bloques[0].startswith(("Tu postulación a *", "Gracias por tu interés en *", "⏰ *Plazos"))
    ):
        # El primer bloque ya nombra la vacante.
        cabecera = ""
    botones = []
    if c.accion and c.accion.abierta and not c.resultado and any(t in TEMAS_ETAPA for t in temas):
        botones.append("ingresar")
    if ficha or c.resultado or "procedimiento" in temas:
        botones.extend(["proceso", "persona"])
    else:
        botones.extend(["etapas", "persona"])
    return paginar(cabecera, bloques, botones, desde)


def paginar(cabecera: str, bloques: list[str], botones: list[str], desde: int = 0) -> Pieza:
    """La página que empieza en el bloque `desde`: los bloques enteros que caben y, si queda algo,
    el botón «Ver más» con la continuación. Un `CORTE` cierra la presentación breve."""
    pendientes = bloques[desde:]
    while pendientes and pendientes[0] == CORTE:
        pendientes, desde = pendientes[1:], desde + 1
    cabecera = (
        cabecera if desde == 0 else (f"{cabecera.removesuffix(' 💼')} · más información" if cabecera else "")
    )
    tomados: list[str] = []
    for bloque_ in pendientes:
        if bloque_ == CORTE:
            break
        prueba = "\n\n".join([*([cabecera] if cabecera else []), *tomados, bloque_])
        if len(prueba) > LIMITE and tomados:
            break
        tomados.append(bloque_[: LIMITE - len(cabecera) - 2] if len(prueba) > LIMITE else bloque_)
    siguiente = desde + len(tomados)
    resto = [b for b in bloques[siguiente:] if b != CORTE]
    botones = (["mas"] if resto else []) + [b for b in botones if b != "mas"]
    cuerpo = "\n\n".join([*([cabecera] if cabecera else []), *tomados]) or SIN_ACCION
    return Pieza(cuerpo, botones[:3], siguiente if resto else None)


# ------------------------------------------------------------------ «Mi proceso» con v2


def linea_resumen(
    r: Resumen, detalle: ContextoEX | None, ahora: datetime, cuando: datetime | None, nivel: int = 2
) -> str:
    """La situación de una postulación en «Mi proceso». Con su detalle (la elegida, o la única): etapa,
    qué significa y qué le toca hacer; `nivel` baja el detalle si no cabe en el mensaje."""
    if r.situacion == "FINAL" and r.resultado:
        momento = cuando or r.actualizadaEn
        return f"{CORTO_RESULTADO[r.resultado]} Lo registramos el {fecha(momento)}."
    if detalle is not None and detalle.situacion.estado == "ACTIVA":
        etapa = detalle.etapa_actual()
        lineas = [f"Estás en *{etapa.nombre}*." if etapa else "Tu postulación sigue en curso."]
        if etapa and nivel >= 1:
            lineas[0] += f" {etapa.explicacion}"
        a = detalle.accion
        if nivel >= 2:
            # Si «qué te toca» ya dice la línea de la situación, no se repite: basta su título.
            lineas.append(_situacion(detalle, ahora))
        if nivel >= 1 or a is None or not a.abierta:
            lineas.append(f"*Qué te toca:* {_accion_texto(a, ahora)}")
        else:
            lineas.append(
                f"*Qué te toca:* tienes una {NOMBRE_ACCION[a.tipo]} pendiente. Elige «🧭 Etapas del proceso» "
                "para ver cómo hacerla."
            )
        if conv := _convocatoria(detalle):
            lineas.append(conv)
        return "\n".join(lineas)
    linea = "Tu postulación sigue en curso."
    if r.convocatoria == "CERRADA":
        linea += " La convocatoria ya cerró, pero eso no termina tu postulación."
    return linea


def titulos_repetidos(resumenes: list[Resumen]) -> set[str]:
    vistos: dict[str, int] = {}
    for r in resumenes:
        clave = normalizar(r.vacante.titulo)
        vistos[clave] = vistos.get(clave, 0) + 1
    return {k for k, n in vistos.items() if n > 1}


def nombre_resumen(r: Resumen, repetidos: set[str]) -> str:
    if normalizar(r.vacante.titulo) in repetidos and r.vacante.distintivo:
        return f"{r.vacante.titulo} · {r.vacante.distintivo}"
    return r.vacante.titulo


def resumen_de(c: ContextoEX) -> Resumen:
    """El resumen de una postulación consultada por su referencia (la elegida en otra página)."""
    return Resumen(
        postulacionRef=c.postulacionRef,
        vacante={"titulo": c.vacante.titulo, "distintivo": c.vacante.distintivo},
        situacion=c.situacion.estado,
        resultado=c.resultado.tipo if c.resultado else None,
        convocatoria=c.vacante.convocatoria.estado,
        actualizadaEn=c.actualizadoEn,
    )


def cuerpo_proceso(
    listado: ListadoEX,
    detalles: dict[str, ContextoEX],
    fechas: dict[str, datetime],
    ahora: datetime,
    elegida: ContextoEX | None = None,
) -> str:
    """«Mi proceso» con la página del listado. `elegida`: la postulación seleccionada que no está en esta
    página («Ver más» de la lista de selección); va primero, con su etapa y lo que le toca."""
    resumenes = list(listado.postulaciones)
    if elegida is not None and elegida.postulacionRef not in {r.postulacionRef for r in resumenes}:
        resumenes.insert(0, resumen_de(elegida))
        detalles = detalles | {elegida.postulacionRef: elegida}
    repetidos = titulos_repetidos(resumenes)
    # Con más páginas, «Tienes más postulaciones…» es la única remisión al portal: los bloques que no
    # quepan no añaden «Y {n} más…», que además contaría solo los de esta página.
    pie = ([OTRAS_POSTULACIONES] if listado.cursor else []) + [ELEGIR]
    for nivel in (2, 1, 0):
        bloques = [
            bloque(
                nombre_resumen(r, repetidos),
                linea_resumen(r, detalles.get(r.postulacionRef), ahora, fechas.get(r.postulacionRef), nivel),
            )
            for r in resumenes
        ]
        cuerpo = ajustar(TITULO_NOVEDADES, bloques, pie, remite=bool(listado.cursor))
        if len(cuerpo) <= LIMITE:
            return cuerpo
    return cuerpo


def cuerpo_sin_activos(bloques_resultado: list[str], sin_procesos: str) -> str:
    """Sin procesos activos: primero el resultado consultable (vacante, resultado y fecha) y después el
    aviso de «sin procesos activos» (punto 25). Sin resultado, solo el aviso. El aviso ya remite al portal
    («Puedes ver todo en el portal…»): los resultados que no quepan no lo repiten con «Y {n} más…»."""
    if not bloques_resultado:
        return sin_procesos
    return ajustar(TITULO_NOVEDADES, bloques_resultado, [sin_procesos], remite=True)


# ------------------------------------------------------------------ elegir la postulación


def _corto(texto_: str, maximo: int) -> str:
    texto_ = " ".join(texto_.split())
    return texto_ if len(texto_) <= maximo else texto_[: maximo - 1].rstrip() + "…"


def seleccion(listado: ListadoEX, antes: str = "") -> PropuestaInteractiva:
    """Las postulaciones propias para elegir: título (y un dato público si hay títulos repetidos);
    con más de 9, la décima fila es «Ver más». `antes`: lo ya respondido en el mismo turno que no depende de
    la postulación (una FAQ aprobada), en su propio bloque, si cabe."""
    repetidos = titulos_repetidos(listado.postulaciones)
    filas = []
    for r in listado.postulaciones:
        distintivo = r.vacante.distintivo
        if not distintivo and normalizar(r.vacante.titulo) in repetidos:
            distintivo = "Actualizada el " + fecha(r.actualizadaEn)
        if r.situacion == "FINAL" and r.resultado:
            distintivo = _corto(f"{distintivo} · finalizada" if distintivo else "Finalizada", 72)
        filas.append(
            Fila(
                id=f"{PREFIJO}sel:{r.postulacionRef}",
                title=_corto(r.vacante.titulo, 24),
                description=_corto(distintivo, 72) if distintivo else None,
            )
        )
    if listado.cursor:
        filas.append(Fila(id=f"{PREFIJO}mas", title="Ver más", description="Más postulaciones"))
    cuerpo = f"{antes}\n\n{ACLARAR}" if antes and len(antes) + 2 + len(ACLARAR) <= LIMITE else ACLARAR
    return con_filas(cuerpo, filas, VER_POSTULACIONES, "aclarar")


def aviso_final(tipo: str, vacante: str, cuando: datetime, explicacion: str | None, correccion: bool) -> str:
    """El texto de un aviso final (C-8), sin lista ni promociones."""
    if tipo == "CONVOCATORIA_CERRADA":
        principal = (
            f"La convocatoria de *{vacante}* cerró el {fecha(cuando)}. Tu postulación sigue en curso: te "
            "avisaremos por aquí cuando te toque hacer algo."
        )
    else:
        principal = TEXTO_RESULTADO[tipo].format(vacante=vacante, fecha=fecha(cuando))
    if correccion:
        principal = "*Actualización:* " + principal
    return principal + (f"\n\n{explicacion}" if explicacion else "")
