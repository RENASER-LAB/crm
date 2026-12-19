"""Recorridos por campaña (spec 012): la conversación que el CRM aprobó para cada campaña.

Cada campaña puede tener una versión publicada del recorrido: pasos con un mensaje aprobado y botones
que apuntan a una acción de una lista cerrada. Quien entra por el código `(c:…)` de la campaña lo
recorre; el motor es determinista y la IA solo ayuda a elegir una opción del paso (o la campaña) cuando
la persona escribe en vez de tocar un botón: **la IA entiende, el código actúa**.

    código (c:…) de una campaña con recorrido  -> abre, retoma o cambia de recorrido y manda el paso
    botón `paso:<campaña>:<versión>:<paso>:<opción>` -> ejecuta la acción de esa opción
    botón `rec:<campaña>`                      -> la persona eligió sobre qué evento escribe
    texto con un recorrido abierto             -> la IA elige una opción del paso, o NINGUNA (pasa de largo)
    texto sin recorrido ni código              -> solo si ya tiene relación con una campaña (recorrido previo,
                                                  enlace con código en 30 días o inscripción en el CRM):
                                                  «¿Me escribes por el {evento}?» o «¿Sobre cuál evento?».
                                                  Nunca se supone; sin relación, el menú de siempre.
    texto que NOMBRA un evento de pago, «quiero pagar» o «Próximos eventos» / «Inscribirme» del menú
                                               -> la persona nombra o elige, así que no se supone nada:
                                                  una campaña abre su recorrido; varias, una lista.

Reglas que no se negocian:
- Un solo recorrido abierto por conversación; cambiar de campaña cierra el anterior (`CAMBIO_DE_CAMPANA`)
  y volver retoma el de esa campaña donde iba. Cada recorrido conserva la versión con la que empezó.
- Todo texto enviado es el texto aprobado del paso con los datos publicados de la campaña. Si un dato
  falta, el paso no se envía (nunca sale «{{precio}}» ni un dato inventado) y se pasa a una persona.
- «Inscripción», «confirmación», «pago confirmado» y «check-in» solo los fija un hecho del CRM
  (`workers/recorridos.py`). Un clic, el enlace de pago o unirse al grupo no los producen.
- Sin recorrido aplicable el motor deja pasar y todo sigue como antes (captación, menú, IA).
"""

import asyncio
import copy
import re
import unicodedata
from dataclasses import dataclass, field
from datetime import date, datetime
from uuid import UUID
from zoneinfo import ZoneInfo

from psycopg.types.json import Jsonb

from renaser_conversacion.agentes.coordinador import NINGUNA
from renaser_conversacion.dominio import captacion, grupos, menu, operaciones
from renaser_conversacion.dominio.contratos import (
    ContenidoInteractivo,
    DefinicionRecorrido,
    PasoRecorrido,
    RecorridoCRM,
    ResolverIdentidad,
    SobreIntegracion,
    SujetoCanal,
)
from renaser_conversacion.dominio.evento_nombrado import eventos_nombrados
from renaser_conversacion.dominio.modelos import Propuesta, ahora, digest, nuevo_id
from renaser_conversacion.dominio.operaciones import PropuestaInteractiva, opcion_elegida, texto_sin_aforo_de
from renaser_conversacion.dominio.pago_avisado import consulta_de_metodos, texto_previo_reciente
from renaser_conversacion.dominio.pagos_metodos import metodo_escrito
from renaser_conversacion.infraestructura.postgres import bloquear_sujeto


def hoy() -> date:
    return datetime.now(ZoneInfo("America/Lima")).date()


MODELO = "recorridos-v1"
TIPO_SOBRE, ENTIDAD_SOBRE, ORIGEN_SOBRE = "recorrido.cambio", "recorrido", "conversation-service"

# --- Textos fijos del sistema (no son parte de ningún recorrido; no los redacta la IA) ----------------
SOBRE_CUAL = "¿Sobre cuál evento quieres que te ayude? 😊 Elige uno."
OFRECER = "¿Me escribes por el {evento}? 😊"
OFRECER_INICIO = OFRECER.split("{", 1)[0]
OFERTA_RECIENTE = 4  # mensajes del bot en los que una oferta aún cuenta como «recién hecha»
AFIRMA = re.compile(r"^\W*(?:si|claro|correcto|exacto|ese|asi es|por ese|de ese)\b")
SI = "Sí"
ESPERA_CRM = 2.0  # segundos que se espera al CRM para saber a qué campañas se refiere la persona
VENTANA_ENLACE_DIAS = 30
ANULADOS = ("CANCELADO", "BAJA")
# «Otro evento»: la lista de eventos para elegir en cuál inscribirse (el botón «Inscribirme» del menú).
ID_OTRO = "menu:inscribir"
OTRO_EVENTO = "Otro evento"
# Quien nombra o elige un evento de pago (sin código): se abre su recorrido o se le deja elegir.
ELEGIR_CAMPANA = "¿Cuál de estas opciones de {evento} te interesa? 😊 Elige una."
VER_OTROS = "Ver otros eventos"
# «Ver otros eventos» de la lista: lleva al menú de siempre (dominio/menu.py) en vez de volver a esta lista.
ID_OTROS = {"eventos": "menu:otros_eventos", "inscribir": "menu:otros_inscribir"}
PROPOSITOS_POR_GUIA = ("VENTAS", "SEGUIMIENTO", "SOPORTE")
PIDE_PAGAR = re.compile(
    r"\b(?:(?:quiero|quisiera|deseo|puedo|podria|como|donde|para|voy a)\s+pagar|como\s+pago|donde\s+pago"
    r"|(?:link|enlace)\s+(?:de|para)\s+(?:el\s+)?pag(?:o|ar))\b"
)
PIDE_INSCRIBIR = re.compile(
    r"\b(?:inscribirme|inscribir|inscripcion|registrarme|como me (?:inscribo|registro)"
    r"|(?:quiero|quisiera|deseo|puedo)\s+(?:ir|asistir|participar|reservar|separar)"
    r"|(?:reservar|separar|comprar)\s+(?:mi|un|una|el)\s+(?:lugar|cupo|entrada|ticket))\b"
)
YA_TE_CONOCEMOS = "{nombre}, ya tenemos tus datos 🙌 ¿A cuál quieres inscribirte? Elige uno."
A_CUAL_INSCRIBIRTE = "¿A cuál evento quieres inscribirte? 😊 Elige uno."
PALABRA = re.compile(r"[a-z0-9]+")
VACIAS = frozenset("de del la el los las en y a al para por con un una que mi me quiero".split())
SIN_DATO = "Déjame pedirle ese dato al equipo 🙏: una persona te escribe por aquí lo antes posible."
PENDIENTE_INSCRIPCION = (
    "¡Gracias! 🙌 Estamos registrando tu interés. En cuanto el sistema responda te confirmamos por aquí; "
    "mientras tanto, no te inscribas dos veces."
)
SIN_INSCRIPCION_VISIBLE = (
    "No encuentro tu inscripción todavía 🙏. Le aviso al equipo para que la revise y te escriba por aquí."
)
CAMPANA_CERRADA = (
    "Esta campaña ya cerró 🙏. Si quieres, te cuento de otros eventos o te paso con una persona."
)
ETIQUETAS = {
    "fecha": "📅 Fecha",
    "hora": "🕘 Hora",
    "lugar": "📍 Lugar",
    "como_llegar": "🧭 Cómo llegar",
    "precio": "💳 Precio",
    "quien_dirige": "🎤 Quién dirige",
}
GRUPO = "¡Claro! 🙌 Este es el enlace de nuestro grupo de WhatsApp:\n{enlace}"
ENLACE_PAGO = "Este es tu enlace de pago:\n{enlace}"
COBRO_NO_DISPONIBLE = (
    "En este momento no puedo generar tu código de pago. "
    "Alguien del equipo te escribe por aquí para ayudarte."
)
BOTON_LISTA = "Ver opciones"
GRATUITA = "💳 Precio: es gratis, no tiene costo 🙌"
# Preguntas por un dato publicado del evento, dentro de un recorrido abierto. Las reconoce el código
# (palabras fijas, sin IA) y la respuesta sale siempre del dato publicado de la campaña.
PREGUNTAS_DE_DATO = (
    (
        "precio",
        re.compile(
            r"\b(?:precio|costo|coste|valor|tarifa|cuesta|cuestan|cobran|cobras"
            r"|cuanto (?:es|vale|sale|cuesta|cobran|cobras|pago|debo pagar|tengo que pagar))\b"
        ),
    ),
    ("hora", re.compile(r"\b(?:hora|horario)\b")),
    ("fecha", re.compile(r"\b(?:cuando|fecha|que dia)\b")),
    ("lugar", re.compile(r"\b(?:donde|lugar|direccion|ubicacion|sede)\b")),
)
MAX_PREGUNTA = 90  # una pregunta corta por un dato; un texto largo no se trata como tal


def _sin_tildes(texto: str) -> str:
    return "".join(c for c in unicodedata.normalize("NFD", texto.lower()) if unicodedata.category(c) != "Mn")


def dato_preguntado(texto: str) -> str | None:
    """El dato del evento por el que pregunta la persona (precio, fecha o lugar), o None."""
    limpio = _sin_tildes(texto)
    if len(limpio) > MAX_PREGUNTA:
        return None
    for campo, patron in PREGUNTAS_DE_DATO:
        if patron.search(limpio):
            if campo != "precio" and "pag" in limpio:
                return None  # «¿dónde pago?» no pregunta por el lugar del evento
            return campo
    return None


