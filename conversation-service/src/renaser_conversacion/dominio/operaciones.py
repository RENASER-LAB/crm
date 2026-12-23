"""Herramientas comerciales con evidencia guardada, botones explícitos y resultado durable."""

import asyncio
import re
from datetime import UTC, date, datetime, timedelta
from decimal import Decimal
from uuid import UUID, uuid4

from psycopg.types.json import Jsonb
from pydantic import ValidationError

from renaser_conversacion.agentes import conocimiento
from renaser_conversacion.agentes.validadores import (
    NOMBRE_EN_FRASE,
    PATRONES,
    REFERENTE_AMBIGUO,
    limpiar_nombre,
    parece_nombre,
)
from renaser_conversacion.dominio import captacion, grupos, pagos_metodos
from renaser_conversacion.dominio.contratos import (
    ContenidoInteractivo,
    ResolverIdentidad,
    ResultadoOperacion,
    SolicitudOperacion,
    SujetoCanal,
)
from renaser_conversacion.dominio.dia_nombrado import (
    dia_del_tramo,
    dia_nombrado,
    etiqueta_del_dia,
    fecha_en_lima,
    sin_tildes,
)
from renaser_conversacion.dominio.envio_dudoso import frena
from renaser_conversacion.dominio.evento_nombrado import eventos_nombrados
from renaser_conversacion.dominio.modelos import (
    DatoCaptado,
    ErrorDominio,
    Propuesta,
    ahora,
    digest,
    nuevo_id,
)
from renaser_conversacion.dominio.oferta_publicada import monto
from renaser_conversacion.infraestructura.postgres import bloquear_sujeto

TIPOS_QR = ("REENVIAR_QR", "CONFIRMAR_PARTICIPACION")
# Lo mismo que `entrega_entradas`, para el SQL del acuse y de la entrega privada (alias `n`).
ENTREGA_DE_ENTRADAS_SQL = """n.tipo IN ('REENVIAR_QR','CONFIRMAR_PARTICIPACION')
    OR (n.tipo='INSCRIBIR' AND coalesce(n.datos->'operation'->>'sin_mensajes','false')='true'
        AND coalesce(n.resultado->>'mensajes_aceptados','false')<>'true'
        AND coalesce(n.resultado->>'reason','')<>'pago_pendiente')"""
MAX_INTENTOS_QR = 5
VIGENCIA_QR = timedelta(hours=24)
NOMBRE_LITERAL = re.compile(r"^[^\W\d_]+(?:[ '-][^\W\d_]+){0,4}$")
PEDIR_NOMBRE = "¿Cómo te llamas? 🙌"
# Si lo escrito no es un nombre se reformula una vez (nunca la misma pregunta); a la tercera, una persona.
PEDIR_NOMBRE_OTRA_VEZ = "No te entendí bien 😅 ¿Me escribes solo tu nombre? Por ejemplo: Lali"
PIDEN_NOMBRE = (PEDIR_NOMBRE, PEDIR_NOMBRE_OTRA_VEZ)
PREFIJO_CONFIRMA = "¿Te inscribo como "
CONFIRMAR_NOMBRE = PREFIJO_CONFIRMA + "{nombre}? 🙌"
NOMBRE_SI, NOMBRE_OTRO = "nombre:si", "nombre:otro"
SIN_NOMBRE_PASA_A_PERSONA = "Un momento 🙌 alguien del equipo te ayuda a inscribirte."
RESERVANDO = "Un momento ⏳ estoy reservando tu lugar"
# Campaña virtual (spec 047, B4): no hay puerta ni entrada con QR; el enlace se comparte en el grupo.
VIRTUAL_LISTO = (
    "¡Listo, {nombre}! ✅ Tu lugar quedó reservado. El enlace para entrar lo compartimos en el grupo 👇"
)
# Con «me llamo», «soy» o «mi nombre es» (o solo el nombre, tras preguntárselo).
PREFIJO_NOMBRE = re.compile(r"^(?:me llamo|soy|mi nombre es)[\s,:]+(.+?)[.!]?$", re.IGNORECASE)
# Una palabra suelta que contesta algo distinto a «¿cómo te llamas?».
# Sin tildes y en minúsculas (se compara así): saludos, «sí/no» y palabras de consulta o de intención.
NO_ES_NOMBRE = frozenset(
    """hola holi buenas buenos buen saludos si no ya ok okay oki gracias vale listo dale bueno claro acepto
    nada se precio precios costo cuesta cuanto cuando donde hora horario horarios fecha fechas link enlace
    grupo zoom cancelar cancelo quiero quisiera info informacion ayuda asesor menu gratis gratuito pago pagar
    yape plin transferencia deposito evento eventos masterclass clase clases taller charla inscribirme
    inscribirse inscripcion inscribo registrarme registro entrada qr como que cual""".split()
)
# «soy de Lima», «soy un estudiante»: tras «soy» no sigue un nombre.
NO_NOMBRE_TRAS_SOY = frozenset("de del un una el la muy tu su estudiante nuevo nueva".split())
SI_ESCRITO = re.compile(r"^(?:s[ií]|claro|dale|ok|okay|correcto|as[ií] es|exacto)\W*$", re.IGNORECASE)
SIN_EVENTOS = (
    "En este momento no tengo una inscripción abierta por este medio. El equipo revisará tu consulta."
)
# Sin inscripción abierta por WhatsApp: se toman los datos (captación) para avisarle primero.
SIN_INSCRIPCION = (
    "Por ahora no tenemos inscripción abierta por aquí. Déjame tus datos y te avisamos primero.\n\n"
    "Para registrarte, " + captacion.PIDE_NOMBRE
)
# Lo que se le contesta a quien responde «¿vienes?» en la entrada de un día (spec 021).
DIA_CONFIRMADO = "¡Listo! Confirmamos tu asistencia a ese día. Te esperamos."
DIA_LIBERADO = "Listo, liberamos ese día de tu inscripción. Tus otros días siguen igual."
ULTIMO_DIA_LIBERADO = (
    "Listo, era tu único día, así que cancelamos tu inscripción. Si cambias de idea, escríbenos."
)
OTRO_DIA = " ¿Quieres ir otro día? Elígelo en la lista y lo sumo a tu inscripción; no hay otro cobro."
# Al inscribirse: la verdad de cuándo llega cada entrada (se manda sola la víspera, con «¿vienes?»).
ENTRADA_DE_CADA_DIA = (
    "Tu inscripción quedó registrada. Te llega la entrada de cada día la víspera; "
    "si la quieres antes, pídela aquí."
)
# Inscribirse sin recibir mensajes (spec 021, D2): las entradas llegan ahora y no se programa nada proactivo.
SIN_MENSAJES_AVISO = (
    "Tu inscripción quedó registrada. No te enviaremos recordatorios. "
    "Si cambias de opinión, escríbenos ACEPTO."
)
MENSAJES_ACEPTADOS = (
    "¡Gracias! Desde ahora te enviaremos los recordatorios de tus días, y tu entrada la víspera de cada uno."
)
OFERTA_ELEGIDA = "{instruccion} Apenas se confirme tu pago te llega tu entrada por aquí."
# Sin recibir mensajes solo se le manda lo que pagó (spec 021, D4): al confirmarse el pago le llega la entrada
# de cada día, sin recordatorios ni nada más.
SIN_MENSAJES_ESCRIBE = (
    "Apenas se confirme tu pago te llega tu entrada por aquí. No te enviaremos recordatorios."
)
OFERTA_ELEGIDA_SIN_MENSAJES = "{instruccion} " + SIN_MENSAJES_ESCRIBE
INSCRITO_CON_COBRO_SIN_MENSAJES = "Tu inscripción quedó registrada. {instruccion} " + SIN_MENSAJES_ESCRIBE
INSCRITO_PAGO_PENDIENTE_SIN_MENSAJES = (
    "Tu inscripción quedó registrada. Tu entrada se activa cuando se confirme tu pago. "
    + SIN_MENSAJES_ESCRIBE
)
OFERTA_SIN_COBRO = (
    "No pude generar tu código de pago en este momento. Alguien del equipo te escribe por aquí para ayudarte."
)
OFERTA_DE_PAGO = (
    "Tu inscripción quedó registrada. Tu entrada se activa cuando pagues. "
    "¿Cuál de estas ofertas quieres pagar? Elígela y te doy tu código de pago."
)
NADA_QUE_ACEPTAR = "nada_que_aceptar"
DIA_YA_LIBERADO = "dia_ya_liberado"
DIA_FUERA_DE_INSCRIPCION = "Ese día ya no está en tu inscripción. Si quieres ir, escríbeme el día y lo vemos."
NO_DISPONIBLE = "Ese evento ya no admite inscripción por este medio. El equipo revisará tu consulta."
LEYENDA_QR = "Tu entrada personal. Muéstrala en la puerta y no la compartas."
# Sin pago no hay entrada (specs/018, R0): el CRM lo dice con la razón «pago_pendiente». La persona no
# recibe un error ni un botón de QR que no existe; queda en manos del equipo para completar el pago.
PAGO_PENDIENTE = "pago_pendiente"
# Spec 023: la campaña llenó sus cupos. El CRM da los datos; el texto lo arma el bot, no el modelo.
SIN_AFORO = "sin_aforo"


def texto_sin_aforo(nombre=None, campana=None, alternativas=(), primera=False) -> str:
    """«No hay aforo»: solidario, sin culpar a nadie, con la lista de espera y otras ofertas con lugar."""
    primer_nombre = (nombre or "").strip().split(" ")[0]
    quien = f", {primer_nombre}" if primer_nombre else ""
    donde = f"los cupos de {campana}" if campana else "los cupos"
    lugar = "primero en la lista de espera" if primera else "en la lista de espera"
    texto = (
        f"Lo sentimos mucho{quien}, {donde} se acaban de llenar 😔. "
        f"Te dejamos {lugar}: si se libera un lugar, te aviso por aquí."
    )
    if alternativas:
        texto += " Mientras tanto, todavía hay lugar en: " + ", ".join(alternativas) + "."
    return texto + " Gracias por tu interés en RENASER 🙌."


def texto_sin_aforo_de(datos) -> str:
    """Desde lo que mandó el CRM (`sin_aforo` de una operación o la respuesta de un cobro)."""
    if datos is None:
        return texto_sin_aforo()
    return texto_sin_aforo(datos.nombre, datos.campana, datos.alternativas, datos.primera)


INSCRITO_PAGO_PENDIENTE = (
    "Tu inscripción quedó registrada. Tu entrada se activa cuando se confirme tu pago: "
    "alguien del equipo te escribirá por aquí para ayudarte a completarlo."
)
INSCRITO_CON_COBRO = (
    "Tu inscripción quedó registrada. {instruccion} Apenas se confirme tu pago te llega tu entrada por aquí."
)
ENTRADA_PAGO_PENDIENTE = (
    "Tu entrada se activa cuando se confirme tu pago. Si ya pagaste, envía tu comprobante por aquí "
    "y el equipo lo revisa."
)
# Tras inscribirse: el grupo del evento (el que el CRM asignó a su campaña), en un mensaje aparte.
GRUPO_DEL_EVENTO = (
    "🙌 Únete al grupo de WhatsApp del evento; ahí compartimos los avisos y novedades:\n{enlace}"
)


def sin_mensajes(s, r=None) -> bool:
    """Se inscribió «sin recibir mensajes» y el CRM la dejó así (quien ya aceptó conserva el permiso)."""
    operacion = getattr(s, "operation", None)  # el texto de un pago pendiente se pide a veces sin solicitud
    return (
        operacion is not None
        and operacion.type == "INSCRIBIR"
        and bool(getattr(operacion, "sin_mensajes", None))
        and not (r is not None and getattr(r, "mensajes_aceptados", None))
    )


def entrega_entradas(s, r=None) -> bool:
    """Si el acuse lleva las imágenes de las entradas: pedir una, confirmar la participación o inscribirse
    sin recibir mensajes (spec 021), que las recibe en el momento. Sin pago no hay entrada."""
    operacion = s.operation
    if operacion.type in TIPOS_QR:
        return True
    return sin_mensajes(s, r) and (r is None or r.reason != PAGO_PENDIENTE)


class PropuestaInteractiva(Propuesta):
    """Botones construidos por negocio con publicaciones aprobadas; nunca por el modelo."""

    contenido: ContenidoInteractivo


def _titulo(texto: str, maximo: int = 20) -> str:
    texto = " ".join(texto.split())
    return texto if len(texto) <= maximo else texto[: maximo - 1] + "…"


# Botones de la entrada de cada día (plantilla `entrada_dia`, spec 021): el payload lleva el día, p. ej.
# `CONFIRMO_DIA:<uuid>`. Llegan como `button.payload` de una respuesta a plantilla, no como `interactive`.
CONFIRMO_DIA = "CONFIRMO_DIA"
NO_PODRE_DIA = "NO_PODRE_DIA"


def opcion_elegida(contenido: dict) -> str:
    """El id del botón o de la fila de lista que tocó la persona; vacío si escribió texto.

    Los demás botones de plantilla (`Confirmo`, `No podré`…) no son opciones del bot: solo los de la entrada
    de un día, que traen su día en el payload."""
    interactivo = contenido.get("interactive", {})
    elegida = (interactivo.get("button_reply") or interactivo.get("list_reply") or {}).get("id", "")
    if elegida:
        return elegida
    payload = (contenido.get("button") or {}).get("payload") or ""
    return payload if payload.startswith((f"{CONFIRMO_DIA}:", f"{NO_PODRE_DIA}:")) else ""