# --- Estados canónicos --------------------------------------------------------------------------------
ORDEN = {
    "GRATUITO": ["INTERES", "INSCRIPCION", "CONFIRMACION", "CHECKIN", "EXPERIENCIA", "SIGUIENTE_PASO"],
    "PAGADO": ["INTERES", "CONDICIONES", "CHECKOUT", "PAGO_CONFIRMADO", "PREPARACION", "CHECKIN"],
}
# Los «duros» solo los fija un hecho del CRM; los demás, el paso al que llega la persona.
DUROS = frozenset({"INSCRIPCION", "CONFIRMACION", "PAGO_CONFIRMADO", "CHECKIN"})


def estado_por_paso(tipo: str, actual: str, nuevo: str) -> str:
    """El estado al llegar a un paso: solo avanza, y nunca salta un estado duro que aún no ocurrió."""
    orden = ORDEN[tipo]
    if nuevo not in orden or nuevo in DUROS:
        return actual
    i_actual, i_nuevo = orden.index(actual) if actual in orden else 0, orden.index(nuevo)
    techo = next((i for i, e in enumerate(orden) if i > i_actual and e in DUROS), len(orden))
    return nuevo if i_actual < i_nuevo < techo else actual


# --- Marcadores ----------------------------------------------------------------------------------------
MARCADORES = (
    "evento",
    "fecha",
    "hora",
    "lugar",
    "como_llegar",
    "precio",
    "enlace_pago",
    "enlace",
    "grupo",
    "quien_dirige",
)
MARCADOR = re.compile(r"\{\{\s*([a-z_]+)\s*\}\}")
MESES = "enero febrero marzo abril mayo junio julio agosto septiembre octubre noviembre diciembre".split()
SEMANA = "lunes martes miércoles jueves viernes sábado domingo".split()
MONEDAS = {"PEN": "S/ ", "USD": "US$ "}


def _fecha(valor: str) -> date | None:
    try:
        return date.fromisoformat(str(valor)[:10])
    except ValueError:
        return None


def _fechas_texto(fechas: list[date]) -> str:
    if len(fechas) == 1:
        d = fechas[0]
        return f"{SEMANA[d.weekday()]} {d.day} de {MESES[d.month - 1]}"
    if len({(d.month, d.year) for d in fechas}) == 1:
        dias = [str(d.day) for d in fechas]
        return f"{', '.join(dias[:-1])} y {dias[-1]} de {MESES[fechas[0].month - 1]}"
    return " y ".join(f"{d.day} de {MESES[d.month - 1]}" for d in fechas)


def _precio(facts: dict) -> str | None:
    bruto = facts.get("precio")
    if bruto in (None, ""):
        return None
    numero = str(bruto)
    if re.fullmatch(r"\d+\.0+", numero):
        numero = numero.split(".")[0]  # 150.00 se dice 150; 49.90 se queda como está
    moneda = str(facts.get("moneda") or "PEN")
    return MONEDAS.get(moneda, "") + numero + ("" if moneda in MONEDAS else f" {moneda}")


def campana_publicada(publicaciones: list[dict], campana_id) -> dict | None:
    """Los hechos de la publicación CAMPANA vigente de esa campaña; None si ya no está publicada."""
    for p in publicaciones:
        contenido = p.get("contenido") or {}
        facts = contenido.get("facts") or {}
        # Una variante repite los hechos de su campaña con otro código: por id manda la madre.
        if (
            contenido.get("type") == "CAMPANA"
            and not facts.get("variante_id")
            and str(facts.get("campana_id")) == str(campana_id)
        ):
            return facts
    return None


def evento_de(publicaciones: list[dict], evento_id) -> dict | None:
    for p in publicaciones:
        contenido = p.get("contenido") or {}
        if contenido.get("type") == "EVENTO" and str((contenido.get("facts") or {}).get("evento_id")) == str(
            evento_id
        ):
            return p
    return None


def dias_de_campana(campana: dict, evento: dict | None) -> list[dict]:
    """Los días del evento que son de esta campaña (todos si la campaña no restringe), por fecha."""
    propios = {str(d) for d in campana.get("dias") or []}
    dias = [d for d in ((evento or {}).get("dias") or []) if isinstance(d, dict) and _fecha(d.get("fecha"))]
    dias = [d for d in dias if not propios or str(d.get("dia_id")) in propios]
    return sorted(dias, key=lambda d: d["fecha"])


def datos_de_campana(publicaciones: list[dict], campana_id, grupo_url: str = "") -> dict[str, str] | None:
    """Lo que llena los marcadores, solo con datos publicados; None si la campaña ya no está publicada."""
    campana = campana_publicada(publicaciones, campana_id)
    if campana is None:
        return None
    publicado = evento_de(publicaciones, campana.get("evento_id"))
    evento = ((publicado or {}).get("contenido") or {}).get("facts") or {}
    dias = dias_de_campana(campana, evento)
    datos = {
        "evento": evento.get("nombre") or campana.get("nombre"),
        "como_llegar": campana.get("como_llegar"),
        "quien_dirige": campana.get("quien_dirige"),
        "enlace_pago": campana.get("enlace_pago"),
        "precio": _precio(campana) if campana.get("acceso") == "PAGO" else None,
        "grupo": grupo_url or None,
        # Spec 018: no es un marcador; dice que el botón de pago pide la orden de la persona al CRM.
        "cobra_el_crm": "si" if campana.get("cobra_el_crm") else None,
    }
    if dias:
        datos["fecha"] = _fechas_texto(sorted({_fecha(d["fecha"]) for d in dias}))
        datos["hora"] = str(dias[0].get("inicio") or "")[:5] or None
        lugar = dias[0].get("lugar") or evento.get("lugar") or {}
        partes = [p for p in (lugar.get("sede"), lugar.get("direccion")) if p]
        datos["lugar"] = ", ".join(dict.fromkeys(partes)) or campana.get("ciudad")
        # Spec 039 (C5): el enlace de la sesión en línea es del día (como la sede); el del primer día manda.
        datos["enlace"] = lugar.get("enlace_virtual")
    else:
        datos["lugar"] = campana.get("ciudad")
    return {k: str(v).strip() for k, v in datos.items() if v not in (None, "") and str(v).strip()}


def llenar(texto: str, datos: dict[str, str]) -> str | None:
    """El texto con sus marcadores llenos; None si alguno no es de la lista o no tiene dato."""
    faltan = [m for m in MARCADOR.findall(texto) if m not in MARCADORES or m not in datos]
    return None if faltan else MARCADOR.sub(lambda m: datos[m.group(1)], texto)


# --- Botones -------------------------------------------------------------------------------------------
def id_opcion(campana_id, version: int, paso: str, opcion: str) -> str:
    return f"paso:{campana_id}:{version}:{paso}:{opcion}"


def id_campana(campana_id) -> str:
    return f"rec:{campana_id}"


def id_evento(evento_id) -> str:
    return f"evt:{evento_id}"


def boton_de(entrada: dict) -> str:
    """El id del botón que tocó la persona. En WhatsApp viene como respuesta interactiva; en una red (spec
    014) el portero entrega el `payload` del botón y el ingreso lo guarda como el texto del mensaje."""
    contenido = entrada.get("contenido") or {}
    return opcion_elegida(contenido) or (
        str(contenido.get("payload") or "") if contenido.get("tipo") == "BOTON" else ""
    )


def leer_boton(boton: str) -> tuple | None:
    """`("paso", campaña, versión, paso, opción)`, `("rec", campaña)` o `("evt", evento)`; None si no es de
    un recorrido."""
    partes = boton.split(":")
    try:
        if partes[0] == "paso" and len(partes) == 5:
            return "paso", UUID(partes[1]), int(partes[2]), partes[3], partes[4]
        if partes[0] == "rec" and len(partes) == 2:
            return "rec", UUID(partes[1])
        if partes[0] == "evt" and len(partes) == 2 and partes[1]:
            return "evt", partes[1]
    except ValueError:
        return None
    return None


def _titulo(texto: str, maximo: int) -> str:
    texto = " ".join(texto.split())
    return texto if len(texto) <= maximo else texto[: maximo - 1] + "…"


def con_botones(cuerpo: str, opciones: list[tuple[str, str]], lista: bool, motivo: str) -> Propuesta:
    """El mensaje con sus opciones: hasta 3 botones (título de 20) o, si no caben, una lista de hasta 10."""
    if not opciones:
        return Propuesta(respuesta=cuerpo, motivo=motivo)
    if not lista and len(opciones) <= 3 and all(len(t) <= 20 for _, t in opciones):
        contenido = ContenidoInteractivo(
            type="interactive", body=cuerpo, buttons=[{"id": i, "title": t} for i, t in opciones]
        )
    else:
        contenido = ContenidoInteractivo(
            type="interactive",
            body=cuerpo,
            button_text=BOTON_LISTA,
            rows=[{"id": i, "title": _titulo(t, 24)} for i, t in opciones[:10]],
        )
    return PropuestaInteractiva(respuesta=cuerpo, contenido=contenido, motivo=motivo)


def opciones_de(paso: PasoRecorrido, campana_id, version: int) -> list[tuple[str, str]]:
    return [(id_opcion(campana_id, version, paso.id, o.id), o.texto) for o in paso.opciones]