def _opciones(contenido: dict) -> list[dict]:
    return (contenido.get("buttons") or []) + (contenido.get("rows") or [])


def _instante(valor) -> datetime | None:
    try:
        momento = datetime.fromisoformat(str(valor))
    except ValueError:
        return None
    return momento.astimezone(UTC) if momento.tzinfo else None


def _dias_publicados(facts: dict) -> list[dict]:
    """Admite días como UUID (campaña) u objetos publicados por el CRM con `dia_id`."""
    dias = []
    for numero, dia in enumerate(facts.get("dias") or [], 1):
        bruto = dia.get("dia_id") if isinstance(dia, dict) else dia
        try:
            dia_id = str(UUID(str(bruto)))
        except ValueError:
            continue
        etiqueta, inicio, fecha = f"Día {numero}", None, None
        if isinstance(dia, dict):
            try:
                fecha = date.fromisoformat(str(dia.get("fecha")))
                etiqueta = fecha.strftime("%d/%m")
            except ValueError:
                pass
            inicio = _instante(dia.get("inicio_utc"))
        dias.append({"id": dia_id, "etiqueta": etiqueta, "inicio": inicio, "fecha": fecha})
    return dias


def _dias_abiertos(facts: dict, momento: datetime) -> list[dict]:
    cierre = facts.get("cierre_registro_min")
    cierre = cierre if isinstance(cierre, int) and cierre >= 0 else 0
    return [
        d
        for d in _dias_publicados(facts)
        if d["inicio"] is None or d["inicio"] - timedelta(minutes=cierre) > momento
    ]


def proxima_fecha(facts: dict) -> datetime:
    """Para ordenar los eventos: el que ocurre antes va primero; sin fecha conocida, al final."""
    inicios = [d["inicio"] for d in _dias_publicados(facts) if d["inicio"]]
    return min(inicios, default=datetime.max.replace(tzinfo=UTC))


def _inscribible(contenido: dict) -> dict | None:
    """Datos aprobados para inscribir: evento, consentimiento versionado y canal habilitado."""
    if not isinstance(contenido, dict) or contenido.get("type") != "EVENTO":
        return None
    facts = contenido.get("facts") or {}
    consentimiento = facts.get("consentimiento") or {}
    try:
        evento_id = str(UUID(str(facts.get("evento_id"))))
    except ValueError:
        return None
    if (
        facts.get("inscripcion_whatsapp") is False
        or not isinstance(consentimiento.get("texto"), str)
        or not isinstance(consentimiento.get("version"), str)
        or not consentimiento["texto"].strip()
        or not consentimiento["version"].strip()
    ):
        return None
    nombre = " ".join(str(facts.get("nombre") or contenido.get("respuesta") or "Evento").split())[:80]
    return {
        "evento_id": evento_id,
        "nombre": nombre,
        "consentimiento": {"texto": consentimiento["texto"], "version": consentimiento["version"]},
        "facts": facts,
    }


def _vigencia(conn, ambito: str, publicacion_id, op) -> str | None:
    """Revisa la última revisión de la entidad publicada: retirada, caducidad y datos aceptados."""
    origen = conn.execute(
        "SELECT fuente,entidad_externa FROM publicacion WHERE id=%s AND ambito=%s",
        (publicacion_id, ambito),
    ).fetchone()
    if not origen:
        return "catalogo_no_aprobado"
    ultima = conn.execute(
        """SELECT * FROM publicacion WHERE ambito=%s AND fuente=%s AND entidad_externa=%s
        ORDER BY revision DESC LIMIT 1""",
        (ambito, origen["fuente"], origen["entidad_externa"]),
    ).fetchone()
    momento = ahora()
    if ultima["retirada"]:
        return "publicacion_retirada"
    if ultima["published_at"] > momento or ultima["valid_until"] is None or ultima["valid_until"] <= momento:
        return "publicacion_vencida"
    datos = _inscribible(ultima["contenido"])
    if (
        not datos
        or datos["evento_id"] != str(op.evento_id)
        or datos["consentimiento"] != {"texto": op.consentimiento.texto, "version": op.consentimiento.version}
    ):
        return "catalogo_cambiado"
    abiertos = {d["id"] for d in _dias_abiertos(datos["facts"], momento)}
    if not {str(d) for d in op.dias} <= abiertos:
        return "dias_no_disponibles"
    return None


def _no_es_un_nombre(palabras: list[str]) -> bool:
    """Lo escrito tras «¿cómo te llamas?» es otra cosa («ok», «no sé», «precio», «quiero el link»): alguna de
    sus palabras es de consulta o de intención. Se compara sin tildes."""
    return any(sin_tildes(p) in NO_ES_NOMBRE for p in palabras)


def _facts_de_su_campana(conn, ambito: str, conversacion_id, evento_id) -> dict | None:
    """Los datos de la campaña del enlace `(c:…)` con que llegó a ese evento; None si no llegó por una."""
    fila = conn.execute(
        "SELECT codigo FROM atribucion_campana WHERE conversacion_id=%s ORDER BY created_at DESC LIMIT 1",
        (conversacion_id,),
    ).fetchone()
    if not fila:
        return None
    for p in conocimiento.publicaciones(conn, ambito):
        contenido = p["contenido"] or {}
        facts = contenido.get("facts") or {}
        if (
            contenido.get("type") == "CAMPANA"
            and str(facts.get("evento_id")) == str(evento_id)
            and str(facts.get("codigo") or "").lower() == fila["codigo"].lower()
        ):
            return facts
    return None


def _dias_de_su_campana(conn, ambito: str, conversacion_id, evento_id) -> set[str] | None:
    """Los días a que se limita la campaña del enlace `(c:…)` con que llegó la persona; None si no limita."""
    facts = _facts_de_su_campana(conn, ambito, conversacion_id, evento_id)
    return ({str(d) for d in facts.get("dias") or []} or None) if facts else None


def _dias_del_boton(boton: str, facts: dict, restringidos: set[str] | None = None) -> list[str]:
    partes = boton.split(":")
    if len(partes) == 3:
        return [str(UUID(partes[2]))]
    return [
        d["id"] for d in _dias_abiertos(facts, ahora()) if restringidos is None or d["id"] in restringidos
    ]


def _libera_un_dia(boton: str, dias_que_quedan) -> bool:
    """`NO_PODRE_DIA:<día>` con un día que no figura entre los que quedan."""
    prefijo, _, dia = boton.partition(":")
    try:
        return prefijo == NO_PODRE_DIA and UUID(dia) not in dias_que_quedan
    except ValueError:
        return False


def _con_fecha(dias: list[dict]) -> list[dict]:
    return [d for d in dias if d["fecha"]]


def _nombre_dia(d: dict) -> str:
    return etiqueta_del_dia(d["fecha"]) if d["fecha"] else d["etiqueta"]


VENTANA_DEL_DIA = timedelta(hours=24)
RESULTADOS_DE_DIAS = ("Tu inscripción quedó registrada", "La selección de días quedó")


def textos_del_tramo(historial: list[dict], entradas: list[dict], momento: datetime) -> list[str]:
    """Lo que la persona escribió desde la última oferta o resultado de inscripción, en las últimas 24 h.

    Es de donde sale el día que dijo antes de dar su nombre. Del más viejo al más nuevo."""
    vistos = {m["id"] for m in historial}
    mensajes = [*historial, *(e for e in entradas if e["id"] not in vistos)]

    def abre(m) -> bool:
        if m["direccion"] != "SALIENTE":
            return False
        ofrece = any(str(o.get("id", "")).startswith("inscribir:") for o in _opciones(m["contenido"] or {}))
        return ofrece or (m["texto"] or "").startswith(RESULTADOS_DE_DIAS)

    inicio = max((i for i, m in enumerate(mensajes) if abre(m)), default=-1) + 1
    desde = momento - VENTANA_DEL_DIA
    return [
        m["texto"]
        for m in mensajes[inicio:]
        if m["direccion"] == "ENTRANTE"
        and m["tipo"] == "text"
        and m["texto"]
        and (m.get("occurred_at") or momento) >= desde
    ]


MAX_FILAS_DE_ENTRADAS = 10  # una lista de WhatsApp admite 10 filas
# Una lista admite 10 filas: los días, «Todos los días» y «Sin recibir mensajes».
MAX_FILAS_DE_DIAS = 8
SIN_MENSAJES = "Sin recibir mensajes"
SIN_MENSAJES_AYUDA = (
    "Si prefieres no recibir recordatorios, elige «Sin recibir mensajes»: "
    "te inscribes y te doy tus entradas aquí."
)
INSCRIBIR_SIN_MENSAJES = "inscribir-sin"
ACEPTO = re.compile(r"^\W*acepto\W*$")


def _oferta_por_dia(pid, dias: list[dict], nombrado: str | None, inscribe_todos: int | None = None):
    """Con más de un día, cada sesión es una inscripción: el día nombrado (con «Otro día») o una lista.

    Siempre con «Sin recibir mensajes» (spec 021, D2): sin recordatorios, con sus entradas aquí."""
    if nombrado:
        d = next(d for d in dias if d["id"] == nombrado)
        botones = [
            {"id": f"inscribir:{pid}:{d['id']}", "title": _titulo(f"Acepto: {_nombre_dia(d)}")},
            {"id": f"evento:{pid}:lista", "title": "Otro día"},
            {"id": f"{INSCRIBIR_SIN_MENSAJES}:{pid}:{d['id']}", "title": SIN_MENSAJES},
        ]
        return (
            f"Día: {_nombre_dia(d)}",
            "Si estás de acuerdo, pulsa «Acepto» para inscribirte. " + SIN_MENSAJES_AYUDA,
            botones,
            None,
        )
    filas = [
        {"id": f"inscribir:{pid}:{d['id']}", "title": _titulo(_nombre_dia(d), 24)}
        for d in dias[:MAX_FILAS_DE_DIAS]
    ]
    filas.append(
        {
            "id": f"inscribir:{pid}",
            "title": "Todos los días",
            # Los que de verdad inscribe: con un enlace de campaña son los de la campaña, no los de la lista.
            "description": f"Los {len(dias) if inscribe_todos is None else inscribe_todos} días",
        }
    )
    filas.append(
        {
            "id": f"{INSCRIBIR_SIN_MENSAJES}:{pid}",
            "title": SIN_MENSAJES,
            "description": "Todos los días, sin recordatorios",
        }
    )
    resumen = f"Hay {len(dias)} días de evento."
    cierre = "Elige tu día en la lista: elegirlo es aceptar e inscribirte. " + SIN_MENSAJES_AYUDA
    if len(dias) > MAX_FILAS_DE_DIAS:
        cierre += " Para otro día de los siguientes, el equipo puede ayudarte."
    return resumen, cierre, None, filas


def _dias_abiertos_del_evento(turno, evento_id, restringidos: set[str] | None = None) -> dict[str, dict]:
    """Los días abiertos (por id) del evento, según las publicaciones vigentes del turno; si llegó por una
    campaña limitada a días, solo esos."""
    for publicacion in turno["publicaciones"]:
        datos = _inscribible(publicacion["contenido"])
        if datos and datos["evento_id"] == str(evento_id):
            return {
                d["id"]: d
                for d in _dias_abiertos(datos["facts"], ahora())
                if restringidos is None or d["id"] in restringidos
            }
    return {}


# La persona pide la SUYA (spec 021): con posesivo («mi entrada»), con un verbo de pedir antes («quiero /
# mándame / pásame la entrada») o diciendo que no le llegó el QR. «¿Hay entradas para otro evento?» no.
_ENTRADA = r"(?:entradas?|qr|tickets?|boletos?|pases?)"
PIDE_ENTRADA = re.compile(
    rf"\b(?:mi|mis)\s+{_ENTRADA}\b"
    rf"|\b(?:quiero|quisiera|necesito|dame|damela|mandame|mandamela|mandas|manda|enviame|envias|envia|pasame|pasamela"
    rf"|pasas|reenviame|reenvias|reenvia|reeenvia)\b[^?!.]*\b{_ENTRADA}\b"
    rf"|\bno\s+me\s+(?:llego|llegaron|ha\s+llegado|han\s+llegado)\b[^?!.]*\b{_ENTRADA}\b"
)
ENTRADA_DE_OTROS = re.compile(
    r"\bpara\s+(?:otro|otra|otros|otras|mas|alguien|un\s+amig\w+|amig\w+|herman\w+|famil\w+|mi\s+\w+)\b"
    r"|\b(?:hay|venden|vender|comprar|cuestan?)\b"
)
SUMAR_DIA = re.compile(r"\b(tambien|ademas|agrega\w*|anade\w*|suma\w*|incluy\w*)\b")
CAMBIAR_DIA = re.compile(r"\b(cambi\w*|mejor|en vez|en lugar|reemplaz\w*|solo|solamente|unicamente)\b")


class HerramientasNegocio:
    def __init__(self, almacen, crm):
        self.almacen, self.crm = almacen, crm

    @staticmethod
    def _pendiente(s):
        return ResultadoOperacion(
            operation_id=s.operation_id,
            request_hash=digest(s.model_dump(mode="json", exclude_none=True)),
            estado="PENDIENTE",
            as_of=ahora(),
        )

    def solicitar(
        self, s: SolicitudOperacion, publicacion_id: UUID | None = None, turno: dict | None = None
    ) -> ResultadoOperacion:
        # Validar incluso objetos construidos con model_copy: no es un escape del contrato.
        s = SolicitudOperacion.model_validate(s.model_dump(mode="json"))
        payload = s.model_dump(mode="json", exclude_none=True)
        hash_peticion = digest(payload)
        sujeto = s.subject_ref
        with self.almacen.conexion() as conn:
            fuente = conn.execute(
                """SELECT m.*,i.interlocutor FROM mensaje m
                JOIN conversacion c ON c.id=m.conversacion_id
                JOIN identidad_canal i ON i.id=c.identidad_id
                WHERE m.id=%s AND m.cuenta_id=%s AND m.conversacion_id=%s AND m.direccion='ENTRANTE'""",
                (sujeto.message_id, sujeto.account_id, sujeto.conversation_id),
            ).fetchone()
            if not fuente or any(
                fuente[k] != v
                for k, v in {
                    "interlocutor": sujeto.interlocutor,
                    "provider_message_id": sujeto.provider_message_id,
                    "occurred_at": sujeto.occurred_at,
                    "payload_hash": sujeto.evidence_hash,
                    "texto": s.request_evidence,
                }.items()
            ):
                raise ErrorDominio(
                    "solicitud_sin_evidencia", "La petición no coincide con un mensaje guardado", 422
                )
            ambito = fuente["ambito"]
            bloquear_sujeto(conn, ambito, sujeto.interlocutor)
            cuenta = conn.execute(
                "SELECT * FROM cuenta_canal WHERE id=%s FOR UPDATE", (sujeto.account_id,)
            ).fetchone()
            actual = conn.execute(
                "SELECT * FROM conversacion WHERE id=%s FOR UPDATE", (sujeto.conversation_id,)
            ).fetchone()
            if turno and (
                actual["worker_token"] != turno["worker_token"]
                or actual["revision"] != turno["revision"]
                or actual["lease_until"] is None
                or actual["lease_until"] <= ahora()
            ):
                raise ErrorDominio("turno_obsoleto", "El turno ya no puede solicitar acciones", 409)
            if actual["atencion"] != "AUTOMATICA" or cuenta["bot_pausado"] or cuenta["fase"] != "NUEVO":
                raise ErrorDominio(
                    "accion_automatica_suspendida", "La conversación está en atención humana", 409
                )
            boton = opcion_elegida(fuente["contenido"])
            op = s.operation
            inscribir_con = INSCRIBIR_SIN_MENSAJES if getattr(op, "sin_mensajes", None) else "inscribir"
            permitidos = {
                "CONFIRMAR_PARTICIPACION": lambda: f"confirmar:{op.registro_id}",
                "CONFIRMAR_DIA": lambda: f"{CONFIRMO_DIA}:{op.dia_id}",
                # Cancelar: su botón, o «No podré» en la entrada de su único día.
                "CANCELAR_PARTICIPACION": lambda: (
                    boton if boton.startswith(f"{NO_PODRE_DIA}:") else f"cancelar:{op.registro_id}"
                ),
                # «Sumar vie 31/10» lleva solo el día nuevo; la unión con los ya inscritos la arma el bot.
                "ELEGIR_DIAS": lambda: (
                    boton
                    if boton
                    in (f"sumar:{op.registro_id}:{op.dias[-1]}", f"cambiar:{op.registro_id}:{op.dias[0]}")
                    # «No podré» en la entrada de un día: sus demás días, sin ese.
                    or _libera_un_dia(boton, op.dias)
                    else f"dias:{op.registro_id}:" + ",".join(str(d) for d in op.dias)
                ),
                "REENVIAR_QR": lambda: f"qr:{op.registro_id}:{op.dia_id}",
                # «Acepto: todos» o un día concreto; el día viaja literal en el ID del botón.
                "INSCRIBIR": lambda: (
                    boton
                    if boton
                    in (
                        f"{inscribir_con}:{publicacion_id}",
                        f"{inscribir_con}:{publicacion_id}:{op.dias[0]}",
                    )
                    else None
                ),
                # ACEPTO se escribe: el texto exacto es la autorización, no un botón.
                "ACEPTAR_MENSAJES": lambda: "",
            }
            if op.type == "ACEPTAR_MENSAJES":
                autorizado = not boton and bool(ACEPTO.match(sin_tildes(fuente["texto"] or "")))
            else:
                autorizado = bool(boton) and boton == permitidos[op.type]()
            if not autorizado:
                raise ErrorDominio(
                    "confirmacion_requerida", "La acción exige una selección explícita del usuario", 422
                )
            if op.type == "INSCRIBIR":
                # Se valida contra la revisión ofrecida (lo que vio la persona) y contra la última.
                ofrecida = conn.execute(
                    "SELECT contenido FROM publicacion WHERE id=%s AND ambito=%s", (publicacion_id, ambito)
                ).fetchone()
                datos = _inscribible(ofrecida["contenido"]) if ofrecida else None
                restringidos = _dias_de_su_campana(conn, ambito, sujeto.conversation_id, op.evento_id)
                if (
                    not datos
                    or datos["evento_id"] != str(op.evento_id)
                    or sorted(_dias_del_boton(boton, datos["facts"], restringidos))
                    != sorted(str(d) for d in op.dias)
                    or datos["consentimiento"]
                    != {"texto": op.consentimiento.texto, "version": op.consentimiento.version}
                ):
                    raise ErrorDominio(
                        "catalogo_no_aprobado", "El registro requiere datos y consentimiento aprobados", 422
                    )
                motivo = _vigencia(conn, ambito, publicacion_id, op)
                if motivo:
                    raise ErrorDominio(motivo, "La publicación ya no admite esta inscripción", 422)
                nombre = conn.execute(
                    """SELECT o.valor FROM observacion o JOIN mensaje m ON m.id=o.mensaje_id
                    WHERE o.conversacion_id=%s AND o.campo='nombre' AND m.secuencia<%s
                    ORDER BY m.secuencia DESC LIMIT 1""",
                    (sujeto.conversation_id, fuente["secuencia"]),
                ).fetchone()
                if (
                    not nombre
                    or nombre["valor"] != op.nombre
                    or op.consentimiento.occurred_at != fuente["occurred_at"]
                    or op.consentimiento.origen != "WHATSAPP"
                ):
                    raise ErrorDominio(
                        "inscripcion_sin_evidencia", "Nombre o consentimiento sin evidencia literal", 422
                    )
                ofrecido = conn.execute(
                    """SELECT contenido FROM mensaje WHERE conversacion_id=%s AND direccion='SALIENTE'
                    AND procedencia='VIVO'
                    AND secuencia<%s ORDER BY secuencia DESC LIMIT 20""",
                    (sujeto.conversation_id, fuente["secuencia"]),
                ).fetchall()
                if not any(
                    m["contenido"].get("type") == "interactive"
                    and op.consentimiento.texto in m["contenido"].get("body", "")
                    and any(b.get("id") == boton for b in _opciones(m["contenido"]))
                    for m in ofrecido
                ):
                    raise ErrorDominio(
                        "consentimiento_no_presentado",
                        "Debe presentarse el consentimiento antes de aceptarlo",
                        422,
                    )
            anterior = conn.execute(
                "SELECT * FROM solicitud_negocio WHERE ambito=%s AND operation_id=%s",
                (ambito, s.operation_id),
            ).fetchone()
            if anterior:
                if anterior["payload_hash"] != hash_peticion:
                    raise ErrorDominio("idempotencia_conflicto", "La operación ya tiene otro contenido", 409)
                return (
                    ResultadoOperacion.model_validate(anterior["resultado"])
                    if anterior["resultado"]
                    else self._pendiente(s)
                )
            utilizado = conn.execute(
                """SELECT 1 FROM solicitud_negocio WHERE conversacion_id=%s
                AND datos->'subject_ref'->>'message_id'=%s""",
                (sujeto.conversation_id, str(sujeto.message_id)),
            ).fetchone()
            if utilizado:
                raise ErrorDominio("mensaje_ya_utilizado", "El mensaje ya autoriza una operación", 409)
            pendiente = self._pendiente(s)
            conn.execute(
                """INSERT INTO solicitud_negocio(id,ambito,operation_id,conversacion_id,tipo,datos,
                autorizacion,expires_at,payload_hash,resultado) VALUES(%s,%s,%s,%s,%s,%s,%s,%s,%s,%s)""",
                (
                    nuevo_id(),
                    ambito,
                    s.operation_id,
                    sujeto.conversation_id,
                    op.type,
                    Jsonb(payload),
                    Jsonb(
                        {
                            "message_id": str(sujeto.message_id),
                            "publicacion_id": str(publicacion_id) if publicacion_id else None,
                        }
                    ),
                    s.expires_at,
                    hash_peticion,
                    Jsonb(pendiente.model_dump(mode="json", exclude_none=True)),
                ),
            )
            return pendiente

    @staticmethod
    def _sujeto(turno, mensaje):
        return SujetoCanal(
            account_id=turno["cuenta_id"],
            conversation_id=turno["id"],
            interlocutor=turno["interlocutor"],
            message_id=mensaje["id"],
            provider_message_id=mensaje["provider_message_id"],
            occurred_at=mensaje["occurred_at"],
            evidence_hash=mensaje["payload_hash"],
        )

    def _peticion_guardada(self, sujeto):
        with self.almacen.conexion() as conn:
            row = conn.execute(
                """SELECT datos FROM solicitud_negocio WHERE conversacion_id=%s
                AND datos->'subject_ref'->>'message_id'=%s ORDER BY created_at LIMIT 1""",
                (sujeto.conversation_id, str(sujeto.message_id)),
            ).fetchone()
        return SolicitudOperacion.model_validate(row["datos"]) if row else None

    def _inscripcion(self, turno, mensaje, publicacion_id, boton):
        with self.almacen.conexion() as conn:
            ofrecida = conn.execute(
                "SELECT contenido FROM publicacion WHERE id=%s AND ambito=%s",
                (publicacion_id, turno["ambito"]),
            ).fetchone()
            nombre = conn.execute(
                """SELECT o.valor FROM observacion o JOIN mensaje m ON m.id=o.mensaje_id
                WHERE o.conversacion_id=%s AND o.campo='nombre' AND m.secuencia<%s
                ORDER BY m.secuencia DESC LIMIT 1""",
                (turno["id"], mensaje["secuencia"]),
            ).fetchone()
            datos = _inscribible(ofrecida["contenido"]) if ofrecida else None
            restringidos = (
                _dias_de_su_campana(conn, turno["ambito"], turno["id"], datos["evento_id"]) if datos else None
            )
        if not datos or not nombre:
            raise ErrorDominio(
                "inscripcion_incompleta", "Faltan nombre o datos de inscripción aprobados", 422
            )
        dias = _dias_del_boton(boton, datos["facts"], restringidos)
        if not dias:
            raise ErrorDominio("dias_no_disponibles", "No quedan días abiertos para inscribirse", 422)
        return {
            "type": "INSCRIBIR",
            "nombre": nombre["valor"],
            "evento_id": datos["evento_id"],
            "dias": dias,
            **({"sin_mensajes": True} if boton.startswith(f"{INSCRIBIR_SIN_MENSAJES}:") else {}),
            "consentimiento": datos["consentimiento"]
            | {
                "occurred_at": mensaje["occurred_at"],
                "message_id": mensaje["id"],
                "origen": "WHATSAPP",
            },
        }

    async def _registro(self, sujeto, registro_id):
        return await self._buscar_registro(
            sujeto,
            lambda r: r.registro_id == registro_id,
            ("registro_no_visible", "El registro no corresponde a este canal"),
        )

    async def _registro_sin_mensajes(self, sujeto):
        """El registro de esta persona que se inscribió sin recibir mensajes (el CRM lo marca)."""
        return await self._buscar_registro(
            sujeto,
            lambda r: bool(r.sin_mensajes) and r.estado in ("REGISTRADO", "CONFIRMADO"),
            (NADA_QUE_ACEPTAR, "No hay una inscripción sin mensajes"),
        )

    @staticmethod
    def _consentimiento_del_evento(turno, mensaje, registro) -> dict:
        """El texto de consentimiento que se le mostró al inscribirse (el del evento publicado)."""
        for publicacion in turno["publicaciones"]:
            datos = _inscribible(publicacion["contenido"])
            if datos and datos["evento_id"] == str(registro.evento_id):
                return datos["consentimiento"] | {
                    "occurred_at": mensaje["occurred_at"],
                    "message_id": mensaje["id"],
                    "origen": "WHATSAPP",
                }
        raise ErrorDominio(NADA_QUE_ACEPTAR, "El evento ya no está publicado", 422)

    async def _registro_del_dia(self, sujeto, dia_id):
        """El registro de esta persona que tiene ese día (la entrada de un día no dice el registro)."""
        return await self._buscar_registro(
            sujeto, lambda r: dia_id in r.dias, (DIA_YA_LIBERADO, "Ese día no está en ninguna inscripción")
        )

    async def _buscar_registro(self, sujeto, es_el_buscado, no_encontrado):
        identidad = await self.crm.resolver_identidad(
            ResolverIdentidad(subject_ref=sujeto, proposito="CONSULTAR_REGISTRO")
        )
        if identidad.estado != "VINCULADA":
            raise ErrorDominio(
                "identidad_no_vinculada", "No se encontró un registro verificado para este canal", 422
            )
        cursor = None
        for _ in range(10):
            pagina = await self.crm.registros(identidad, limit=100, cursor=cursor)
            registro = next((r for r in pagina["items"] if es_el_buscado(r)), None)
            if registro:
                operacion = await self.crm.resolver_identidad(
                    ResolverIdentidad(subject_ref=sujeto, proposito="OPERACION")
                )
                if operacion.estado != "VINCULADA":
                    raise ErrorDominio("identidad_no_vinculada", "No se pudo acreditar la operación", 422)
                return operacion, registro
            cursor = pagina["next_cursor"]
            if not cursor:
                break
        raise ErrorDominio(*no_encontrado, 404)

    @staticmethod
    def _nombre_literal(entradas, permitir_suelto: bool) -> tuple[str, str] | None:
        """Nombre declarado literalmente por el interlocutor; terceros o ambigüedad no cuentan."""
        for entrada in reversed(entradas):
            if entrada["tipo"] != "text":
                continue
            texto = entrada["texto"].strip()
            match = (
                PATRONES["nombre"].fullmatch(texto)
                or PREFIJO_NOMBRE.fullmatch(texto)
                or NOMBRE_EN_FRASE.search(texto)
            )
            valor = limpiar_nombre(match.group(1) if match else (texto if permitir_suelto else ""))
            palabras = valor.lower().split()
            if (
                valor
                and len(valor) <= 80
                and NOMBRE_LITERAL.fullmatch(valor)
                and parece_nombre(valor)
                # Tras pedir el nombre se admite «Lali» o «Rosa Pérez», pero no un saludo ni un «sí» suelto.
                and (match or permitir_suelto)
                and (match or not _no_es_un_nombre(palabras))
                and not (match and palabras[0] in NO_NOMBRE_TRAS_SOY)
                and " y " not in f" {valor.lower()} "
                and not REFERENTE_AMBIGUO.search(valor)
            ):
                return valor, entrada["texto"]
        return None

    @staticmethod
    def _ultimo_saliente(turno) -> str:
        salientes = [m for m in turno["historial"] if m["direccion"] == "SALIENTE"]
        return (salientes[-1]["texto"] or "") if salientes else ""

    def _pidio_nombre(self, turno) -> bool:
        return self._ultimo_saliente(turno) in PIDEN_NOMBRE

    def _nombre_que_escribio(self, turno) -> tuple[str, str] | None:
        """El nombre que escribió tras pedírselo o, si se le preguntó «¿Te inscribo como X?», el de 2 o más
        palabras que da en vez de tocar «Otro nombre»."""
        entradas = turno["entradas"]
        if self._pidio_nombre(turno):
            return self._nombre_literal(entradas, True)
        if self._ultimo_saliente(turno).startswith(PREFIJO_CONFIRMA):
            escrito = (entradas[-1].get("texto") or "") if entradas[-1]["tipo"] == "text" else ""
            return self._nombre_literal(entradas, len(escrito.split()) >= 2)
        return self._nombre_literal(entradas, False)

    def _confirmo_nombre(self, turno) -> bool:
        """Se le preguntó «¿Te inscribo como …?» y contesta con un «sí» escrito."""
        if not self._ultimo_saliente(turno).startswith(PREFIJO_CONFIRMA):
            return False
        escrito = (turno["entradas"][-1].get("texto") or "").strip()
        return turno["entradas"][-1]["tipo"] == "text" and bool(SI_ESCRITO.match(escrito))

    def _nombre_conocido(self, turno) -> str | None:
        with self.almacen.conexion() as conn:
            return nombre_conocido(conn, turno)

    def _quiere_inscribirse(self, turno) -> bool:
        # «Quiero inscribirme» (dicho como sea) lo entiende el modelo: llega como turno["intencion"].
        # Aquí solo lo determinista: el enlace del evento y el paso en que se pidió el nombre.
        textos = [e["texto"] for e in turno["entradas"] if e["tipo"] == "text"]
        texto = " ".join(textos).lower()
        for publicacion in turno["publicaciones"]:
            datos = _inscribible(publicacion["contenido"])
            slug = str(datos["facts"].get("slug") or "").lower() if datos else ""
            # El enlace del evento lleva su slug; entrar por él equivale a pedir la inscripción.
            if len(slug) >= 3 and slug in texto:
                return True
        if self._pidio_nombre(turno):
            return self._nombre_literal(turno["entradas"], True) is not None or self._intento_de_nombre(turno)
        if self._ultimo_saliente(turno).startswith(PREFIJO_CONFIRMA):
            return self._confirmo_nombre(turno) or self._nombre_que_escribio(turno) is not None
        return False

    @staticmethod
    def _intento_de_nombre(turno) -> bool:
        """Contesta a «¿cómo te llamas?» con algo corto que no es pregunta ni nombre («no sé», «ok»): se
        reformula la pregunta en vez de dejarlo sin respuesta. Si pregunta otra cosa, lo atiende el flujo."""
        ultima = turno["entradas"][-1]
        texto = (ultima.get("texto") or "").strip()
        return (
            ultima["tipo"] == "text" and 0 < len(texto.split()) <= 4 and "?" not in texto and "¿" not in texto
        )

    @staticmethod
    def _eventos_que_nombra(eventos: list, texto: str, textos: list[str], momento: datetime) -> list:
        """De varios eventos, los que la persona nombró (spec 021): por el enlace de su evento (slug), por su
        nombre («el de finanzas», «el retiro») o por un día que solo ellos tienen abierto («quiero ir el
        jueves»). Si nombra uno solo, va directo a ese; si son varios, el menú trae solo esos; si nada
        encaja, el menú trae todos."""
        por_slug = [
            e
            for e in eventos
            if len(str(e[1]["facts"].get("slug") or "")) >= 3 and str(e[1]["facts"]["slug"]).lower() in texto
        ]
        if len(por_slug) == 1:
            return por_slug
        nombrados = eventos_nombrados([e[0] for e in eventos], texto)
        candidatos = [e for e in eventos if e[1]["evento_id"] in nombrados] or eventos
        if len(candidatos) > 1:
            con_el_dia = [e for e in candidatos if dia_del_tramo(textos, _con_fecha(e[2]), momento)]
            candidatos = con_el_dia or candidatos
        return candidatos

    def _preguntar_nombre(self, turno, conocido: str | None) -> Propuesta:
        """Si ya lo conoce, lo confirma con botones; si no, lo pregunta sin pedir formato. Nunca repite la
        misma pregunta: si lo escrito no era un nombre la reformula una vez y después pasa a una persona."""
        anterior = self._ultimo_saliente(turno)
        if anterior == PEDIR_NOMBRE_OTRA_VEZ:
            return Propuesta(
                respuesta=SIN_NOMBRE_PASA_A_PERSONA, derivar=True, motivo="inscripcion_sin_nombre"
            )
        if anterior == PEDIR_NOMBRE:
            return Propuesta(respuesta=PEDIR_NOMBRE_OTRA_VEZ, motivo="inscripcion_pide_nombre_otra_vez")
        if conocido and not anterior.startswith(PREFIJO_CONFIRMA):
            cuerpo = CONFIRMAR_NOMBRE.format(nombre=conocido)
            contenido = ContenidoInteractivo(
                type="interactive",
                body=cuerpo,
                buttons=[{"id": NOMBRE_SI, "title": "Sí"}, {"id": NOMBRE_OTRO, "title": "Otro nombre"}],
            )
            return PropuestaInteractiva(
                respuesta=cuerpo, contenido=contenido, motivo="inscripcion_confirma_nombre"
            )
        return Propuesta(respuesta=PEDIR_NOMBRE, motivo="inscripcion_pide_nombre")

    def _ofrecer_inscripcion(self, turno, partes) -> Propuesta:
        """Menú de evento/días y consentimiento con botones; aceptar exige pulsar uno de ellos."""
        momento = ahora()
        if partes == NOMBRE_OTRO.split(":"):
            return Propuesta(respuesta=PEDIR_NOMBRE, motivo="inscripcion_pide_nombre")
        eventos = []
        for publicacion in turno["publicaciones"]:
            datos = _inscribible(publicacion["contenido"])
            dias = _dias_abiertos(datos["facts"], momento) if datos else []
            if datos and dias:
                eventos.append((publicacion, datos, dias))
        eventos.sort(key=lambda e: (proxima_fecha(e[1]["facts"]), e[1]["nombre"], str(e[0]["id"])))
        # Lo dicho desde la última oferta (evento y día) sirve aunque el nombre se haya pedido en medio.
        textos = textos_del_tramo(turno["historial"], turno["entradas"], momento)
        texto = " ".join(textos).lower()
        # «Otro día» (`evento:{id}:lista`) pide la lista de días aunque el texto haya nombrado uno.
        lista_pedida = partes[0] == "evento" and partes[2:] == ["lista"]
        if partes[0] == "evento":
            if len(partes) not in (2, 3) or (len(partes) == 3 and not lista_pedida):
                raise ValueError("Botón inválido")
            elegido = str(UUID(partes[1]))
            eventos = [e for e in eventos if str(e[0]["id"]) == elegido]
            if not eventos:
                return Propuesta(respuesta=NO_DISPONIBLE, derivar=True, motivo="publicacion_no_vigente")
        else:
            eventos = self._eventos_que_nombra(eventos, texto, textos, momento)
        if not eventos:
            return Propuesta(respuesta=SIN_INSCRIPCION, motivo="menu_sin_inscripcion")
        captados = []
        with self.almacen.conexion() as conn:
            observado = conn.execute(
                """SELECT 1 FROM observacion WHERE conversacion_id=%s AND campo='nombre' LIMIT 1""",
                (turno["id"],),
            ).fetchone()
        literal = self._nombre_que_escribio(turno)
        conocido = None
        if not literal and not observado:
            conocido = self._nombre_conocido(turno)
        if literal:
            captados = [DatoCaptado(campo="nombre", valor=literal[0], evidencia=literal[1])]
        elif conocido and (partes == NOMBRE_SI.split(":") or self._confirmo_nombre(turno)):
            captados = [DatoCaptado(campo="nombre", valor=conocido, evidencia=turno["entradas"][-1]["texto"])]
        elif not observado:
            return self._preguntar_nombre(turno, conocido)
        if len(eventos) > 3:
            # Como el menú heredado: más de tres eventos van en una lista de hasta diez filas.
            cuerpo = "¿En qué evento quieres inscribirte? Pulsa «Ver eventos» y elige uno."
            if len(eventos) > 10:
                cuerpo += "\nHay más eventos; el equipo puede ayudarte con otros."
            contenido = ContenidoInteractivo(
                type="interactive",
                body=cuerpo,
                button_text="Ver eventos",
                rows=[
                    {
                        "id": f"evento:{p['id']}",
                        "title": _titulo(datos["nombre"], 24),
                        "description": _titulo(", ".join(d["etiqueta"] for d in dias[:6]), 72) or None,
                    }
                    for p, datos, dias in eventos[:10]
                ],
            )
            return PropuestaInteractiva(
                respuesta=contenido.body, contenido=contenido, datos=captados, motivo="menu_inscripcion"
            )
        if len(eventos) > 1:
            lineas = [
                f"- {datos['nombre'][:60]}: {', '.join(d['etiqueta'] for d in dias[:6])}"
                for _, datos, dias in eventos
            ]
            cuerpo = "¿En qué evento quieres inscribirte?\n" + "\n".join(lineas)
            contenido = ContenidoInteractivo(
                type="interactive",
                body=cuerpo[:1024],
                buttons=[
                    {"id": f"evento:{p['id']}", "title": _titulo(datos["nombre"])} for p, datos, _ in eventos
                ],
            )
            return PropuestaInteractiva(
                respuesta=contenido.body, contenido=contenido, datos=captados, motivo="menu_inscripcion"
            )
        publicacion, datos, dias = eventos[0]
        pid = publicacion["id"]
        with self.almacen.conexion() as conn:
            propios = _dias_de_su_campana(conn, turno["ambito"], turno["id"], datos["evento_id"])
        inscribe_todos = len(dias) if propios is None else sum(1 for d in dias if d["id"] in propios)
        if propios is not None:
            # Llegó por el enlace (c:…) de una campaña limitada a días: solo esos, salvo que la persona
            # nombre otro día abierto del evento: gana la persona y se le propone ese (la campaña sigue
            # siendo la suya, con sus métricas y su precio).
            fuera = None if lista_pedida else dia_del_tramo(textos, _con_fecha(dias), momento)
            dias = [d for d in dias if d["id"] in propios or d["id"] == fuera]
            if not dias:
                return Propuesta(respuesta=SIN_INSCRIPCION, motivo="menu_sin_inscripcion")
        if len(dias) > 1:
            nombrado = None if lista_pedida else dia_del_tramo(textos, _con_fecha(dias), momento)
            resumen, cierre, botones, filas = _oferta_por_dia(pid, dias, nombrado, inscribe_todos)
        else:
            botones = [
                {"id": f"inscribir:{pid}", "title": "Acepto e inscribo"},
                {"id": f"{INSCRIBIR_SIN_MENSAJES}:{pid}", "title": SIN_MENSAJES},
            ]
            resumen = f"Fechas: {', '.join(d['etiqueta'] for d in dias)}"
            cierre = "Si estás de acuerdo, pulsa una opción para aceptar e inscribirte. " + SIN_MENSAJES_AYUDA
            filas = None
        cuerpo = (
            f"Inscripción: {datos['nombre']}\n{resumen}\n\n{datos['consentimiento']['texto']}\n\n{cierre}"
        )
        if len(cuerpo) > 1024:
            # Recortar el consentimiento cambiaría lo aceptado: mejor atención humana.
            return Propuesta(
                respuesta="Para inscribirte, el equipo te compartirá la autorización completa.",
                derivar=True,
                motivo="consentimiento_extenso",
                datos=captados,
            )
        if filas:
            contenido = ContenidoInteractivo(
                type="interactive", body=cuerpo, button_text="Elegir día", rows=filas
            )
        else:
            contenido = ContenidoInteractivo(type="interactive", body=cuerpo, buttons=botones)
        return PropuestaInteractiva(
            respuesta=cuerpo, contenido=contenido, datos=captados, motivo="oferta_consentimiento"
        )

    async def _registros_de(self, turno, mensaje) -> list | None:
        """Las inscripciones de esta persona según el CRM; `None` si no se pudo saber."""
        try:
            async with asyncio.timeout(min(6, self.almacen.settings.lease_seconds - 3)):
                identidad = await self.crm.resolver_identidad(
                    ResolverIdentidad(
                        subject_ref=self._sujeto(turno, mensaje), proposito="CONSULTAR_REGISTRO"
                    )
                )
                if identidad.estado != "VINCULADA":
                    return None
                return (await self.crm.registros(identidad, limit=100))["items"]
        except (ErrorDominio, TimeoutError):
            return None

    async def _ofrecer_entrada(self, turno, mensaje) -> Propuesta | None:
        """«Quiero mi entrada del sábado»: ofrece el botón de esa entrada (o la lista de sus días si no nombra
        uno). Escribirlo no entrega nada: la entrega la autoriza pulsar el botón. Nunca pasa al equipo."""
        texto = " ".join(e["texto"] for e in turno["entradas"] if e["tipo"] == "text").lower()
        plano = sin_tildes(texto)
        pide_la_suya = PIDE_ENTRADA.search(plano) and not ENTRADA_DE_OTROS.search(plano)
        if not pide_la_suya or turno["cuenta_id"] not in self.crm.cuentas:
            return None
        registros = await self._registros_de(turno, mensaje)
        vigentes = [r for r in registros or [] if r.estado in ("REGISTRADO", "CONFIRMADO")]
        if len(vigentes) != 1:
            return None
        registro = vigentes[0]
        etiquetas = {}
        for publicacion in turno["publicaciones"]:
            datos = _inscribible(publicacion["contenido"])
            if datos and datos["evento_id"] == str(registro.evento_id):
                etiquetas = {
                    d["id"]: d for d in _dias_publicados(datos["facts"]) if UUID(d["id"]) in registro.dias
                }
        # Un día que ya pasó (por la fecha de Lima) no tiene entrada que pedir.
        hoy = fecha_en_lima(ahora())
        etiquetas = {i: d for i, d in etiquetas.items() if d["fecha"] is None or d["fecha"] >= hoy}
        if not etiquetas:
            return None
        nombrado = dia_nombrado(texto, _con_fecha(list(etiquetas.values())), ahora())
        dias = [nombrado] if nombrado else list(etiquetas)
        cuerpo = "Aquí está tu entrada. Pulsa el botón y te la envío."
        if not nombrado and len(dias) > 1:
            cuerpo = "¿De qué día quieres tu entrada? Elígelo en la lista y te la envío."
        contenido = self._pedir_entrada(
            registro.registro_id, dias, {d: _nombre_dia(etiquetas[d]) for d in dias}, cuerpo
        )
        return PropuestaInteractiva(
            respuesta=cuerpo,
            contenido=ContenidoInteractivo.model_validate(contenido),
            motivo="oferta_entrada_del_dia",
        )

    async def _ofrecer_sumar_dia(self, turno, mensaje) -> Propuesta | None:
        """De quien ya está inscrito: «también el viernes» ofrece sumar ese día sin perder los suyos;
        «mejor el sábado» o «solo el sábado», cambiar su inscripción a ese día.

        Solo propone con un botón; si no hay un único día claro, no dice nada (sigue el modelo)."""
        texto = " ".join(e["texto"] for e in turno["entradas"] if e["tipo"] == "text").lower()
        plano = sin_tildes(texto)
        sumar = bool(SUMAR_DIA.search(plano))
        if not (sumar or CAMBIAR_DIA.search(plano)) or turno["cuenta_id"] not in self.crm.cuentas:
            return None
        registros = await self._registros_de(turno, mensaje)
        if registros is None:
            return None
        ofertas = []
        for r in registros:
            # Sumar o cambiar: gana el día que pide la persona, sea o no de los de su campaña.
            abiertos = _dias_abiertos_del_evento(turno, r.evento_id)
            nombrado = dia_nombrado(texto, _con_fecha(list(abiertos.values())), ahora())
            if r.estado not in ("REGISTRADO", "CONFIRMADO") or not nombrado:
                continue
            # Sumar pide un día que aún no tiene; cambiar, que su inscripción no sea ya solo ese día.
            if (UUID(nombrado) not in r.dias) if sumar else (set(r.dias) != {UUID(nombrado)}):
                ofertas.append((r, abiertos[nombrado]))
        if len(ofertas) != 1:
            return None
        registro, dia = ofertas[0]
        if sumar:
            accion, titulo = "sumar", f"Sumar {_nombre_dia(dia)}"
            cuerpo = (
                f"Ya estás inscrito. ¿Quieres sumar {_nombre_dia(dia)}? Conservas tus otros días "
                "y no hay otro cobro. Pulsa el botón para confirmarlo."
            )
        else:
            accion, titulo = "cambiar", f"Cambiar a {_nombre_dia(dia)}"
            cuerpo = (
                f"¿Quieres cambiar tu inscripción a {_nombre_dia(dia)}? Dejarías de ir a tus otros días "
                "y no hay otro cobro. Pulsa el botón para confirmarlo."
            )
        contenido = ContenidoInteractivo(
            type="interactive",
            body=cuerpo,
            buttons=[{"id": f"{accion}:{registro.registro_id}:{dia['id']}", "title": _titulo(titulo)}],
        )
        return PropuestaInteractiva(respuesta=cuerpo, contenido=contenido, motivo="oferta_sumar_dia")

    @staticmethod
    def _operacion_del_dia(boton: str, registro, dia: UUID) -> dict:
        """«Confirmo» confirma ese día; «No podré» lo suelta y deja los demás (si era el único, cancela)."""
        if boton == CONFIRMO_DIA:
            return {"type": "CONFIRMAR_DIA", "registro_id": registro.registro_id, "dia_id": dia}
        quedan = [d for d in registro.dias if d != dia]
        if not quedan:
            return {"type": "CANCELAR_PARTICIPACION", "registro_id": registro.registro_id}
        return {"type": "ELEGIR_DIAS", "registro_id": registro.registro_id, "dias": quedan}

    async def _cobrar_oferta(self, turno, mensaje, partes) -> Propuesta:
        """La oferta de pago que la persona eligió en la lista: el CRM crea su orden y le da el código."""
        try:
            registro_id, campana_id = UUID(partes[1]), UUID(partes[2])
            async with asyncio.timeout(min(6, self.almacen.settings.lease_seconds - 3)):
                identidad, registro = await self._registro(self._sujeto(turno, mensaje), registro_id)
                cobro = await self.crm.cobro(identidad, registro_id, campana_id)
        except (ErrorDominio, TimeoutError, ValueError, IndexError):
            return Propuesta(respuesta=OFERTA_SIN_COBRO, derivar=True, motivo="oferta_cobro_sin_crm")
        if cobro.estado == "SIN_CUPO":
            return Propuesta(respuesta=texto_sin_aforo_de(cobro), motivo="oferta_cobro_sin_cupo")
        if cobro.estado != "LISTA" or not cobro.texto:
            motivo = "oferta_cobro_" + cobro.estado.lower()
            return Propuesta(respuesta=OFERTA_SIN_COBRO, derivar=True, motivo=motivo)
        if len(cobro.metodos) > 1:
            # Spec 022: la cuenta ofrece varias formas de pago; la persona elige con botones.
            menu = pagos_metodos.menu(
                registro_id,
                campana_id,
                cobro.metodos,
                "Elegiste esa oferta. ",
                cobro.monto,
                cobro.moneda,
                motivo="oferta_cobro_elegir_metodo",
            )
            await asyncio.to_thread(self._anotar_menu, turno, registro_id, campana_id, menu)
            return menu
        plantilla = OFERTA_ELEGIDA_SIN_MENSAJES if registro.sin_mensajes else OFERTA_ELEGIDA
        return Propuesta(respuesta=plantilla.format(instruccion=cobro.texto), motivo="oferta_cobro_crm")

    def _anotar_menu(self, turno, registro_id, campana_id, menu) -> None:
        with self.almacen.conexion() as conn:
            pagos_metodos.anotar_menu(conn, turno["id"], registro_id, campana_id, menu)

    async def atender_turno(self, turno) -> Propuesta | None:
        """Los botones del usuario autorizan; el modelo nunca elige una acción comercial."""
        mensaje = turno["entradas"][-1]
        boton = opcion_elegida(mensaje["contenido"])
        partes = boton.split(":")
        # «Inscribirme» del menú (dominio/menu) llega como intención ya resuelta, con o sin botón.
        ofrecer = (
            partes[0] == "evento"
            or partes[0] == "nombre"
            or turno.get("intencion") == "inscribir"
            or (not boton and self._quiere_inscribirse(turno))
        )
        # ACEPTO escrito: quien se inscribió sin recibir mensajes acepta ahora (spec 021, D2).
        aceptar = not boton and not ofrecer and bool(ACEPTO.match(sin_tildes(mensaje["texto"] or "")))
        if (
            not ofrecer
            and not aceptar
            and partes[0]
            not in {
                "inscribir",
                "confirmar",
                "cancelar",
                "dias",
                "sumar",
                "cambiar",
                "qr",
                INSCRIBIR_SIN_MENSAJES,
                "oferta",
                CONFIRMO_DIA,
                NO_PODRE_DIA,
            }
        ):
            if not boton:
                return await self._ofrecer_entrada(turno, mensaje) or await self._ofrecer_sumar_dia(
                    turno, mensaje
                )
            return None
        if turno["cuenta_id"] not in self.crm.cuentas:
            return Propuesta(
                respuesta="Esta cuenta necesita revisión del equipo para tramitar la solicitud.",
                derivar=True,
                motivo="crm_cuenta_no_autorizada",
            )
        if partes[0] == "oferta":
            return await self._cobrar_oferta(turno, mensaje, partes)
        if ofrecer:
            try:
                return await asyncio.to_thread(self._ofrecer_inscripcion, turno, partes)
            except (ValidationError, ValueError):
                return Propuesta(
                    respuesta="La selección no contiene los datos necesarios. El equipo revisará el caso.",
                    derivar=True,
                    motivo="seleccion_comercial_invalida",
                )
        try:
            sujeto = self._sujeto(turno, mensaje)
            s = await asyncio.to_thread(self._peticion_guardada, sujeto)
            publicacion_id = None
            if s is None:
                if partes[0] in ("inscribir", INSCRIBIR_SIN_MENSAJES) and len(partes) in (2, 3):
                    publicacion_id = UUID(partes[1])
                    op = await asyncio.to_thread(self._inscripcion, turno, mensaje, publicacion_id, boton)
                    vinculo, version = None, None
                elif aceptar:
                    async with asyncio.timeout(min(6, self.almacen.settings.lease_seconds - 3)):
                        identidad, registro = await self._registro_sin_mensajes(sujeto)
                    vinculo, version = identidad.vinculo_id, registro.business_version
                    op = {
                        "type": "ACEPTAR_MENSAJES",
                        "registro_id": registro.registro_id,
                        "consentimiento": self._consentimiento_del_evento(turno, mensaje, registro),
                    }
                elif partes[0] in (CONFIRMO_DIA, NO_PODRE_DIA):
                    if len(partes) != 2:
                        raise ValueError("Botón inválido")
                    dia = UUID(partes[1])
                    async with asyncio.timeout(min(6, self.almacen.settings.lease_seconds - 3)):
                        identidad, registro = await self._registro_del_dia(sujeto, dia)
                    vinculo, version = identidad.vinculo_id, registro.business_version
                    op = self._operacion_del_dia(partes[0], registro, dia)
                else:
                    if len(partes) not in (2, 3):
                        raise ValueError("Botón inválido")
                    registro_id = UUID(partes[1])
                    async with asyncio.timeout(min(6, self.almacen.settings.lease_seconds - 3)):
                        identidad, registro = await self._registro(sujeto, registro_id)
                    vinculo, version = identidad.vinculo_id, registro.business_version
                    op = {
                        "type": {
                            "confirmar": "CONFIRMAR_PARTICIPACION",
                            "cancelar": "CANCELAR_PARTICIPACION",
                            "dias": "ELEGIR_DIAS",
                            "sumar": "ELEGIR_DIAS",
                            "cambiar": "ELEGIR_DIAS",
                            "qr": "REENVIAR_QR",
                        }[partes[0]],
                        "registro_id": registro_id,
                    }
                    if partes[0] == "dias" and len(partes) == 3:
                        op["dias"] = [UUID(d) for d in partes[2].split(",")]
                    elif partes[0] in ("sumar", "cambiar") and len(partes) == 3:
                        nuevo = UUID(partes[2])
                        abiertos = _dias_abiertos_del_evento(turno, registro.evento_id)
                        if str(nuevo) not in abiertos:
                            raise ErrorDominio("dias_no_disponibles", "Ese día ya no admite inscripción", 422)
                        # Sumar conserva los días que ya tiene; cambiar deja solo el nuevo.
                        conservados = (
                            [] if partes[0] == "cambiar" else [d for d in registro.dias if d != nuevo]
                        )
                        op["dias"] = [*conservados, nuevo]
                    elif partes[0] == "qr" and len(partes) == 3:
                        op["dia_id"] = UUID(partes[2])
                s = SolicitudOperacion(
                    operation_id=nuevo_id(),
                    subject_ref=sujeto,
                    vinculo_id=vinculo,
                    expected_version=version,
                    operation=op,
                    request_evidence=mensaje["texto"],
                    expires_at=ahora() + timedelta(minutes=5),
                    correlation_id=nuevo_id(),
                )
                await asyncio.to_thread(self.solicitar, s, publicacion_id, turno)
            # Resultado pendiente nunca promete IDs, inscripción ni asistencia aplicada.
            return Propuesta(
                respuesta=RESERVANDO,
                motivo="solicitud_comercial_guardada",
            )
        except ErrorDominio as error:
            if error.code == NADA_QUE_ACEPTAR:
                return None  # ACEPTO de quien no tiene nada que aceptar: lo atiende el flujo de siempre
            if error.code == DIA_YA_LIBERADO:
                # Un botón viejo de una entrada que ya soltó: se le dice, no se pasa al equipo.
                return Propuesta(respuesta=DIA_FUERA_DE_INSCRIPCION, motivo=DIA_YA_LIBERADO)
            return Propuesta(
                respuesta="No pude confirmar esta solicitud. El equipo revisará el caso.",
                derivar=True,
                motivo=error.code,
            )
        except TimeoutError:
            return Propuesta(
                respuesta="No pude verificar el registro a tiempo. El equipo revisará el caso.",
                derivar=True,
                motivo="crm_temporal",
            )
        except (ValidationError, ValueError, KeyError):
            return Propuesta(
                respuesta="La selección no contiene los datos necesarios. El equipo revisará el caso.",
                derivar=True,
                motivo="seleccion_comercial_invalida",
            )

    def consultar(self, s: SolicitudOperacion) -> ResultadoOperacion:
        with self.almacen.conexion() as conn:
            row = conn.execute(
                """SELECT n.* FROM solicitud_negocio n JOIN conversacion c ON c.id=n.conversacion_id
                WHERE n.operation_id=%s AND n.conversacion_id=%s AND c.cuenta_id=%s""",
                (s.operation_id, s.subject_ref.conversation_id, s.subject_ref.account_id),
            ).fetchone()
        if not row:
            raise ErrorDominio("operacion_no_visible", "Operación no visible", 404)
        if row["payload_hash"] != digest(s.model_dump(mode="json", exclude_none=True)):
            raise ErrorDominio("idempotencia_conflicto", "La operación tiene otro contenido", 409)
        return ResultadoOperacion.model_validate(row["resultado"])

    def _tomar(self):
        with self.almacen.conexion() as conn:
            row = conn.execute(
                """SELECT n.*,i.interlocutor,c.cuenta_id FROM solicitud_negocio n
                JOIN conversacion c ON c.id=n.conversacion_id JOIN identidad_canal i ON i.id=c.identidad_id
                WHERE n.estado='PENDIENTE' AND n.next_at<=now()
                AND (n.lease_until IS NULL OR n.lease_until<now())
                AND NOT EXISTS(SELECT 1 FROM solicitud_negocio p WHERE p.conversacion_id=n.conversacion_id
                    AND p.estado='PENDIENTE' AND (p.created_at,p.id)<(n.created_at,n.id))
                ORDER BY n.created_at LIMIT 1"""
            ).fetchone()
            if row:
                bloquear_sujeto(conn, row["ambito"], row["interlocutor"])
                cuenta = conn.execute(
                    "SELECT * FROM cuenta_canal WHERE id=%s FOR UPDATE", (row["cuenta_id"],)
                ).fetchone()
                convo = conn.execute(
                    "SELECT * FROM conversacion WHERE id=%s FOR UPDATE", (row["conversacion_id"],)
                ).fetchone()
                reclamado = conn.execute(
                    """SELECT * FROM solicitud_negocio WHERE id=%s AND estado='PENDIENTE' AND next_at<=now()
                    AND (lease_until IS NULL OR lease_until<now()) FOR UPDATE SKIP LOCKED""",
                    (row["id"],),
                ).fetchone()
                if not reclamado:
                    return None
                row.update(reclamado)
                row["suspendida"] = (
                    convo["atencion"] != "AUTOMATICA" or cuenta["bot_pausado"] or cuenta["fase"] != "NUEVO"
                )
                token = uuid4()
                conn.execute(
                    """UPDATE solicitud_negocio SET worker_token=%s,
                    lease_until=now()+(%s * interval '1 second'),
                    intentos=intentos+1,revision=revision+1 WHERE id=%s""",
                    (token, self.almacen.settings.lease_seconds, row["id"]),
                )
                row["worker_token"] = token
            return row

    def _suprimido(self, row, s):
        with self.almacen.conexion() as conn:
            return bool(
                conn.execute(
                    "SELECT 1 FROM supresion WHERE ambito=%s AND interlocutor=%s",
                    (row["ambito"], s.subject_ref.interlocutor),
                ).fetchone()
            )

    def _terminar(self, row, resultado):
        if (
            resultado.operation_id != UUID(str(row["operation_id"]))
            or resultado.request_hash != row["payload_hash"]
        ):
            raise ErrorDominio("crm_protocolo_invalido", "Resultado comercial incoherente", 502)
        s = SolicitudOperacion.model_validate(row["datos"])
        if resultado.estado == "APLICADA":
            registro = resultado.crm_ids.get("registro_id")
            if (
                registro is None
                or (s.operation.type != "INSCRIBIR" and registro != s.operation.registro_id)
                or (s.operation.type == "REENVIAR_QR" and not resultado.crm_ids.get("ticket_id"))
            ):
                raise ErrorDominio("crm_protocolo_invalido", "Faltan IDs comerciales de la acción", 502)
        with self.almacen.conexion() as conn:
            conn.execute(
                """UPDATE solicitud_negocio SET estado=%s,resultado=%s,revision=revision+1,
                worker_token=NULL,lease_until=NULL,next_at=%s
                WHERE id=%s AND worker_token=%s AND lease_until>now()""",
                (
                    resultado.estado,
                    Jsonb(resultado.model_dump(mode="json", exclude_none=True)),
                    ahora() + timedelta(seconds=min(300, 2 ** min(row["intentos"] + 1, 8))),
                    row["id"],
                    row["worker_token"],
                ),
            )

    @staticmethod
    def _texto_resultado(s, r, boton: str = ""):
        if r.reason == SIN_AFORO:
            return texto_sin_aforo_de(r.sin_aforo)
        if r.reason == PAGO_PENDIENTE:
            sin = sin_mensajes(s, r)
            if r.estado == "APLICADA" and r.instruccion_pago is not None:
                # Spec 018: la campaña cobra con el CRM y la orden ya existe: cómo pagar, sin esperar a nadie.
                plantilla = INSCRITO_CON_COBRO_SIN_MENSAJES if sin else INSCRITO_CON_COBRO
                return plantilla.format(instruccion=r.instruccion_pago.texto)
            if r.estado == "APLICADA":
                return INSCRITO_PAGO_PENDIENTE_SIN_MENSAJES if sin else INSCRITO_PAGO_PENDIENTE
            return ENTRADA_PAGO_PENDIENTE
        if r.estado == "APLICADA":
            if boton.startswith(f"{NO_PODRE_DIA}:"):
                return {"ELEGIR_DIAS": DIA_LIBERADO, "CANCELAR_PARTICIPACION": ULTIMO_DIA_LIBERADO}[
                    s.operation.type
                ]
            if sin_mensajes(s, r):
                return SIN_MENSAJES_AVISO
            return {
                "INSCRIBIR": ENTRADA_DE_CADA_DIA,
                "ACEPTAR_MENSAJES": MENSAJES_ACEPTADOS,
                "CONFIRMAR_PARTICIPACION": "Tu participación quedó confirmada.",
                "CONFIRMAR_DIA": DIA_CONFIRMADO,
                "CANCELAR_PARTICIPACION": "Tu participación quedó cancelada.",
                "ELEGIR_DIAS": "La selección de días quedó actualizada.",
                "REENVIAR_QR": "Tu entrada fue reemitida; la anterior ya no es válida.",
            }[s.operation.type]
        if r.reason in (
            "publicacion_retirada",
            "publicacion_vencida",
            "catalogo_cambiado",
            "dias_no_disponibles",
        ):
            return "Esa inscripción ya no está disponible con esos datos. El equipo revisará el caso."
        return {
            "RECHAZADA": "No se aplicó la solicitud. El equipo revisará el caso.",
            "CONFLICTO": "El registro cambió antes de aplicar tu solicitud. El equipo revisará el caso.",
            "EXPIRADA": "La solicitud caducó antes de aplicarse. El equipo te ayudará a continuar.",
        }[r.estado]

    def _salidas(self, conn, row, s, r) -> tuple[list[tuple[str, dict]], bool]:
        """Contenidos del acuse y si deriva; nunca anuncia nada que el CRM no haya aplicado."""
        boton = self._boton_de_origen(conn, s)
        texto = self._texto_resultado(s, r, boton)
        if r.estado != "APLICADA":
            return [("resultado", {"type": "text", "body": texto})], True
        tipo = s.operation.type
        if r.reason == SIN_AFORO:
            # Sin aforo: sin botones de QR ni de pago; queda en la lista de espera, sin derivar.
            return [("resultado", {"type": "text", "body": texto})], False
        if r.reason == PAGO_PENDIENTE:
            # Inscrito sin entrada: nada de botones de QR. Con la instrucción de pago del CRM, la persona paga
            # sola; si el evento tiene varias ofertas distintas, elige una (spec 021); si no, una persona del
            # equipo sigue con el pago.
            if tipo == "INSCRIBIR" and r.instruccion_pago is not None and len(r.instruccion_pago.metodos) > 1:
                # Spec 022: varias formas de pago. El menú lo arma el código con lo que el CRM ofrece.
                intro = "Tu inscripción quedó registrada. Tu entrada se emite cuando se confirme tu pago."
                if sin_mensajes(s, r):
                    intro += pagos_metodos.SIN_RECORDATORIOS
                registro = r.crm_ids["registro_id"]
                menu = pagos_metodos.menu(
                    registro,
                    None,
                    r.instruccion_pago.metodos,
                    intro + " ",
                    r.instruccion_pago.monto,
                    r.instruccion_pago.moneda,
                )
                pagos_metodos.anotar_menu(conn, s.subject_ref.conversation_id, registro, None, menu)
                return [("resultado", menu.contenido.model_dump(mode="json", exclude_none=True))], False
            if tipo == "INSCRIBIR" and r.instruccion_pago is None:
                if filas := self._ofertas_de_pago(conn, row, s, r):
                    lista = {
                        "type": "interactive",
                        "body": OFERTA_DE_PAGO,
                        "button_text": "Elegir oferta",
                        "rows": filas,
                    }
                    return [("resultado", lista)], False
            return [("resultado", {"type": "text", "body": texto})], r.instruccion_pago is None
        if tipo == "INSCRIBIR":
            registro = r.crm_ids["registro_id"]
            etiquetas, facts = {}, {}
            publicacion_id = row["autorizacion"].get("publicacion_id")
            if publicacion_id:
                publicada = conn.execute(
                    "SELECT contenido FROM publicacion WHERE id=%s AND ambito=%s",
                    (publicacion_id, row["ambito"]),
                ).fetchone()
                facts = (publicada["contenido"].get("facts") or {}) if publicada else {}
                etiquetas = {d["id"]: _nombre_dia(d) for d in _dias_publicados(facts)}
            hoy = fecha_en_lima(ahora())
            fechas = {d["id"]: d["fecha"] for d in _dias_publicados(facts)}
            dias = [str(d) for d in s.operation.dias if fechas.get(str(d)) is None or fechas[str(d)] >= hoy]
            entregadas = self._imagenes_de_entradas(conn, row) if entrega_entradas(s, r) else []
            if r.campana_virtual:
                # Spec 047, B4: sin puerta no hay entrada. Solo el aviso, y el enlace del grupo como siempre.
                nombre = (s.operation.nombre or "").split(" ")[0]
                aviso = (
                    VIRTUAL_LISTO.format(nombre=nombre) if nombre else VIRTUAL_LISTO.replace(", {nombre}", "")
                )
                salidas = [("resultado", {"type": "text", "body": aviso})]
            elif entregadas:
                # Sin recibir mensajes: todas sus entradas ya, en este mismo acuse (spec 021, D2).
                salidas = [("resultado", {"type": "text", "body": texto}), *entregadas]
            elif dias:
                salidas = [("resultado", self._pedir_entrada(registro, dias, etiquetas, texto))]
            else:
                salidas = [("resultado", {"type": "text", "body": texto})]
            if grupo := self._grupo_del_evento(conn, row, facts.get("evento_id") if publicacion_id else None):
                salidas.append(("grupo", {"type": "text", "body": GRUPO_DEL_EVENTO.format(enlace=grupo[1])}))
            return salidas, False
        if boton.startswith(f"{NO_PODRE_DIA}:") and tipo == "ELEGIR_DIAS":
            if filas := self._dias_para_sumar(conn, row, s, r, boton.partition(":")[2]):
                lista = {
                    "type": "interactive",
                    "body": texto + OTRO_DIA,
                    "button_text": "Elegir día",
                    "rows": filas,
                }
                return [("resultado", lista)], False
        if tipo in TIPOS_QR:
            if imagenes := self._imagenes_de_entradas(conn, row):
                return [("resultado", {"type": "text", "body": texto})] + imagenes, False
            aviso = texto + " El equipo te ayudará a recibir el QR."
            return [("resultado", {"type": "text", "body": aviso})], True
        return [("resultado", {"type": "text", "body": texto})], False

    @staticmethod
    def _ofertas_de_pago(conn, row, s, r) -> list[dict]:
        """Las ofertas de pago del evento que cobra el CRM, cuando son distintas y hay que elegir (spec 021).
        Una fila por campaña: el precio y su nombre. Con menos de dos no hay nada que elegir."""
        evento_id = str(r.crm_ids.get("evento_id"))
        elegidos = {str(d) for d in s.operation.dias}
        ofertas = []
        for publicacion in conocimiento.publicaciones(conn, row["ambito"]):
            contenido = publicacion["contenido"] or {}
            facts = contenido.get("facts") or {}
            if (
                contenido.get("type") == "CAMPANA"
                and not facts.get("variante_id")  # la variante repite la oferta de su campaña
                and str(facts.get("evento_id")) == evento_id
                and facts.get("acceso") == "PAGO"
                and facts.get("cobra_el_crm")
                # Solo las que valen para los días que eligió (sin días propios, la campaña vale para todos).
                and (not facts.get("dias") or elegidos & {str(d) for d in facts["dias"]})
                and (precio := monto(facts))
            ):
                fila = {
                    "id": f"oferta:{r.crm_ids['registro_id']}:{facts['campana_id']}",
                    "title": _titulo(precio, 24),
                    "description": _titulo(facts.get("nombre") or "", 72) or None,
                }
                ofertas.append((Decimal(str(facts["precio"])), facts.get("nombre") or "", fila))
        # De la más barata a la más cara: el mismo orden siempre, no el de llegada de las publicaciones.
        filas = [fila for _, _, fila in sorted(ofertas, key=lambda o: o[:2])]
        return filas[:MAX_FILAS_DE_ENTRADAS] if len(filas) > 1 else []

    @staticmethod
    def _imagenes_de_entradas(conn, row) -> list[tuple[str, dict]]:
        """Las entradas ya resueltas de esta operación, como imágenes privadas; vacío si no están listas."""
        if (row["autorizacion"].get("qr") or {}).get("estado") != "LISTO":
            return []
        medios = conn.execute(
            """SELECT id,dia_id FROM medio_saliente WHERE solicitud_id=%s AND eliminado_at IS NULL
            AND expires_at>now() ORDER BY created_at,id""",
            (row["id"],),
        ).fetchall()
        return [
            (
                f"qr:{m['dia_id']}",
                {"type": "image", "private_media_id": str(m["id"]), "caption": LEYENDA_QR},
            )
            for m in medios
        ]

    @staticmethod
    def _boton_de_origen(conn, s) -> str:
        """El botón que la persona tocó para pedir esta operación (vacío si escribió)."""
        fila = conn.execute(
            "SELECT contenido FROM mensaje WHERE id=%s", (s.subject_ref.message_id,)
        ).fetchone()
        return opcion_elegida(fila["contenido"]) if fila else ""

    @staticmethod
    def _pedir_entrada(registro, dias: list[str], etiquetas: dict, texto: str) -> dict:
        """Cómo pedir la entrada de un día: hasta tres, con botones; más, con una lista (hasta diez filas).

        Nunca se manda a la persona con el equipo por tener muchos días: la entrada de cada día también le
        llega sola la víspera."""
        opciones = [
            {"id": f"qr:{registro}:{d}", "title": f"Entrada {etiquetas.get(d, f'día {n}')}"}
            for n, d in enumerate(dias, 1)
        ]
        if len(opciones) <= 3:
            botones = [o | {"title": _titulo(o["title"])} for o in opciones]
            return {"type": "interactive", "body": texto, "buttons": botones}
        filas = [o | {"title": _titulo(o["title"], 24)} for o in opciones[:MAX_FILAS_DE_ENTRADAS]]
        cuerpo = texto
        if len(opciones) > MAX_FILAS_DE_ENTRADAS:
            cuerpo += " Para otro día, escríbeme cuál."
        return {"type": "interactive", "body": cuerpo, "button_text": "Pedir entrada", "rows": filas}

    @staticmethod
    def _dias_para_sumar(conn, row, s, r, soltado: str) -> list[dict]:
        """Filas `sumar:` con los días abiertos que la persona no tiene (ni el que acaba de soltar)."""
        evento_id = r.crm_ids.get("evento_id")
        tiene = {str(d) for d in s.operation.dias}
        restringidos = _dias_de_su_campana(conn, row["ambito"], row["conversacion_id"], evento_id)
        for publicacion in conocimiento.publicaciones(conn, row["ambito"]):
            datos = _inscribible(publicacion["contenido"])
            if datos and datos["evento_id"] == str(evento_id):
                return [
                    {
                        "id": f"sumar:{r.crm_ids['registro_id']}:{d['id']}",
                        "title": _titulo(_nombre_dia(d), 24),
                    }
                    for d in _dias_abiertos(datos["facts"], ahora())
                    if d["id"] not in tiene | {soltado} and (restringidos is None or d["id"] in restringidos)
                ][:MAX_FILAS_DE_ENTRADAS]
        return []

    @staticmethod
    def _grupo_del_evento(conn, row, evento_id) -> tuple[str, str] | None:
        """El grupo de WhatsApp del evento en que se acaba de inscribir (spec 013): (grupo_ref, enlace).

        Es el que el CRM puso a su campaña: la de su enlace `(c:…)` si llegó por una; si no, el de las
        campañas vigentes del evento cuando todas comparten uno. Un enlace que ya se le mandó no se repite,
        y el envío queda anotado como los de la captación."""
        if not evento_id:
            return None
        publicaciones = conocimiento.publicaciones(conn, row["ambito"])
        del_evento = [
            p["contenido"].get("facts") or {}
            for p in publicaciones
            if (p["contenido"] or {}).get("type") == "CAMPANA"
            and str((p["contenido"].get("facts") or {}).get("evento_id")) == str(evento_id)
        ]
        fila = conn.execute(
            """SELECT codigo FROM atribucion_campana WHERE conversacion_id=%s
            ORDER BY created_at DESC LIMIT 1""",
            (row["conversacion_id"],),
        ).fetchone()
        codigo = fila["codigo"].lower() if fila else None
        de_su_enlace = [c for c in del_evento if str(c.get("codigo") or "").lower() == codigo]
        # Llegó por una campaña de este evento: solo cuenta el grupo de ESA campaña. Si no tiene, no se manda
        # ninguno (antes caía al de las otras campañas, y a un inscrito gratis le llegaba el grupo VIP).
        campanas = de_su_enlace or [c for c in del_evento if not c.get("variante_id")]
        campanas = [c for c in campanas if c.get("grupo_whatsapp_id")]
        if len({c["grupo_whatsapp_id"] for c in campanas}) != 1:
            return None
        campana = campanas[0]
        grupo = next(
            (g for g in grupos.catalogo_de(publicaciones) if g.id == str(campana["grupo_whatsapp_id"])), None
        )
        if not grupo or not grupo.enlace:
            return None
        if conn.execute(
            "SELECT 1 FROM grupo_whatsapp_envio WHERE ambito=%s AND interlocutor=%s AND enlace=%s",
            (row["ambito"], row["interlocutor"], grupo.enlace),
        ).fetchone():
            return None
        conn.execute(
            """INSERT INTO grupo_whatsapp_envio(id,ambito,interlocutor,conversacion_id,campana_id,
            grupo_ref,enlace,motivo) VALUES(%s,%s,%s,%s,%s::uuid,%s,%s,%s)""",
            (
                nuevo_id(),
                row["ambito"],
                row["interlocutor"],
                row["conversacion_id"],
                campana.get("campana_id"),
                grupo.id,
                grupo.enlace,
                "EVENTO" if campana.get("grupo_origen") == "EVENTO" else "CAMPANA",
            ),
        )
        return grupo.id, grupo.enlace

    def notificar_una_vez(self) -> bool:
        """Publicar un acuse durable después de aplicar; nunca mientras controla un operador."""
        with self.almacen.conexion() as conn:
            row = conn.execute(
                """SELECT n.*,i.interlocutor,c.cuenta_id FROM solicitud_negocio n
                JOIN conversacion c ON c.id=n.conversacion_id JOIN identidad_canal i ON i.id=c.identidad_id
                JOIN cuenta_canal a ON a.id=c.cuenta_id
                WHERE n.estado<>'PENDIENTE' AND NOT(n.autorizacion ? 'notificacion')
                AND (c.atencion<>'AUTOMATICA' OR a.bot_pausado OR a.fase<>'NUEVO'
                    OR c.ultima_entrada IS NULL OR c.ultima_entrada<=now()-interval '24 hours'
                    OR EXISTS(SELECT 1 FROM supresion s
                        WHERE s.ambito=n.ambito AND s.interlocutor=i.interlocutor)
                    OR (c.worker_token IS NULL AND c.ultima_entrada_secuencia<=c.procesada_hasta
                        AND NOT EXISTS(SELECT 1 FROM envio e WHERE e.conversacion_id=c.id
                            AND (e.estado='PENDIENTE' OR """
                + frena("e")
                + """))
                        -- El acuse de una operación con QR espera a que la imagen esté resuelta.
                        AND (n.estado<>'APLICADA' OR NOT("""
                + ENTREGA_DE_ENTRADAS_SQL
                + """)
                            OR coalesce(n.autorizacion->'qr'->>'estado','PENDIENTE')<>'PENDIENTE')))
                ORDER BY n.created_at LIMIT 1"""
            ).fetchone()
            if not row:
                return False
            bloquear_sujeto(conn, row["ambito"], row["interlocutor"])
            cuenta = conn.execute(
                "SELECT * FROM cuenta_canal WHERE id=%s FOR UPDATE", (row["cuenta_id"],)
            ).fetchone()
            convo = conn.execute(
                "SELECT * FROM conversacion WHERE id=%s FOR UPDATE", (row["conversacion_id"],)
            ).fetchone()
            row = conn.execute(
                "SELECT * FROM solicitud_negocio WHERE id=%s FOR UPDATE", (row["id"],)
            ).fetchone() | {"interlocutor": row["interlocutor"], "cuenta_id": row["cuenta_id"]}
            if "notificacion" in row["autorizacion"]:
                return False
            baja = conn.execute(
                "SELECT 1 FROM supresion WHERE ambito=%s AND interlocutor=%s",
                (row["ambito"], row["interlocutor"]),
            ).fetchone()
            motivo = (
                "baja"
                if baja
                else (
                    "atencion_humana"
                    if convo["atencion"] != "AUTOMATICA"
                    else ("cuenta_suspendida" if cuenta["bot_pausado"] or cuenta["fase"] != "NUEVO" else None)
                )
            )
            if not motivo and (
                convo["ultima_entrada"] is None or (convo["ultima_entrada"] + timedelta(hours=24) <= ahora())
            ):
                motivo = "ventana_cerrada"
            if motivo:
                self._marcar_notificacion(conn, row, "OMITIDA", motivo)
                return True
            # Esperar a que el turno y sus envíos terminen evita invalidar el acuse pendiente de ese turno.
            if convo["worker_token"] or convo["ultima_entrada_secuencia"] > convo["procesada_hasta"]:
                return False
            if conn.execute(
                f"""SELECT 1 FROM envio WHERE conversacion_id=%s
                AND (estado='PENDIENTE' OR {frena()})""",
                (convo["id"],),
            ).fetchone():
                return False
            s, r = (
                SolicitudOperacion.model_validate(row["datos"]),
                ResultadoOperacion.model_validate(row["resultado"]),
            )
            if (
                r.estado == "APLICADA"
                and entrega_entradas(s, r)
                and (row["autorizacion"].get("qr") or {}).get("estado", "PENDIENTE") == "PENDIENTE"
            ):
                return False
            salidas, derivar = self._salidas(conn, row, s, r)
            grant = nuevo_id()
            revision, secuencia = convo["revision"] + 1, convo["secuencia"]
            conn.execute(
                """INSERT INTO autorizacion_envio(id,ambito,cuenta_id,interlocutor,
                finalidad,evidencia,valid_until) VALUES(%s,%s,%s,%s,'SERVICIO',%s,%s)""",
                (
                    grant,
                    row["ambito"],
                    row["cuenta_id"],
                    row["interlocutor"],
                    Jsonb(
                        {
                            "message_id": str(s.subject_ref.message_id),
                            "operation_id": str(s.operation_id),
                            "origen": "WHATSAPP",
                            "proposito": "resultado_solicitado",
                        }
                    ),
                    convo["ultima_entrada"] + timedelta(hours=24),
                ),
            )
            eid = None
            for clave, content in salidas:
                mid, envio_id = nuevo_id(), nuevo_id()
                eid = eid or envio_id
                secuencia += 1
                texto = content.get("body") or content.get("caption") or ""
                conn.execute(
                    """INSERT INTO mensaje(id,ambito,cuenta_id,conversacion_id,secuencia,direccion,tipo,texto,
                    contenido,payload_hash,occurred_at) VALUES(%s,%s,%s,%s,%s,'SALIENTE',%s,%s,%s,%s,%s)""",
                    (
                        mid,
                        row["ambito"],
                        row["cuenta_id"],
                        convo["id"],
                        secuencia,
                        content["type"],
                        texto,
                        Jsonb(content),
                        digest(content),
                        ahora(),
                    ),
                )
                # clock_timestamp conserva el orden texto -> imágenes dentro de la misma transacción.
                conn.execute(
                    """INSERT INTO envio(id,ambito,cuenta_id,conversacion_id,mensaje_id,idempotency_key,
                    payload_hash,origen,contenido,autorizacion,expected_revision,valid_until,derivacion,
                    created_at) VALUES(%s,%s,%s,%s,%s,%s,%s,'RESPUESTA',%s,%s,%s,%s,%s,clock_timestamp())""",
                    (
                        envio_id,
                        row["ambito"],
                        row["cuenta_id"],
                        convo["id"],
                        mid,
                        f"negocio:{s.operation_id}:{clave}",
                        digest(content),
                        Jsonb(content),
                        Jsonb({"id": str(grant), "revision": 1}),
                        revision,
                        ahora() + timedelta(minutes=5),
                        derivar,
                    ),
                )
            conn.execute(
                """UPDATE conversacion SET secuencia=%s,revision=%s,atencion=%s WHERE id=%s""",
                (secuencia, revision, "PENDIENTE_HUMANO" if derivar else "AUTOMATICA", convo["id"]),
            )
            self._marcar_notificacion(conn, row, "ENCOLADA", None, eid)
            return True

    @staticmethod
    def _marcar_notificacion(conn, row, estado, motivo, envio_id=None):
        datos = {"estado": estado, "motivo": motivo, "envio_id": str(envio_id) if envio_id else None}
        conn.execute(
            """UPDATE solicitud_negocio SET autorizacion=autorizacion||%s,revision=revision+1 WHERE id=%s""",
            (Jsonb({"notificacion": datos}), row["id"]),
        )
        conn.execute(
            """INSERT INTO auditoria(id,ambito,actor,accion,entidad,datos)
            VALUES(%s,%s,'herramientas-negocio','operacion:acuse',%s,%s)""",
            (nuevo_id(), row["ambito"], str(row["operation_id"]), Jsonb(datos)),
        )

    def _publicacion_invalida(self, row, s) -> str | None:
        publicacion_id = row["autorizacion"].get("publicacion_id")
        if not publicacion_id:
            return "catalogo_no_aprobado"
        with self.almacen.conexion() as conn:
            return _vigencia(conn, row["ambito"], UUID(publicacion_id), s.operation)

    async def una_vez(self) -> bool:
        row = await asyncio.to_thread(self._tomar)
        if not row:
            return await self._qr_una_vez()
        s = SolicitudOperacion.model_validate(row["datos"])
        try:
            bloqueo = None
            if row["suspendida"]:
                bloqueo = "atencion_humana"
            elif await asyncio.to_thread(self._suprimido, row, s):
                bloqueo = "baja"
            elif s.operation.type == "INSCRIBIR":
                # Una solicitud diferida se revalida al ejecutarse: retirada, caducidad o cambio.
                bloqueo = await asyncio.to_thread(self._publicacion_invalida, row, s)
            if bloqueo:
                if row["intentos"]:
                    # Un GET 404 después de perder el ACK puede preceder al commit remoto.
                    # Con toma, BAJA o retirada no repetir POST ni anunciar que no hubo efecto.
                    resultado = await self.crm.consultar_operacion(s) or self._pendiente(s).model_copy(
                        update={"reason": "resultado_desconocido"}
                    )
                else:
                    resultado = self._pendiente(s).model_copy(
                        update={"estado": "RECHAZADA", "reason": bloqueo}
                    )
            else:
                resultado = await self.crm.aplicar(s)
            await asyncio.to_thread(self._terminar, row, resultado)
        except ErrorDominio as e:
            estado = (
                "CONFLICTO"
                if e.status == 409
                else ("RECHAZADA" if e.status in (401, 403, 422) else "PENDIENTE")
            )
            resultado = self._pendiente(s).model_copy(update={"estado": estado, "reason": e.code})
            await asyncio.to_thread(self._terminar, row, resultado)
        return True

    # --- Entrega privada del QR: CRM autorizado -> almacenamiento propio -> outbox con política. ---

    def _tomar_qr(self):
        with self.almacen.conexion() as conn:
            row = conn.execute(
                """SELECT n.*,i.interlocutor,c.cuenta_id,c.atencion,a.bot_pausado,a.fase
                FROM solicitud_negocio n JOIN conversacion c ON c.id=n.conversacion_id
                JOIN identidad_canal i ON i.id=c.identidad_id JOIN cuenta_canal a ON a.id=c.cuenta_id
                WHERE n.estado='APLICADA' AND ("""
                + ENTREGA_DE_ENTRADAS_SQL
                + """)
                AND NOT(n.autorizacion ? 'notificacion')
                AND coalesce(n.autorizacion->'qr'->>'estado','PENDIENTE')='PENDIENTE'
                AND coalesce((n.autorizacion->'qr'->>'next_at')::timestamptz,'-infinity')<=now()
                AND (n.lease_until IS NULL OR n.lease_until<now())
                ORDER BY n.created_at FOR UPDATE OF n SKIP LOCKED LIMIT 1"""
            ).fetchone()
            if not row:
                return None
            token = uuid4()
            conn.execute(
                """UPDATE solicitud_negocio SET worker_token=%s,
                lease_until=now()+(%s * interval '1 second') WHERE id=%s""",
                (token, self.almacen.settings.lease_seconds, row["id"]),
            )
            row["worker_token"] = token
            row["suspendida"] = (
                row["atencion"] != "AUTOMATICA" or row["bot_pausado"] or row["fase"] != "NUEVO"
            )
            row["suprimido"] = bool(
                conn.execute(
                    "SELECT 1 FROM supresion WHERE ambito=%s AND interlocutor=%s",
                    (row["ambito"], row["interlocutor"]),
                ).fetchone()
            )
            return row

    @staticmethod
    def _validar_entradas(s, r, entradas) -> list[tuple]:
        registro = getattr(s.operation, "registro_id", None) or r.crm_ids.get("registro_id")
        if entradas.operation_id != s.operation_id or entradas.registro_id != registro:
            raise ErrorDominio("crm_protocolo_invalido", "Las entradas no corresponden a la operación", 502)
        if entradas.business_version != r.business_version:
            # Otro cambio comercial posterior manda; no se envía un QR de un estado ya superado.
            raise ErrorDominio("registro_cambio", "El registro cambió después de la operación", 409)
        if s.operation.type == "REENVIAR_QR" and (
            len(entradas.items) != 1
            or entradas.items[0].dia_id != s.operation.dia_id
            or entradas.items[0].ticket_id != r.crm_ids.get("ticket_id")
        ):
            raise ErrorDominio("ticket_reemplazado", "El QR vigente no es el reemitido", 409)
        try:
            return [(item, item.png()) for item in entradas.items]
        except ValueError:
            raise ErrorDominio("crm_protocolo_invalido", "Imagen QR fuera de contrato", 502) from None

    def _cerrar_qr(self, row, estado, motivo, medios=(), reintento=None) -> bool:
        with self.almacen.conexion() as conn:
            bloquear_sujeto(conn, row["ambito"], row["interlocutor"])
            conn.execute("SELECT id FROM cuenta_canal WHERE id=%s FOR UPDATE", (row["cuenta_id"],))
            conn.execute("SELECT id FROM conversacion WHERE id=%s FOR UPDATE", (row["conversacion_id"],))
            actual = conn.execute(
                """SELECT * FROM solicitud_negocio WHERE id=%s AND worker_token=%s AND lease_until>now()
                FOR UPDATE""",
                (row["id"], row["worker_token"]),
            ).fetchone()
            if not actual:
                return False
            ids = []
            for item, datos in medios:
                fila = conn.execute(
                    """INSERT INTO medio_saliente(id,ambito,conversacion_id,solicitud_id,tipo,mime,
                    ticket_id,dia_id,contenido,sha256,expires_at)
                    VALUES(%s,%s,%s,%s,'qr_entrada','image/png',%s,%s,%s,%s,now()+%s)
                    ON CONFLICT(solicitud_id,dia_id) DO NOTHING RETURNING id""",
                    (
                        nuevo_id(),
                        row["ambito"],
                        row["conversacion_id"],
                        row["id"],
                        item.ticket_id,
                        item.dia_id,
                        datos,
                        item.sha256,
                        VIGENCIA_QR,
                    ),
                ).fetchone()
                if fila:
                    ids.append(fila["id"])
            previo = actual["autorizacion"].get("qr") or {}
            qr = {
                "estado": estado,
                "motivo": motivo,
                "intentos": int(previo.get("intentos", 0)) + 1,
                "next_at": reintento.isoformat() if reintento else None,
                "medios": [str(i) for i in ids],
                "tickets": [str(item.ticket_id) for item, _ in medios],
            }
            conn.execute(
                """UPDATE solicitud_negocio SET autorizacion=autorizacion||%s,worker_token=NULL,
                lease_until=NULL,revision=revision+1 WHERE id=%s""",
                (Jsonb({"qr": qr}), row["id"]),
            )
            conn.execute(
                """INSERT INTO auditoria(id,ambito,actor,accion,entidad,datos)
                VALUES(%s,%s,'herramientas-negocio','operacion:qr',%s,%s)""",
                (nuevo_id(), row["ambito"], str(row["operation_id"]), Jsonb(qr)),
            )
            return True

    async def _qr_una_vez(self) -> bool:
        row = await asyncio.to_thread(self._tomar_qr)
        if not row:
            return False
        s = SolicitudOperacion.model_validate(row["datos"])
        r = ResultadoOperacion.model_validate(row["resultado"])
        intentos = int((row["autorizacion"].get("qr") or {}).get("intentos", 0)) + 1
        medios, reintento, estado, motivo = (), None, "LISTO", None
        consulta = getattr(self.crm, "entradas_qr", None)
        if row["suprimido"] or row["suspendida"]:
            # BAJA y atención humana ganan: ni siquiera se pide la imagen al CRM.
            estado, motivo = "OMITIDO", "baja" if row["suprimido"] else "atencion_humana"
        elif consulta is None:
            estado, motivo = "FALLIDO", "crm_sin_entradas"
        else:
            try:
                async with asyncio.timeout(min(6, self.almacen.settings.lease_seconds - 3)):
                    entradas = await consulta(s)
                medios = self._validar_entradas(s, r, entradas)
            except TimeoutError:
                estado, motivo = "PENDIENTE", "crm_temporal"
            except ErrorDominio as error:
                estado = "PENDIENTE" if error.retryable else "FALLIDO"
                motivo = error.code
            if estado == "PENDIENTE":
                if intentos >= MAX_INTENTOS_QR:
                    estado = "FALLIDO"
                else:
                    reintento = ahora() + timedelta(seconds=min(300, 2**intentos))
        await asyncio.to_thread(self._cerrar_qr, row, estado, motivo, medios, reintento)
        return True