def mensaje_de_paso(
    paso: PasoRecorrido, campana_id, version: int, datos: dict[str, str], cuerpo: str | None = None
) -> Propuesta | None:
    """El paso listo para enviar: su texto aprobado con los datos llenos y sus botones. None si no se
    puede enviar tal cual (falta un dato, es una plantilla o no cabe): nunca se recorta ni se inventa.
    `cuerpo` reemplaza el texto del paso (un dato del evento) y deja los mismos botones."""
    if cuerpo is None:
        if paso.mensaje.texto is None:
            return None  # una plantilla solo sale fuera de la ventana de 24 h (recordatorio)
        cuerpo = llenar(paso.mensaje.texto, datos)
    if cuerpo is None or len(cuerpo) > 1024 or len(paso.opciones) > 10:
        return None
    motivo = f"recorrido:{campana_id}:{version}:{paso.id}"
    return con_botones(cuerpo, opciones_de(paso, campana_id, version), paso.presentacion == "LISTA", motivo)


def derivar(motivo: str) -> Propuesta:
    return Propuesta(respuesta=SIN_DATO, derivar=True, motivo=motivo)


# --- Qué hacer con lo que llega -----------------------------------------------------------------------
@dataclass
class Situacion:
    """Lo leído de la base para decidir; no escribe nada."""

    abierto: dict | None  # el recorrido abierto, con su definición y tipo
    recorridos: dict  # campaña -> recorrido (abierto o cerrado) de esta conversación
    versiones: dict  # campaña -> versión vigente (con definición) de las que tienen recorrido
    codigo: str | None
    campana_del_codigo: str | None  # campaña a la que apunta el código, tenga o no recorrido
    publicaciones: list = field(default_factory=list)
    codigos_recientes: list = field(default_factory=list)  # enlaces con código de los últimos 30 días


@dataclass
class Decision:
    tipo: str  # PRESENTAR | DATO | OPCION | REPETIR | PREGUNTAR | OFRECER | CERRAR | ELEGIR
    campana_id: UUID | None = None
    paso: str | None = None
    opcion: str | None = None
    candidatas: list = field(default_factory=list)
    motivo: str | None = None
    pedida: str | None = (
        None  # «eventos» o «inscribir»: cómo pidió la lista (cambia el texto que la presenta)
    )


class TurnoPerdido(Exception):
    """El turno ya no es de este worker (otro lo tomó o venció): no se escribe nada."""


def _definicion(fila: dict) -> DefinicionRecorrido:
    return DefinicionRecorrido.model_validate(fila["definicion"])