def nombre_conocido(conn, turno) -> str | None:
    """El nombre con que ya se le conoce: el que dio en un chat con este número, el de la difusión o la
    invitación que recibió o, si no, el de su perfil de WhatsApp. Solo si parece un nombre (sin emojis ni
    números en medio). Así no se le vuelven a pedir sus datos ni se le saluda como a un desconocido."""
    dicho = conn.execute(
        """SELECT o.valor AS nombre FROM observacion o JOIN conversacion c ON c.id=o.conversacion_id
        WHERE o.ambito=%s AND o.campo='nombre' AND c.cuenta_id=%s
        AND c.identidad_id=(SELECT identidad_id FROM conversacion WHERE id=%s)
        ORDER BY o.created_at DESC LIMIT 1""",
        (turno["ambito"], turno["cuenta_id"], turno["id"]),
    ).fetchone()
    candidatos = [(dicho or {}).get("nombre")]
    for sql_ in (
        "SELECT nombre FROM difusion_envio WHERE ambito=%s AND cuenta_id=%s AND interlocutor=%s "
        "AND nombre IS NOT NULL ORDER BY created_at DESC LIMIT 1",
        "SELECT nombre FROM oferta_interes WHERE ambito=%s AND cuenta_id=%s AND interlocutor=%s "
        "ORDER BY created_at DESC LIMIT 1",
    ):
        fila = conn.execute(sql_, (turno["ambito"], turno["cuenta_id"], turno["interlocutor"])).fetchone()
        candidatos.append((fila or {}).get("nombre"))
    perfil = conn.execute(
        """SELECT i.evidencia->>'nombre' AS nombre FROM conversacion c
        JOIN identidad_canal i ON i.id=c.identidad_id WHERE c.id=%s""",
        (turno["id"],),
    ).fetchone()
    candidatos.append((perfil or {}).get("nombre"))
    for candidato in candidatos:
        valor = limpiar_nombre(candidato or "")
        if valor and len(valor) <= 80 and NOMBRE_LITERAL.fullmatch(valor) and parece_nombre(valor):
            return valor
    return None