class Recorridos:
    MODELO = MODELO

    def __init__(self, almacen, herramientas=None, coordinador=None):
        self.almacen = almacen
        self.herramientas = herramientas
        self.coordinador = coordinador
        # Lleva a WhatsApp lo que exige un teléfono (inscribirse, reenviar el QR) cuando la persona viene de
        # una red. Lo pone quien arma los turnos; sin él, esas acciones se derivan a una persona.
        self.a_whatsapp = None
        # Eventos del CRM relacionados con la persona (async: turno -> {evento_id}); las pruebas lo cambian.
        self.eventos_del_crm = self._eventos_inscritos

    # ---- lectura ----
    def _grupo_marcador(self, turno: dict, campana_id) -> str:
        """El enlace que llena el marcador {{grupo}} de un texto aprobado (spec 013): sin preguntar ni
        anotar nada."""
        try:
            return grupos.Grupos(self.almacen).selector(turno, campana_id).enlace_para_marcador()
        except Exception:  # noqa: BLE001 - un marcador no vale tumbar el turno; sin dato, el paso se deriva como siempre
            return self.almacen.settings.grupo_whatsapp_url or ""

    def _situacion(self, turno: dict) -> Situacion:
        publicaciones = turno["publicaciones"]
        with self.almacen.conexion() as conn:
            filas = conn.execute(
                """SELECT r.*,v.definicion,v.tipo FROM recorrido r
                JOIN recorrido_version v ON v.campana_id=r.campana_id AND v.version=r.version
                WHERE r.conversacion_id=%s""",
                (turno["id"],),
            ).fetchall()
            versiones = conn.execute(
                "SELECT * FROM recorrido_version WHERE ambito=%s AND vigente", (turno["ambito"],)
            ).fetchall()
            ids = [m["id"] for m in turno["entradas"]]
            codigos = conn.execute(
                """SELECT a.codigo FROM atribucion_campana a JOIN mensaje m ON m.id=a.mensaje_id
                WHERE a.mensaje_id=ANY(%s) ORDER BY m.secuencia DESC LIMIT 1""",
                (ids,),
            ).fetchone()
            recientes = conn.execute(
                """SELECT DISTINCT codigo FROM atribucion_campana
                WHERE conversacion_id=%s AND created_at > now() - make_interval(days => %s)""",
                (turno["id"], VENTANA_ENLACE_DIAS),
            ).fetchall()
        codigo = codigos["codigo"] if codigos else None
        por_campana = {v["campana_id"]: v for v in versiones}
        campana_del_codigo = None
        for p in publicaciones if codigo else []:
            contenido = p["contenido"] or {}
            facts = contenido.get("facts") or {}
            if contenido.get("type") == "CAMPANA" and str(facts.get("codigo") or "").lower() == codigo:
                campana_del_codigo = facts.get("campana_id")
        return Situacion(
            abierto=next((f for f in filas if f["abierto"]), None),
            recorridos={f["campana_id"]: f for f in filas},
            versiones=por_campana,
            codigo=codigo,
            campana_del_codigo=campana_del_codigo,
            publicaciones=publicaciones,
            codigos_recientes=[r["codigo"] for r in recientes],
        )

    @staticmethod
    def _version_por_codigo(s: Situacion):
        version = next((v for v in s.versiones.values() if s.codigo and v["codigo"] == s.codigo), None)
        if version is None and s.codigo and s.campana_del_codigo:
            # El código es de una variante (spec 037): su recorrido es el de su campaña madre.
            version = next(
                (v for v in s.versiones.values() if str(v["campana_id"]) == str(s.campana_del_codigo)), None
            )
        return version

    def _retirada(self, s: Situacion, rec: dict) -> str | None:
        """Por qué la campaña de un recorrido ya no rige: la retiraron (sin versión vigente) o venció."""
        if rec["campana_id"] not in s.versiones:
            return "CAMPANA_RETIRADA"
        if campana_publicada(s.publicaciones, rec["campana_id"]) is None:
            return "VENCIDO"
        return None

    def _candidatas(self, s: Situacion) -> list[dict]:
        """Campañas con recorrido y publicadas; primero las de recorridos previos de la persona.

        No cuentan los recorridos que la persona terminó, ni las campañas ya vencidas."""
        resultado = []
        for campana_id in s.versiones:
            hechos = campana_publicada(s.publicaciones, campana_id)
            previo = s.recorridos.get(campana_id)
            if hechos is None or (
                previo and previo["motivo_cierre"] in ("TERMINADO", "CAMPANA_RETIRADA", "BAJA")
            ):
                continue
            evento = ((evento_de(s.publicaciones, hechos.get("evento_id")) or {}).get("contenido") or {}).get(
                "facts"
            ) or {}
            dias = dias_de_campana(hechos, evento)
            fecha = _fecha(dias[0]["fecha"]) if dias else None
            resultado.append(
                {
                    "id": str(campana_id),
                    "evento": evento.get("nombre") or hechos.get("nombre") or "Evento",
                    "campana": hechos.get("nombre") or "",
                    "ciudad": hechos.get("ciudad") or "",
                    "acceso": hechos.get("acceso"),
                    "precio": _precio(hechos) if hechos.get("acceso") == "PAGO" else None,
                    "fecha": fecha,
                    "previo": previo is not None,
                    "evento_id": str(hechos.get("evento_id") or ""),
                    "codigo": str(hechos.get("codigo") or "").lower(),
                    "futura": fecha is None
                    or not dias
                    or max(_fecha(d["fecha"]) or fecha for d in dias) >= hoy(),
                }
            )
        resultado.sort(key=lambda c: (not c["previo"], c["fecha"] or date.max, c["evento"], c["id"]))
        return resultado

    @staticmethod
    def _texto_de_candidata(c: dict) -> str:
        partes = [c["evento"], c["ciudad"]]
        if c["fecha"]:
            partes.append(_fechas_texto([c["fecha"]]))
        return " · ".join(p for p in partes if p)

    # ---- decisión ----
    async def _decidir(self, turno: dict, s: Situacion) -> Decision | None:
        ultima = turno["entradas"][-1]
        boton = boton_de(ultima)
        referencia = leer_boton(boton) if boton else None
        if referencia and referencia[0] == "rec":
            if referencia[1] in s.versiones:
                return Decision("PRESENTAR", referencia[1], motivo="eligio_evento")
            return Decision("PREGUNTAR", candidatas=self._candidatas(s))
        if referencia and referencia[0] == "evt":
            propias = [c for c in self._pagables(s) if c["evento_id"] == referencia[1]]
            return self._decidir_ofrecido(propias) if propias else None
        if referencia:  # paso:… (la referencia manda, aunque la persona esté en otra campaña)
            _, campana_id, _, paso, opcion = referencia
            if campana_id not in s.recorridos and campana_id not in s.versiones:
                return None
            return Decision("OPCION", campana_id, paso, opcion)
        if boton and not s.abierto and self._atiende_ofrecimiento(turno):
            via = self._via_del_menu(turno)
            if via and (pagables := self._pagables(s)):
                return self._decidir_del_menu(turno, pagables, via)
        if boton:  # un botón de otro flujo (menú, inscripción…): no es de los recorridos
            return None
        # El código de una campaña manda sobre el texto.
        if s.codigo:
            version = self._version_por_codigo(s)
            if version is not None:
                return Decision("PRESENTAR", version["campana_id"], motivo="codigo")
            if (
                s.abierto
                and s.campana_del_codigo
                and str(s.abierto["campana_id"]) != str(s.campana_del_codigo)
            ):
                # Entró por otra campaña, una sin recorrido propio: el de la anterior ya no aplica.
                return Decision("CERRAR", s.abierto["campana_id"], motivo="CAMBIO_DE_CAMPANA")
        textos = [e for e in turno["entradas"] if e["tipo"] == "text" and (e["texto"] or "").strip()]
        if ultima["tipo"] != "text" or not textos:
            return None
        texto = textos[-1]["texto"].strip()
        if not s.abierto and self._atiende_ofrecimiento(turno) and (via := self._via_del_menu(turno)):
            # «1» o «2» justo después del menú: lo mismo que tocar «Próximos eventos» o «Inscribirme».
            if pagables := self._pagables(s):
                return self._decidir_del_menu(turno, pagables, via)
        if s.abierto:
            return await self._decidir_texto_abierto(turno, s, texto)
        return await self._decidir_sin_recorrido(turno, s, texto)

    async def _decidir_texto_abierto(self, turno: dict, s: Situacion, texto: str) -> Decision | None:
        rec = s.abierto
        ultimo = captacion._ultimo_saliente(turno)
        if ultimo in operaciones.PIDEN_NOMBRE or ultimo.startswith(operaciones.PREFIJO_CONFIRMA):
            return None  # la persona está dando su nombre para inscribirse, no eligiendo una opción
        motivo = self._retirada(s, rec)
        if motivo:
            return Decision("CERRAR", rec["campana_id"], motivo=motivo)
        paso = _definicion(rec).paso(rec["paso"])
        if paso is None:
            return None
        if paso.opciones:
            elegida = await self._elegir(
                turno, texto, [{"id": o.id, "texto": o.texto} for o in paso.opciones]
            )
            if elegida != NINGUNA:
                return Decision("OPCION", rec["campana_id"], rec["paso"], elegida)
        # Ninguna opción cubre el texto: si pregunta por un dato publicado (precio, fecha, lugar) se
        # responde con el dato y se retoma el paso; si no, sigue la cadena de siempre.
        campo = dato_preguntado(texto)
        if campo:
            return Decision("DATO", rec["campana_id"], rec["paso"], motivo=campo)
        return None

    async def _decidir_sin_recorrido(self, turno: dict, s: Situacion, texto: str) -> Decision | None:
        if not s.versiones or captacion.RED.search(texto):
            return None  # nada que ofrecer, o viene de una red social (eso lo atiende la captación)
        anterior = captacion._ultimo_saliente(turno)
        if (
            anterior in operaciones.PIDEN_NOMBRE
            or anterior.startswith(operaciones.PREFIJO_CONFIRMA)
            or captacion.PIDE_NOMBRE in anterior
            or (menu.MARCA in anterior and any(n.match(texto) for n in menu.NUMEROS.values()))
        ):
            return None  # la persona va contestando otra pregunta del bot (nombre, o 1, 2, 3 del menú)
        if self._atiende_ofrecimiento(turno) and (ofrecida := self._decidir_nombrado(turno, s, texto)):
            return ofrecida
        candidatas = [c for c in self._candidatas(s) if c["futura"] or c["previo"]]
        if not candidatas:
            return None
        # Nunca se supone: solo campañas con las que la persona ya tiene relación (el CRM dice cuáles).
        pertinentes = [c for c in candidatas if c["previo"] or c["codigo"] in s.codigos_recientes]
        pendientes = [c for c in candidatas if c not in pertinentes]
        if pendientes:
            eventos = await self._consultar_crm(turno)
            pertinentes += [c for c in pendientes if c["evento_id"] in eventos]
            pertinentes.sort(key=lambda c: (not c["previo"], c["fecha"] or date.max, c["evento"], c["id"]))
        if not pertinentes:
            return None  # el menú de siempre (opción B)
        nombrados = eventos_nombrados(s.publicaciones, texto)
        if nombrados:
            # Nombra el evento: no se le pregunta por cuál. Si es otro (sin recorrido o sin relación), lo
            # atiende la cadena de siempre; antes se le ofrecía igual el de su inscripción, una y otra vez.
            propios = [c for c in pertinentes if c["evento_id"] in nombrados]
            if len(propios) == 1:
                return Decision("PRESENTAR", UUID(propios[0]["id"]), motivo="texto_nombra_el_evento")
            if not propios:
                return None
            pertinentes = propios
        if len(pertinentes) == 1:
            if self._ya_ofrecido(turno):
                # Se le ofreció hace un momento y no tocó «Sí»: «sí» escrito lo acepta; cualquier otra cosa
                # sigue la cadena de siempre. Nunca se le repite la misma pregunta.
                if AFIRMA.match(_sin_tildes(texto)):
                    return Decision("PRESENTAR", UUID(pertinentes[0]["id"]), motivo="acepto_la_oferta")
                return None
            return Decision("OFRECER", candidatas=pertinentes)
        elegida = await self._elegir(
            turno, texto, [{"id": c["id"], "texto": self._texto_de_candidata(c)} for c in pertinentes]
        )
        if elegida != NINGUNA:
            return Decision("PRESENTAR", UUID(elegida), motivo="texto_nombra_el_evento")
        return Decision("PREGUNTAR", candidatas=pertinentes)

    # ---- eventos de pago que la persona nombra o elige ----
    @staticmethod
    def _atiende_ofrecimiento(turno: dict) -> bool:
        """Solo el WhatsApp de eventos: las redes y los números por guía siguen como siempre."""
        return (
            turno.get("proveedor", "whatsapp") == "whatsapp"
            and turno.get("cuenta_proposito") not in PROPOSITOS_POR_GUIA
        )

    def _pagables(self, s: Situacion) -> list[dict]:
        """Campañas de pago, publicadas, futuras y con recorrido (menos las que la persona ya terminó)."""
        return [c for c in self._candidatas(s) if c["acceso"] == "PAGO" and c["futura"]]

    @staticmethod
    def _via_del_menu(turno: dict) -> str | None:
        """«eventos» o «inscribir» si la persona tocó (o escribió 1 o 2 tras) esos botones del menú de
        bienvenida."""
        anterior = captacion._ultimo_saliente(turno)
        opcion = menu._opcion(turno, anterior)
        return opcion if opcion in ("eventos", "inscribir") and menu.MARCA in anterior else None

    def _decidir_del_menu(self, turno: dict, pagables: list[dict], via: str) -> Decision | None:
        """Los eventos con recorrido se eligen en una lista; con eventos que no son de pago, la lista ofrece
        verlos aparte (el menú de siempre). Con un solo evento y nada más que mostrar, se sigue directo."""
        ids = {c["evento_id"] for c in pagables}
        hay_otros = any(
            str((p["contenido"].get("facts") or {}).get("evento_id")) not in ids for p in menu._eventos(turno)
        )
        if hay_otros or len(ids) > 1:
            return Decision(
                "ELEGIR", candidatas=pagables, opcion=via if hay_otros else None, motivo="evento", pedida=via
            )
        return self._decidir_ofrecido(pagables)

    def _decidir_nombrado(self, turno: dict, s: Situacion, texto: str) -> Decision | None:
        """El texto nombra un evento de pago, pide pagar o pide inscribirse: se abre su recorrido o se
        pregunta cuál. «Quiero inscribirme» sin decir a qué ya no cae en «no tenemos inscripción abierta»."""
        pagables = self._pagables(s)
        nombrados = eventos_nombrados(s.publicaciones, texto)
        if nombrados:
            propias = [c for c in pagables if c["evento_id"] in nombrados]
            return self._decidir_ofrecido(propias, texto) if propias else None
        if pagables and len(texto) <= MAX_PREGUNTA and PIDE_PAGAR.search(_sin_tildes(texto)):
            return self._decidir_ofrecido(pagables, texto)
        if pagables and len(texto) <= MAX_PREGUNTA and PIDE_INSCRIBIR.search(_sin_tildes(texto)):
            return self._decidir_del_menu(turno, pagables, "inscribir")
        return None

    def _decidir_ofrecido(self, candidatas: list[dict], texto: str = "") -> Decision | None:
        """Una campaña: su recorrido. Varias: una lista (de campañas de un evento o de eventos); nunca se
        supone."""
        # Orden estable para la lista: por fecha, evento y nombre de la campaña (no por id).
        candidatas = sorted(
            self._acotar_por_texto(candidatas, texto),
            key=lambda c: (c["fecha"] or date.max, c["evento"], c["campana"]),
        )
        if len(candidatas) == 1:
            return Decision("PRESENTAR", UUID(candidatas[0]["id"]), motivo="texto_nombra_el_evento")
        if len({c["evento_id"] for c in candidatas}) == 1:
            return Decision("ELEGIR", candidatas=candidatas, motivo="campana")
        return Decision("ELEGIR", candidatas=candidatas, motivo="evento")

    @staticmethod
    def _acotar_por_texto(candidatas: list[dict], texto: str) -> list[dict]:
        """Si el texto dice la ciudad o el tipo («VIP en Lima»), quedan las que más palabras propias
        coinciden;
        sin ninguna coincidencia, quedan todas."""
        if len(candidatas) < 2 or not texto:
            return candidatas

        def palabras(c: dict) -> set[str]:
            junto = _sin_tildes(f"{c['evento']} {c['campana']} {c['ciudad']}")
            return {w for w in PALABRA.findall(junto) if len(w) >= 3 and w not in VACIAS}

        conjuntos = [palabras(c) for c in candidatas]
        comunes = set.intersection(*conjuntos)
        dichas = {w for w in PALABRA.findall(_sin_tildes(texto)) if w not in VACIAS}
        puntos = [len((p - comunes) & dichas) for p in conjuntos]
        mejor = max(puntos)
        return [c for c, n in zip(candidatas, puntos, strict=True) if n == mejor] if mejor else candidatas

    @staticmethod
    def _detalle(c: dict) -> str | None:
        fecha = _fechas_texto([c["fecha"]]) if c["fecha"] else ""
        return _titulo(" · ".join(p for p in (c["precio"], fecha) if p), 72) or None

    def _lista_para_elegir(self, d: Decision, turno: dict | None = None) -> Propuesta:
        """Una fila por campaña (nombre y precio) o por evento, con «Ver otros eventos» si hay de otro
        tipo."""
        if d.motivo == "campana":
            cuerpo = ELEGIR_CAMPANA.format(evento=d.candidatas[0]["evento"])
            filas = [
                {
                    "id": id_campana(c["id"]),
                    "title": _titulo(c["campana"] or c["evento"], 24),
                    "description": self._detalle(c),
                }
                for c in d.candidatas[:10]
            ]
        else:
            nombre = (turno or {}).get("nombre_conocido")
            if d.pedida == "inscribir":
                cuerpo = (
                    YA_TE_CONOCEMOS.format(nombre=captacion._de_cortesia(nombre))
                    if nombre
                    else A_CUAL_INSCRIBIRTE
                )
            else:
                cuerpo = SOBRE_CUAL
            por_evento: dict[str, list[dict]] = {}
            for c in d.candidatas:
                por_evento.setdefault(c["evento_id"], []).append(c)
            filas = []
            for propias in list(por_evento.values())[:9]:
                una = len(propias) == 1
                filas.append(
                    {
                        "id": id_campana(propias[0]["id"]) if una else id_evento(propias[0]["evento_id"]),
                        "title": _titulo(propias[0]["evento"], 24),
                        "description": self._detalle(propias[0]) if una else f"{len(propias)} opciones",
                    }
                )
            if d.opcion in ID_OTROS:
                filas.append({"id": ID_OTROS[d.opcion], "title": VER_OTROS})
        contenido = ContenidoInteractivo(type="interactive", body=cuerpo, button_text=BOTON_LISTA, rows=filas)
        return PropuestaInteractiva(
            respuesta=cuerpo, contenido=contenido, motivo=f"recorrido_elegir_{d.motivo}"
        )

    @staticmethod
    def _ya_ofrecido(turno: dict) -> bool:
        """El bot le preguntó «¿Me escribes por el …?» en alguno de sus últimos mensajes."""
        salientes = [m for m in turno["historial"] if m["direccion"] == "SALIENTE"][-OFERTA_RECIENTE:]
        return any((m["texto"] or "").startswith(OFRECER_INICIO) for m in salientes)

    async def _consultar_crm(self, turno: dict) -> set[str]:
        """Eventos del CRM relacionados con la persona; con el CRM caído o lento, ninguno (sin errores)."""
        try:
            return set(await asyncio.wait_for(self.eventos_del_crm(turno), ESPERA_CRM))
        except Exception:  # noqa: BLE001 - incluye el tiempo de espera: se sigue con el menú
            return set()

    async def _eventos_inscritos(self, turno: dict) -> set[str]:
        """Eventos en los que la persona tiene una inscripción vigente (identidad y /registros del CRM).

        Mejora pendiente: el CRM no expone «lead de landing por teléfono»; cuando lo haga, se suma aquí."""
        h = self.herramientas
        if h is None:
            return set()
        sujeto = h._sujeto(turno, turno["entradas"][-1])
        identidad = await h.crm.resolver_identidad(
            ResolverIdentidad(subject_ref=sujeto, proposito="CONSULTAR_REGISTRO")
        )
        if identidad.estado != "VINCULADA":
            return set()
        pagina = await h.crm.registros(identidad, limit=100)
        return {str(r.evento_id) for r in pagina["items"] if r.estado not in ANULADOS}

    async def _elegir(self, turno: dict, texto: str, opciones: list[dict]) -> str:
        if self.coordinador is None:
            return NINGUNA
        referencia = f"recorrido:{turno['id']}:{turno['ultima_entrada_secuencia']}:{turno['worker_token']}"
        return await self.coordinador.elegir_opcion(
            texto, opciones, ambito=turno["ambito"], referencia=referencia
        )

    @staticmethod
    def _muestra_metodos(paso: PasoRecorrido) -> bool:
        """Los botones publicados deciden qué medios ofrece esta campaña."""
        medios = set()
        for opcion in paso.opciones:
            if opcion.accion.tipo in ("IR_A_PASO", "ENLACE_PAGO") and (m := metodo_escrito(opcion.texto)):
                medios.update(m.metodos)
        return len(medios) >= 2

    async def ofrecer_metodos(self, turno: dict) -> Propuesta | None:
        """Una consulta de pago puede abrir el selector aprobado antes del pase a una persona.

        Nunca se salta una condición obligatoria: solo se admite un paso visible o una transición
        directa de pago. Sin métodos publicados, sigue el flujo de ayuda normal.
        """
        if not self._atiende_ofrecimiento(turno) or not turno["entradas"]:
            return None
        texto = consulta_de_metodos(turno)
        if not texto:
            return None
        s = await asyncio.to_thread(self._situacion, turno)
        opciones = self._pagables(s)
        nombrados = eventos_nombrados(s.publicaciones, texto)
        if not nombrados and not s.abierto and not s.codigo:
            anterior = texto_previo_reciente(turno)
            if anterior and len(anterior) <= 400:
                nombrados = eventos_nombrados(s.publicaciones, anterior)
        if nombrados:
            opciones = [c for c in opciones if c["evento_id"] in nombrados]
        if s.codigo:
            version = self._version_por_codigo(s)
            if not version:
                return None
            opciones = [c for c in opciones if c["id"] == str(version["campana_id"])]
        elif s.abierto and not nombrados:
            opciones = [c for c in opciones if c["id"] == str(s.abierto["campana_id"])]
        if not opciones:
            return None
        decision = self._decidir_ofrecido(opciones, texto)
        if decision.tipo == "ELEGIR":
            if any(self._selector_de_pago(s, UUID(c["id"])) for c in decision.candidatas):
                return self._lista_para_elegir(decision, turno)
            return None
        selector = self._selector_de_pago(s, decision.campana_id)
        if not selector:
            return None
        try:
            propuesta = await self._ejecutar(turno, s, selector)
        except TurnoPerdido:
            return None
        if texto == turno["entradas"][-1]["texto"] or not isinstance(propuesta, PropuestaInteractiva):
            return propuesta
        # Si añadió «más información», conserva los mismos botones y añade datos publicados.
        datos = datos_de_campana(s.publicaciones, selector.campana_id) or {}
        detalle = " · ".join(datos[k] for k in ("evento", "fecha", "hora") if datos.get(k))
        cuerpo = f"{detalle}\n\n{propuesta.respuesta}"
        if not detalle or len(cuerpo) > 1024:
            return propuesta
        contenido = propuesta.contenido.model_copy(update={"body": cuerpo})
        return propuesta.model_copy(update={"respuesta": cuerpo, "contenido": contenido})

    def _selector_de_pago(self, s: Situacion, cid: UUID) -> Decision | None:
        decision = Decision("PRESENTAR", cid, motivo="consulta_metodos")
        campana = campana_publicada(s.publicaciones, cid)
        if not campana or campana.get("cobra_el_crm"):
            return None
        previo = s.recorridos.get(cid)
        if previo and (not previo["abierto"] or previo["estado_canonico"] not in ("INTERES", "CONDICIONES")):
            return None
        definicion = _definicion(previo or s.versiones[cid])
        paso = definicion.paso(previo["paso"] if previo else definicion.inicio)
        if not paso or definicion.tipo != "PAGADO":
            return None
        if not self._muestra_metodos(paso):
            destinos = [
                o
                for o in paso.opciones
                if o.accion.tipo == "IR_A_PASO"
                and "pagar" in _sin_tildes(o.texto).split()
                and (destino := definicion.paso(o.accion.paso))
                and destino.estado == "CONDICIONES"
                and not destino.alcanza_por_hecho
                and self._muestra_metodos(destino)
            ]
            if len(destinos) != 1:
                return None
            opcion = destinos[0]
            if previo:
                decision = Decision("OPCION", cid, paso.id, opcion.id)
            else:
                decision.paso = opcion.accion.paso
        return decision

    # ---- punto de entrada ----
    async def atender(self, turno: dict) -> Propuesta | None:
        """La respuesta del recorrido para este turno, o None para que siga la cadena de siempre."""
        if not turno["entradas"]:
            return None
        s = await asyncio.to_thread(self._situacion, turno)
        if not s.abierto and not s.versiones:
            return None  # el caso común: ninguna campaña tiene recorrido
        decision = await self._decidir(turno, s)
        if decision is None:
            return None
        try:
            return await self._ejecutar(turno, s, decision)
        except TurnoPerdido:
            return None

    async def _ejecutar(self, turno: dict, s: Situacion, d: Decision) -> Propuesta | None:
        if d.tipo == "PREGUNTAR":
            return self._preguntar(d.candidatas)
        if d.tipo == "OFRECER":
            return self._ofrecer(d.candidatas[0])
        if d.tipo == "ELEGIR":
            return self._lista_para_elegir(d, turno)
        if d.tipo == "CERRAR":
            return await asyncio.to_thread(self._cerrar_campana, turno, d)
        if d.tipo == "PRESENTAR":
            return await asyncio.to_thread(self._presentar, turno, s, d)
        if d.tipo == "DATO":
            return self._dato(turno, s, d)
        return await self._opcion(turno, s, d)

    def _dato(self, turno: dict, s: Situacion, d: Decision) -> Propuesta | None:
        """Responde con un dato publicado de la campaña y retoma el paso actual (mismos botones).
        No mueve el recorrido. Sin el dato publicado, deriva como con cualquier dato faltante."""
        rec = s.abierto
        datos = datos_de_campana(
            turno["publicaciones"], d.campana_id, self._grupo_marcador(turno, d.campana_id)
        )
        if rec is None or datos is None:
            return None
        campo = d.motivo
        campana = campana_publicada(turno["publicaciones"], d.campana_id) or {}
        if campo == "precio" and campana.get("acceso") == "GRATIS":
            dato = GRATUITA
        elif datos.get(campo):
            dato = f"{ETIQUETAS[campo]}: {datos[campo]}"
        else:
            return derivar("recorrido_dato_faltante")
        paso = _definicion(rec).paso(rec["paso"])
        if paso is None:
            return None
        if paso.estado == "CHECKOUT" and not campana.get("cobra_el_crm") and campo == "hora":
            return Propuesta(respuesta=dato, motivo=f"recorrido_dato:{rec['campana_id']}:{paso.id}")
        retomado = mensaje_de_paso(paso, rec["campana_id"], rec["version"], datos)
        cuerpo = f"{dato}\n\n{retomado.respuesta}" if retomado else dato
        return (
            mensaje_de_paso(paso, rec["campana_id"], rec["version"], datos, cuerpo=cuerpo)
            or mensaje_de_paso(paso, rec["campana_id"], rec["version"], datos, cuerpo=dato)
            or Propuesta(respuesta=dato, motivo=f"recorrido_dato:{rec['campana_id']}:{paso.id}")
        )

    # ---- «¿Sobre cuál evento?» ----
    def _ofrecer(self, c: dict) -> Propuesta:
        """Una sola campaña relacionada: se ofrece, no se supone. Solo nombra el evento."""
        cuerpo = OFRECER.format(evento=c["evento"])
        return con_botones(
            cuerpo, [(id_campana(c["id"]), SI), (ID_OTRO, OTRO_EVENTO)], False, "recorrido_ofrecer"
        )

    def _preguntar(self, candidatas: list[dict]) -> Propuesta:
        """Texto fijo con un botón por campaña y «Otro evento»: botones si caben (3), si no una lista (10)."""
        lineas = "\n".join("• " + self._texto_de_candidata(c) for c in candidatas[:9])
        cuerpo = f"{SOBRE_CUAL}\n\n{lineas}"
        if len(cuerpo) > 1024:
            cuerpo = SOBRE_CUAL
        ciudades = [c["ciudad"] for c in candidatas]
        if len(candidatas) <= 2 and all(ciudades) and len(set(ciudades)) == len(ciudades):
            # Se distinguen por ciudad; el detalle (evento y fecha) va en el cuerpo.
            titulos = [_titulo(c["ciudad"], 20) for c in candidatas]
            if len(set(titulos)) == len(titulos):
                opciones = [(id_campana(c["id"]), t) for c, t in zip(candidatas, titulos, strict=True)]
                return con_botones(cuerpo, [*opciones, (ID_OTRO, OTRO_EVENTO)], False, "recorrido_sobre_cual")
        filas = [
            {
                "id": id_campana(c["id"]),
                "title": _titulo(c["evento"], 24),
                "description": _titulo(
                    " · ".join(
                        p for p in (c["ciudad"], _fechas_texto([c["fecha"]]) if c["fecha"] else "") if p
                    ),
                    72,
                )
                or None,
            }
            for c in candidatas[:9]
        ]
        filas.append({"id": ID_OTRO, "title": OTRO_EVENTO})
        contenido = ContenidoInteractivo(type="interactive", body=cuerpo, button_text=BOTON_LISTA, rows=filas)
        return PropuestaInteractiva(respuesta=cuerpo, contenido=contenido, motivo="recorrido_sobre_cual")

    # ---- escritura: abrir, retomar, cambiar ----
    def _bloquear(self, conn, turno: dict) -> dict:
        """Bloquea la conversación (como `Cola.completar`) y comprueba que el turno sigue siendo mío."""
        bloquear_sujeto(conn, turno["ambito"], turno["interlocutor"])
        actual = conn.execute("SELECT * FROM conversacion WHERE id=%s FOR UPDATE", (turno["id"],)).fetchone()
        if (
            actual["worker_token"] != turno["worker_token"]
            or actual["revision"] != turno["revision"]
            or actual["atencion"] != "AUTOMATICA"
        ):
            raise TurnoPerdido
        return actual

    def _presentar(self, turno: dict, s: Situacion, d: Decision) -> Propuesta | None:
        """Abre el recorrido de la campaña (o lo retoma) y manda su paso actual."""
        datos = datos_de_campana(
            turno["publicaciones"], d.campana_id, self._grupo_marcador(turno, d.campana_id)
        )
        if datos is None:
            return None  # la campaña ya no está publicada: se atiende como hoy con una campaña vencida
        with self.almacen.conexion() as conn:
            self._bloquear(conn, turno)
            version = s.versiones.get(d.campana_id)
            if version is None and d.campana_id not in s.recorridos:
                return None
            # Spec 039: un recorrido que se abre con la frase de entrada de la campaña dispara sus flujos.
            desde_frase = bool(s.codigo) and (
                (version is not None and version["codigo"] == s.codigo)
                or str(s.campana_del_codigo) == str(d.campana_id)
            )
            rec = self._abrir_o_retomar(conn, turno, d.campana_id, version, desde_frase, d.paso)
            definicion = _definicion(rec)
            paso = definicion.paso(rec["paso"]) or definicion.paso(definicion.inicio)
            propuesta = mensaje_de_paso(paso, rec["campana_id"], rec["version"], datos)
            return propuesta or derivar("recorrido_dato_faltante")

    def _abrir_o_retomar(
        self,
        conn,
        turno: dict,
        campana_id,
        version: dict,
        desde_frase: bool = False,
        paso_inicial: str | None = None,
    ) -> dict:
        previo = conn.execute(
            """SELECT r.*,v.definicion,v.tipo FROM recorrido r
            JOIN recorrido_version v ON v.campana_id=r.campana_id AND v.version=r.version
            WHERE r.conversacion_id=%s AND r.campana_id=%s""",
            (turno["id"], campana_id),
        ).fetchone()
        abierto = conn.execute(
            "SELECT id,campana_id FROM recorrido WHERE conversacion_id=%s AND abierto", (turno["id"],)
        ).fetchone()
        if abierto and abierto["campana_id"] == campana_id:
            self._anotar_turno(conn, abierto["id"], turno)
            return previo  # vuelve a entrar por la misma campaña: sigue donde iba, sin duplicar
        if abierto:
            self._cerrar(conn, abierto["id"], "CAMBIO_DE_CAMPANA", turno)
        if previo:
            conn.execute(
                """UPDATE recorrido SET abierto=true,motivo_cierre=NULL,turno_secuencia=%s,
                revision=revision+1,actualizado_en=now() WHERE id=%s""",
                (turno["ultima_entrada_secuencia"], previo["id"]),
            )
            self.registrar(
                conn, previo["id"], "REABIERTO", a=previo["paso"], mensaje_id=turno["entradas"][-1]["id"]
            )
            return conn.execute(
                """SELECT r.*,v.definicion,v.tipo FROM recorrido r JOIN recorrido_version v
                ON v.campana_id=r.campana_id AND v.version=r.version WHERE r.id=%s""",
                (previo["id"],),
            ).fetchone()
        definicion = DefinicionRecorrido.model_validate(version["definicion"])
        inicio = definicion.paso(paso_inicial or definicion.inicio)
        rid = nuevo_id()
        conn.execute(
            """INSERT INTO recorrido(id,ambito,conversacion_id,campana_id,version,paso,estado_canonico,
            turno_secuencia) VALUES(%s,%s,%s,%s,%s,%s,%s,%s)""",
            (
                rid,
                turno["ambito"],
                turno["id"],
                campana_id,
                version["version"],
                inicio.id,
                estado_por_paso(definicion.tipo, "INTERES", inicio.estado),
                turno["ultima_entrada_secuencia"],
            ),
        )
        self.registrar(conn, rid, "ABIERTO", a=inicio.id, mensaje_id=turno["entradas"][-1]["id"])
        if desde_frase:
            self._disparar_flujos(conn, rid, turno, campana_id)
        return conn.execute(
            """SELECT r.*,v.definicion,v.tipo FROM recorrido r JOIN recorrido_version v
            ON v.campana_id=r.campana_id AND v.version=r.version WHERE r.id=%s""",
            (rid,),
        ).fetchone()

    def _disparar_flujos(self, conn, recorrido_id, turno: dict, campana_id) -> None:
        """FRASE_ENTRADA (spec 039): se programa en la misma transacción que abre el recorrido, anclada al
        mensaje con la frase. Solo corren los flujos encendidos; sin `flujos` no hace nada."""
        # Import tardío: el módulo de flujos usa los marcadores y pasos de este.
        from renaser_conversacion.dominio.flujos_recorrido import FlujosRecorrido

        entrada = turno["entradas"][-1]
        t = ahora()
        FlujosRecorrido(self.almacen).disparar(
            conn,
            recorrido_id,
            turno["ambito"],
            campana_id,
            "FRASE_ENTRADA",
            entrada["id"],
            t,
            base_en=entrada.get("occurred_at") or t,
        )

    @staticmethod
    def _anotar_turno(conn, recorrido_id, turno: dict):
        conn.execute(
            "UPDATE recorrido SET turno_secuencia=%s,revision=revision+1,actualizado_en=now() WHERE id=%s",
            (turno["ultima_entrada_secuencia"], recorrido_id),
        )

    def _cerrar(self, conn, recorrido_id, motivo: str, turno: dict | None = None):
        self._absorber_datos(conn, recorrido_id)
        conn.execute(
            """UPDATE recorrido SET abierto=false,motivo_cierre=%s,revision=revision+1,actualizado_en=now()
            WHERE id=%s AND abierto""",
            (motivo, recorrido_id),
        )
        self.registrar(
            conn,
            recorrido_id,
            "CERRADO",
            accion=motivo,
            mensaje_id=turno["entradas"][-1]["id"] if turno else None,
        )

    def _cerrar_campana(self, turno: dict, d: Decision) -> Propuesta | None:
        """Cierra el recorrido abierto porque su campaña ya no rige (o la persona entró por otra sin
        recorrido). La campaña retirada o vencida se dice con el texto fijo; el cambio por otra campaña
        sin recorrido deja la respuesta a la cadena de siempre."""
        with self.almacen.conexion() as conn:
            self._bloquear(conn, turno)
            abierto = conn.execute(
                "SELECT id FROM recorrido WHERE conversacion_id=%s AND campana_id=%s AND abierto",
                (turno["id"], d.campana_id),
            ).fetchone()
            if abierto:
                self._cerrar(conn, abierto["id"], d.motivo, turno)
        if d.motivo == "CAMBIO_DE_CAMPANA":
            return None
        return menu._con_menu(CAMPANA_CERRADA, "recorrido_campana_cerrada")

    # ---- opciones ----
    async def _opcion(self, turno: dict, s: Situacion, d: Decision) -> Propuesta | None:
        rec = s.recorridos.get(d.campana_id)
        datos = datos_de_campana(
            turno["publicaciones"], d.campana_id, self._grupo_marcador(turno, d.campana_id)
        )
        if rec is not None and rec["abierto"]:
            motivo = self._retirada(s, rec)
            if motivo:  # la campaña se retiró o venció: se cierra y se avisa con el texto fijo
                cierre = Decision("CERRAR", d.campana_id, motivo=motivo)
                return await asyncio.to_thread(self._cerrar_campana, turno, cierre)
        if datos is None or (rec is None and d.campana_id not in s.versiones):
            return None  # botón de una campaña que ya no está publicada: como hoy
        if rec is None or not rec["abierto"]:
            # La referencia manda: el botón es de otra campaña. Se cambia a ella y se repite su paso.
            if d.campana_id not in s.versiones:
                return None
            nuevo = Decision("PRESENTAR", d.campana_id, motivo="boton_de_otra_campana")
            return await asyncio.to_thread(self._presentar, turno, s, nuevo)
        definicion = _definicion(rec)
        if rec["turno_secuencia"] == turno["ultima_entrada_secuencia"] or rec["paso"] != d.paso:
            return self._repetir(definicion, rec, datos)  # botón viejo, o un turno que se reintenta
        paso = definicion.paso(rec["paso"])
        opcion = next((o for o in paso.opciones if o.id == d.opcion), None)
        if opcion is None:
            return self._repetir(definicion, rec, datos)
        return await self._aplicar(turno, rec, definicion, paso, opcion, datos)

    @staticmethod
    def _repetir(definicion, rec, datos) -> Propuesta:
        paso = definicion.paso(rec["paso"])
        propuesta = mensaje_de_paso(paso, rec["campana_id"], rec["version"], datos)
        return propuesta or derivar("recorrido_dato_faltante")

    async def _aplicar(self, turno, rec, definicion, paso, opcion, datos) -> Propuesta:
        """Ejecuta la acción de la opción. Lo que se envía es siempre texto aprobado, un dato publicado o
        un texto fijo del sistema; el estado duro nunca cambia aquí."""
        accion = opcion.accion
        tipo = accion.tipo
        campana = campana_publicada(turno["publicaciones"], rec["campana_id"])
        nuevo_paso, cerrar, datos_nuevos = None, None, []

        def con_los_botones_del_paso(cuerpo: str) -> Propuesta:
            return mensaje_de_paso(
                paso, rec["campana_id"], rec["version"], datos, cuerpo=cuerpo
            ) or Propuesta(respuesta=cuerpo, motivo=f"recorrido:{rec['campana_id']}:{paso.id}")

        if tipo == "IR_A_PASO":
            destino = definicion.paso(accion.paso)
            if destino.alcanza_por_hecho:
                return self._repetir(definicion, rec, datos)  # a ese paso solo se llega por un hecho del CRM
            propuesta = mensaje_de_paso(destino, rec["campana_id"], rec["version"], datos)
            if propuesta is None:
                return derivar("recorrido_dato_faltante")
            # Al elegir por escrito puede preguntar la hora en la misma frase. Se mantienen
            # el paso de pago externo, sus instrucciones publicadas y sus botones.
            entrada = turno["entradas"][-1]
            if (
                destino.estado == "CHECKOUT"
                and not datos.get("cobra_el_crm")
                and entrada["tipo"] == "text"
                and dato_preguntado(entrada.get("texto") or "") == "hora"
                and self._muestra_metodos(paso)
            ):
                if not datos.get("hora"):
                    return derivar("recorrido_dato_faltante")
                cuerpo = f"{ETIQUETAS['hora']}: {datos['hora']}\n\n{propuesta.respuesta}"
                propuesta = mensaje_de_paso(destino, rec["campana_id"], rec["version"], datos, cuerpo)
                if propuesta is None:
                    return derivar("recorrido_dato_faltante")
            nuevo_paso = destino
        elif tipo == "DATO_EVENTO":
            if not datos.get(accion.campo):
                return derivar("recorrido_dato_faltante")
            propuesta = con_los_botones_del_paso(f"{ETIQUETAS[accion.campo]}: {datos[accion.campo]}")
        elif tipo == "UNIRSE_GRUPO":
            # Spec 013: el grupo de la ciudad de la persona (o, si no la sabemos, se le pregunta); el
            # de la campaña
            # y el general son el respaldo. Tocar el botón es pedirlo: se manda aunque ya se le haya mandado.
            selector = await asyncio.to_thread(grupos.Grupos(self.almacen).selector, turno, rec["campana_id"])
            eleccion = selector.elegir()
            if eleccion.tipo in ("CIUDAD", "GRUPO"):
                return grupos.propuesta_de(eleccion)
            if eleccion.tipo == "NADA":
                return derivar("recorrido_dato_faltante")
            propuesta = con_los_botones_del_paso(GRUPO.format(enlace=eleccion.enlace))
            propuesta.efecto_grupo = eleccion.efecto()
        elif tipo == "ENLACE_PAGO" and datos.get("cobra_el_crm"):
            # Spec 018: cada persona paga su propia orden. Sin inscripción, primero se inscribe (y de ahí
            # sale su código); inscrita, se le da su instrucción, la misma mientras esté en plazo.
            propuesta = await self._cobrar(turno, campana)
            datos_nuevos = propuesta.datos
        elif tipo == "ENLACE_PAGO":
            if not datos.get("enlace_pago"):
                return derivar("recorrido_dato_faltante")
            # El paso de pago (estado CHECKOUT) lleva el enlace con su marcador; sin él, un texto fijo.
            destino = next(
                (p for p in definicion.pasos if p.estado == "CHECKOUT" and not p.alcanza_por_hecho), None
            )
            propuesta = (
                mensaje_de_paso(destino, rec["campana_id"], rec["version"], datos) if destino else None
            )
            if propuesta is not None:
                nuevo_paso = destino
            else:
                texto = ENLACE_PAGO.format(enlace=datos["enlace_pago"])
                propuesta = Propuesta(respuesta=texto, motivo="recorrido_enlace_pago")
        elif tipo == "DERIVAR":
            propuesta = Propuesta(respuesta=menu.PERSONA, derivar=True, motivo="recorrido_derivar")
        elif tipo == "TERMINAR":
            propuesta = menu._con_menu(menu.CORTESIA, "recorrido_terminado")
            cerrar = "TERMINADO"
        elif tipo in ("INSCRIBIR", "REENVIAR_QR") and turno.get("proveedor", "whatsapp") != "whatsapp":
            # En una red no hay teléfono verificado: no se inscribe ni se reenvía un QR, se lleva a WhatsApp.
            propuesta = await self._llevar_a_whatsapp(turno)
        elif tipo == "INSCRIBIR":
            propuesta = await self._inscribir(turno, campana)
            datos_nuevos = propuesta.datos
        else:  # REENVIAR_QR
            propuesta = await self._reenviar_qr(turno, campana) or Propuesta(
                respuesta=SIN_INSCRIPCION_VISIBLE, derivar=True, motivo="recorrido_sin_registro"
            )
        await asyncio.to_thread(self._guardar, turno, rec, definicion, tipo, nuevo_paso, cerrar, datos_nuevos)
        return propuesta

    def _guardar(self, turno, rec, definicion, accion, nuevo_paso, cerrar, datos_nuevos):
        with self.almacen.conexion() as conn:
            self._bloquear(conn, turno)
            actual = conn.execute("SELECT * FROM recorrido WHERE id=%s", (rec["id"],)).fetchone()
            if not actual["abierto"]:
                return
            paso, estado = actual["paso"], actual["estado_canonico"]
            if nuevo_paso is not None:
                paso = nuevo_paso.id
                estado = estado_por_paso(definicion.tipo, estado, nuevo_paso.estado)
            datos = {**actual["datos"], **{d.campo: d.valor for d in datos_nuevos}}
            conn.execute(
                """UPDATE recorrido SET paso=%s,estado_canonico=%s,datos=%s,turno_secuencia=%s,
                ultima_accion=%s,revision=revision+1,actualizado_en=now() WHERE id=%s""",
                (paso, estado, Jsonb(datos), turno["ultima_entrada_secuencia"], accion, rec["id"]),
            )
            if cerrar:
                self._cerrar(conn, rec["id"], cerrar, turno)
                return
            cambio = (paso, estado) != (actual["paso"], actual["estado_canonico"])
            self.registrar(
                conn,
                rec["id"],
                "PASO" if cambio else "ACCION",
                de=actual["paso"],
                a=paso,
                accion=accion,
                mensaje_id=turno["entradas"][-1]["id"],
            )

    # ---- acciones que delega ----
    async def _llevar_a_whatsapp(self, turno: dict) -> Propuesta:
        if self.a_whatsapp is None:
            return derivar("recorrido_red_sin_whatsapp")
        return await asyncio.to_thread(self.a_whatsapp, turno)

    async def _inscribir(self, turno: dict, campana: dict) -> Propuesta:
        """La inscripción es la de siempre (consentimiento, nombre, CRM); aquí solo se limita al evento de
        la campaña y a sus días. Sin CRM no se promete nada: queda un aviso y se anota como pendiente."""
        if self.herramientas is None:
            return Propuesta(respuesta=PENDIENTE_INSCRIPCION, motivo="recorrido_inscripcion_pendiente")
        copia = copy.deepcopy({**turno, "publicaciones": []})
        copia["publicaciones"] = self._del_evento(turno["publicaciones"], campana)
        copia["intencion"] = "inscribir"
        resultado = await self.herramientas.atender_turno(copia)
        return resultado or Propuesta(
            respuesta=PENDIENTE_INSCRIPCION, motivo="recorrido_inscripcion_pendiente"
        )

    @staticmethod
    def _del_evento(publicaciones: list[dict], campana: dict) -> list[dict]:
        propio = evento_de(publicaciones, campana.get("evento_id"))
        if propio is None:
            return []
        propio = copy.deepcopy(propio)
        facts = propio["contenido"]["facts"]
        facts["dias"] = dias_de_campana(campana, facts) or facts.get("dias") or []
        return [propio]

    async def _cobrar(self, turno: dict, campana: dict) -> Propuesta:
        """El botón de pago de una campaña que cobra con el CRM (spec 018)."""
        h = self.herramientas
        if h is None:
            return Propuesta(respuesta=COBRO_NO_DISPONIBLE, derivar=True, motivo="recorrido_cobro_sin_crm")
        mensaje = turno["entradas"][-1]
        try:
            sujeto = h._sujeto(turno, mensaje)
            identidad = await h.crm.resolver_identidad(
                ResolverIdentidad(subject_ref=sujeto, proposito="CONSULTAR_REGISTRO")
            )
            registros = []
            if identidad.estado == "VINCULADA":
                pagina = await h.crm.registros(identidad, evento_id=UUID(str(campana["evento_id"])), limit=10)
                registros = pagina["items"]
            if not registros:
                return await self._inscribir(turno, campana)
            operacion = await h.crm.resolver_identidad(
                ResolverIdentidad(subject_ref=sujeto, proposito="OPERACION")
            )
            cobro = await h.crm.cobro(operacion, registros[0].registro_id)
        except Exception:  # noqa: BLE001 - sin CRM no se inventa un código: pasa a una persona
            return Propuesta(respuesta=COBRO_NO_DISPONIBLE, derivar=True, motivo="recorrido_cobro_sin_crm")
        if cobro.estado == "SIN_CUPO":
            return Propuesta(respuesta=texto_sin_aforo_de(cobro), motivo="recorrido_cobro_sin_cupo")
        if cobro.estado != "LISTA" or not cobro.texto:
            return Propuesta(
                respuesta=COBRO_NO_DISPONIBLE, derivar=True, motivo="recorrido_cobro_" + cobro.estado.lower()
            )
        return Propuesta(respuesta=cobro.texto, motivo="recorrido_cobro_crm")

    async def _reenviar_qr(self, turno: dict, campana: dict) -> Propuesta | None:
        h = self.herramientas
        if h is None:
            return None
        mensaje = turno["entradas"][-1]
        try:
            sujeto = h._sujeto(turno, mensaje)
            identidad = await h.crm.resolver_identidad(
                ResolverIdentidad(subject_ref=sujeto, proposito="CONSULTAR_REGISTRO")
            )
            if identidad.estado != "VINCULADA":
                return None
            pagina = await h.crm.registros(identidad, evento_id=UUID(str(campana["evento_id"])), limit=10)
        except Exception:  # noqa: BLE001 - sin CRM se dice que no se encontró, no se inventa
            return None
        if not pagina["items"]:
            return None
        boton = {
            "interactive": {
                "type": "button_reply",
                "button_reply": {"id": f"qr:{pagina['items'][0].registro_id}", "title": "QR"},
            }
        }
        copia = {**turno, "entradas": [*turno["entradas"][:-1], {**mensaje, "contenido": boton}]}
        return await h.atender_turno(copia)

    # ---- datos y eventos ----
    @staticmethod
    def _absorber_datos(conn, recorrido_id):
        """Los datos que la persona dio mientras este recorrido estuvo abierto (nombre, ciudad…) quedan
        con él y no con otra campaña."""
        rec = conn.execute("SELECT * FROM recorrido WHERE id=%s", (recorrido_id,)).fetchone()
        desde = conn.execute(
            """SELECT max(created_at) AS desde FROM recorrido_evento WHERE recorrido_id=%s
            AND tipo IN ('ABIERTO','REABIERTO')""",
            (recorrido_id,),
        ).fetchone()["desde"]
        if desde is None:
            return
        captados = conn.execute(
            """SELECT campo,valor FROM observacion WHERE conversacion_id=%s AND created_at>=%s
            ORDER BY created_at""",
            (rec["conversacion_id"], desde),
        ).fetchall()
        nuevos = {o["campo"]: o["valor"] for o in captados}
        if nuevos and {**rec["datos"], **nuevos} != rec["datos"]:
            conn.execute(
                "UPDATE recorrido SET datos=%s,revision=revision+1 WHERE id=%s",
                (Jsonb({**rec["datos"], **nuevos}), recorrido_id),
            )

    @staticmethod
    def registrar(conn, recorrido_id, tipo: str, de=None, a=None, accion=None, mensaje_id=None, hecho=None):
        """Anota el cambio (solo inserción) y encola el sobre `recorrido.cambio` para el CRM, en la misma
        transacción. Lo usan el motor y el worker de hechos."""
        # Import tardío: la cola importa el almacén, que a su vez nos conoce a través de los workers.
        from renaser_conversacion.workers.cola import ColaIntegracion

        rec = conn.execute(
            """SELECT r.*,c.cuenta_id,i.interlocutor,cc.proveedor FROM recorrido r
            JOIN conversacion c ON c.id=r.conversacion_id
            JOIN identidad_canal i ON i.id=c.identidad_id
            JOIN cuenta_canal cc ON cc.id=c.cuenta_id WHERE r.id=%s""",
            (recorrido_id,),
        ).fetchone()
        secuencia = conn.execute(
            "SELECT coalesce(max(secuencia),0)+1 AS n FROM recorrido_evento WHERE recorrido_id=%s",
            (recorrido_id,),
        ).fetchone()["n"]
        evento_id = nuevo_id()
        conn.execute(
            """INSERT INTO recorrido_evento(id,ambito,recorrido_id,secuencia,tipo,de,a,mensaje_id,accion,
            hecho_crm_ref) VALUES(%s,%s,%s,%s,%s,%s,%s,%s,%s,%s)""",
            (evento_id, rec["ambito"], recorrido_id, secuencia, tipo, de, a, mensaje_id, accion, hecho),
        )
        if rec["proveedor"] != "whatsapp":
            # Una persona de red no tiene teléfono verificado: el contrato del CRM exige uno para acreditarla,
            # así que el cambio queda solo en el historial local del bot (spec 016).
            return
        evidencia = conn.execute(
            """SELECT * FROM mensaje WHERE conversacion_id=%s AND direccion='ENTRANTE'
            AND procedencia='VIVO'
            ORDER BY secuencia DESC LIMIT 1""",
            (rec["conversacion_id"],),
        ).fetchone()
        if evidencia is None:
            return
        en = ahora()
        payload = RecorridoCRM(
            subject_ref=SujetoCanal(
                account_id=rec["cuenta_id"],
                conversation_id=rec["conversacion_id"],
                interlocutor=rec["interlocutor"],
                message_id=evidencia["id"],
                provider_message_id=evidencia["provider_message_id"],
                occurred_at=evidencia["occurred_at"],
                evidence_hash=evidencia["payload_hash"],
            ),
            recorrido_id=recorrido_id,
            campana_id=rec["campana_id"],
            version=rec["version"],
            paso=rec["paso"],
            estado_canonico=rec["estado_canonico"],
            abierto=rec["abierto"],
            motivo_cierre=rec["motivo_cierre"],
        ).model_dump(mode="json", exclude_none=True)
        sobre = SobreIntegracion(
            schema_version=1,
            event_id=evento_id,
            type=TIPO_SOBRE,
            origin=ORIGEN_SOBRE,
            occurred_at=en,
            ambito=rec["ambito"],
            entity_type=ENTIDAD_SOBRE,
            entity_id=recorrido_id,
            entity_version=secuencia,
            correlation_id=nuevo_id(),
            payload=payload,
            payload_hash=digest(payload),
        )
        ColaIntegracion(None).encolar(sobre, conn=conn)
