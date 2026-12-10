"""Grupos de WhatsApp por zona (spec 013): qué enlace se le da a cada persona.

El CRM es la autoridad de los grupos: los publica por el feed (`grupos:catalogo`, tipo `GRUPOS`) y pone el
grupo efectivo de cada campaña en sus hechos (`grupo_whatsapp_id`, `grupo_origen`). Este módulo solo
elige. **La IA no
elige ni redacta el enlace**: lo escribe el código desde el dato publicado, con textos fijos.

Orden de elección (un enlace por respuesta):

1. Mudanza: si dice que se mudó a una ciudad distinta de la recordada, esa ciudad se guarda (queda el
historial) y es la
   ciudad efectiva.
2. Ciudad efectiva = la dicha en este turno, o la recordada (observaciones del bot de esa persona, cualquier
   conversación). Sin ciudad y con grupos que dependen de ella: se pregunta con botones.
3. Con ciudad: grupo que la cubre → ese; un país distinto de Perú → el grupo «Fuera del Perú»; una
ciudad del Perú sin
   grupo → respaldo.
4. Asiste en otra ciudad: la campaña tiene un grupo distinto del de su ciudad → se pregunta cuál
quiere, y se respeta
   lo que elija para esa campaña (sin cambiar su ciudad guardada).
5. Respaldo: grupo de la campaña (o del evento) → grupo general (`CONVERSATION_GRUPO_WHATSAPP_URL`) → ninguno.
0. Si llegó por una campaña que no tiene grupo, no se le da ninguno (23 nov 2026, pedido de Ricardo).
6. No repetir: un enlace ya mandado no se reenvía sin que lo pida.
"""

import re
import unicodedata
from dataclasses import dataclass, field
from uuid import UUID

from renaser_conversacion.dominio.contratos import ContenidoInteractivo
from renaser_conversacion.dominio.modelos import DatoCaptado, Propuesta
from renaser_conversacion.dominio.variantes import redactar

MODELO = "grupos-v1"

# --- Textos fijos --------------------------------------------------------------------------------------
# Las marcas al final de cada pregunta dicen en qué paso va la persona (como en la captación).
PIDE_CIUDAD = "Para pasarte el grupo que te corresponde, ¿de qué ciudad eres?"
# G9 (spec 044): de 2 a 3 redacciones; la primera es la de siempre y sale cuando no hay semilla de persona.
PIDE_CIUDAD_VARIANTES = (
    PIDE_CIUDAD,
    "Para darte el grupo que te toca, ¿de qué ciudad nos escribes?",
    "Cuéntame, ¿de qué ciudad eres? Así te paso el grupo que te corresponde.",
)
PIDE_CIUDAD_ESCRIBE = "Escríbeme el nombre de tu ciudad."
PIDE_CIUDAD_OTRA_VEZ = "Escríbeme solo el nombre de tu ciudad, por ejemplo: Arequipa."
PIDE_GRUPO = "Tu ciudad es {ciudad} y este evento es en {evento}. ¿Qué grupo te paso?"
PIDE_GRUPO_VARIANTES = (
    PIDE_GRUPO,
    "Veo que eres de {ciudad} y este evento es en {evento}. ¿Qué grupo te paso?",
)
PREGUNTAS = (*PIDE_CIUDAD_VARIANTES, PIDE_CIUDAD_ESCRIBE, PIDE_CIUDAD_OTRA_VEZ)
MARCA_PIDE_GRUPO = "¿Qué grupo te paso?"

ENLACE = "¡Claro! 🙌 Este es el enlace del grupo de {nombre}:\n{enlace}"
ENLACE_GENERAL = "¡Claro! 🙌 Este es el enlace de nuestro grupo de WhatsApp:\n{enlace}"
ENLACES = (
    ENLACE,
    "¡Con gusto! 😊 Aquí tienes el enlace del grupo de {nombre}:\n{enlace}",
    "¡Listo! 🙌 Entra al grupo de {nombre} con este enlace:\n{enlace}",
)
ENLACES_GENERAL = (
    ENLACE_GENERAL,
    "¡Con gusto! 😊 Aquí tienes el enlace de nuestro grupo de WhatsApp:\n{enlace}",
)
MUDANZA = "¡Gracias por avisar! 🙌 Actualicé tu ciudad a {ciudad}.\n\n"
YA_LO_TIENE = (
    "Ya te pasé el enlace del grupo de {nombre} 😊. Si necesitas que te lo mande otra vez, "
    "escríbeme «reenvíame el enlace»."
)
SIN_GRUPO = "Por ahora no tengo un enlace de grupo para ti. En breve el equipo te lo comparte."

BOTON_OTRA = "Otra ciudad"
BOTON_FUERA = "Fuera del Perú"
BOTON_LISTA = "Ver opciones"
ID_CIUDAD = "grupo:ciudad:"
ID_ELEGIR = "grupo:elegir:"
FUERA_DEL_PERU = "Fuera del Perú"

# --- Intenciones -----------------------------------------------------------------------------------------
MUDO = re.compile(
    r"\b(?:me\s+mud[eé]\s+(?:a|para)|me\s+(?:fui|cambi[eé]|traslad[eé])\s+a(?:\s+vivir\s+a)?|"
    r"me\s+voy\s+a\s+vivir\s+a|(?:ahora|ya)\s+(?:vivo|resido|estoy\s+viviendo)\s+en)\s+"
    r"(?P<ciudad>[^\W\d_][\w .'\-]{1,60}?)\s*[.!,]*\s*$",
    re.IGNORECASE,
)
PIDE_GRUPO_TEXTO = re.compile(r"\b(?:grupo|grupos|comunidad)\b", re.IGNORECASE)
# «Reenvíame el enlace» (la frase que le damos): solo vale si ya se le mandó un enlace de grupo.
REENVIAR_ENLACE = re.compile(
    r"\b(?:reenv[ií]a(?:me)?|m[aá]nda(?:me)?|p[aá]sa(?:me)?|env[ií]a(?:me)?)\s+(?:de\s+nuevo\s+|otra\s+vez\s+)?"
    r"(?:el\s+)?(?:enlace|link)\b",
    re.IGNORECASE,
)
QUIERE_UNIRSE = re.compile(
    r"\b(?:unir\w*|entrar|ingresar|sumarme|a[ñn]adir|agregar|p[aá]s\w*|m[aá]nd\w*|env[ií]\w*|dame|quiero|quisiera|"
    r"necesito|cu[aá]l|d[oó]nde|c[oó]mo|reenv\w*)",
    re.IGNORECASE,
)
REENVIO = re.compile(
    r"(?:otra\s+vez|de\s+nuevo|reenv|vuelve\s+a\s+(?:pasar|mandar|enviar)|vuelve\s+a\s+mandar|no\s+me\s+lleg|"
    r"se\s+me\s+perdi|perd[ií])",
    re.IGNORECASE,
)
SALUDO_O_INFO = re.compile(
    r"^(?:hola|holaa|buenas|buenos|buen|saludos|info|informaci[oó]n|informes|quiero|quisiera|me\s+interesa|"
    r"necesito|hi)\b",
    re.IGNORECASE,
)
SIN_INSCRIPCION = re.compile(
    r"(?:entrada|inscri|registr|pagar|pago|comprar|ticket|\bqr\b|\(\s*[a-z0-9-]+\s*\))", re.IGNORECASE
)
PREFIJO_CIUDAD = re.compile(
    r"^(?:soy\s+de|vivo\s+en|estoy\s+en|desde|de|en|mi\s+ciudad\s+es)\s+", re.IGNORECASE
)
CIUDAD_VALIDA = re.compile(r"^[^\W\d_]+(?:[ '\-.,][^\W\d_]+){0,6}\.?$")
NO_CIUDAD = frozenset(
    "hola ok okay si sí no gracias listo bien quiero para por favor que qué como cómo bot persona humano "
    "cuanto cuánto cuesta precio costo cuando cuándo donde dónde hora horario".split()
)

# Países (y formas de decirlo) que no son Perú: la persona vive fuera del Perú. Normalizados.
PAISES_FUERA = frozenset(
    """chile bolivia ecuador colombia argentina mexico venezuela brasil brazil paraguay uruguay panama
    costa rica guatemala honduras el salvador nicaragua cuba republica dominicana puerto rico espana
    estados unidos usa eeuu ee uu canada italia francia alemania inglaterra reino unido portugal japon
    china australia suiza holanda belgica suecia noruega israel emiratos extranjero otro pais
    fuera del peru fuera de peru exterior""".split()
)
# Pares de dos palabras que el split de arriba separa; se comparan completos.
PAISES_COMPUESTOS = frozenset(
    {
        "costa rica",
        "el salvador",
        "republica dominicana",
        "puerto rico",
        "estados unidos",
        "ee uu",
        "reino unido",
        "otro pais",
        "fuera del peru",
        "fuera de peru",
    }
)
PAISES_UNA_PALABRA = PAISES_FUERA - {
    "costa",
    "rica",
    "el",
    "salvador",
    "republica",
    "dominicana",
    "puerto",
    "rico",
    "estados",
    "unidos",
    "ee",
    "uu",
    "reino",
    "unido",
    "otro",
    "pais",
    "fuera",
    "del",
    "de",
    "peru",
}


def normalizar(texto: str | None) -> str:
    """Sin tildes, en minúsculas y con un solo espacio: igual que `Ciudades.normalizar` del CRM."""
    if not texto:
        return ""
    sin_marcas = "".join(c for c in unicodedata.normalize("NFD", texto) if not unicodedata.combining(c))
    return re.sub(r"[^\w]+|_", " ", sin_marcas.lower()).strip()


def es_pais_fuera(norm: str) -> bool:
    return norm in PAISES_COMPUESTOS or norm in PAISES_UNA_PALABRA


# --- El catálogo publicado ------------------------------------------------------------------------------
@dataclass(frozen=True)
class Grupo:
    id: str
    nombre: str
    enlace: str
    ciudades: frozenset
    fuera: bool = False


def catalogo_de(publicaciones: list[dict]) -> list[Grupo]:
    """Los grupos activos del último catálogo publicado por el CRM (ninguno si se retiró)."""
    for p in publicaciones or []:
        contenido = p.get("contenido") or {}
        if contenido.get("type") != "GRUPOS":
            continue
        grupos = []
        for g in (contenido.get("facts") or {}).get("grupos") or []:
            enlace = str(g.get("enlace") or "")
            if not enlace.startswith("https://chat.whatsapp.com/"):
                continue
            grupos.append(
                Grupo(
                    id=str(g.get("id")),
                    nombre=str(g.get("nombre") or ""),
                    enlace=enlace,
                    ciudades=frozenset(normalizar(c) for c in g.get("ciudades") or [] if normalizar(c)),
                    fuera=bool(g.get("fuera_del_peru")),
                )
            )
        return grupos
    return []


def campana_de_codigo(publicaciones: list[dict], codigo: str | None) -> dict | None:
    """Los hechos publicados de la campaña con ese código `(c:…)`."""
    if not codigo:
        return None
    for p in publicaciones or []:
        contenido = p.get("contenido") or {}
        hechos = contenido.get("facts") or {}
        if contenido.get("type") == "CAMPANA" and str(hechos.get("codigo") or "").lower() == codigo.lower():
            return hechos
    return None


def campana_por_id(publicaciones: list[dict], campana_id) -> dict | None:
    for p in publicaciones or []:
        contenido = p.get("contenido") or {}
        hechos = contenido.get("facts") or {}
        # La variante publica los mismos hechos con su propio código: por campaña manda la publicación madre.
        if (
            contenido.get("type") == "CAMPANA"
            and not hechos.get("variante_id")
            and str(hechos.get("campana_id")) == str(campana_id)
        ):
            return hechos
    return None


# --- La elección ------------------------------------------------------------------------------------------
@dataclass
class Eleccion:
    """`tipo`: ENLACE (hay enlace), CIUDAD (hay que preguntar la ciudad), GRUPO (hay que preguntar
    cuál) o NADA."""

    tipo: str
    enlace: str = ""
    nombre: str = ""
    grupo_ref: str = ""  # id del grupo del CRM, o «general»
    motivo: str = ""  # CIUDAD · FUERA_DEL_PERU · CAMPANA · EVENTO · GENERAL
    campana_id: str | None = None
    opciones: list = field(default_factory=list)  # CIUDAD: zonas; GRUPO: (grupo_campaña, grupo_ciudad)
    ciudad: str = ""
    evento: str = ""

    def efecto(self, eleccion_campana: bool = False) -> dict | None:
        """Lo que se anota en la base al confirmarse el turno: el envío (y, si la persona eligió para
        la campaña, la
        elección). Un turno que se descarta no deja nada anotado."""
        if self.tipo != "ENLACE":
            return None
        efecto = {
            "envio": {
                "grupo_ref": self.grupo_ref,
                "enlace": self.enlace,
                "motivo": self.motivo,
                "campana_id": self.campana_id,
            }
        }
        if eleccion_campana and self.campana_id:
            efecto["eleccion"] = {"campana_id": self.campana_id, "grupo_ref": self.grupo_ref}
        return efecto


class SelectorTurno:
    """Todo lo que hace falta para elegir el grupo de una persona en este turno (solo datos ya leídos)."""

    def __init__(
        self,
        catalogo: list[Grupo],
        general: str = "",
        campana_id: str | None = None,
        hechos_campana: dict | None = None,
        ciudad_conocida: str | None = None,
        enviados: frozenset = frozenset(),
        eleccion_campana: str | None = None,
    ):
        self.catalogo = catalogo
        self.general = general or ""
        self.campana_id = str(campana_id) if campana_id else None
        self.hechos_campana = hechos_campana or {}
        self.ciudad_conocida = ciudad_conocida or None
        self.enviados = enviados
        self.eleccion_campana = eleccion_campana

    # -- piezas
    def por_id(self, grupo_id: str | None) -> Grupo | None:
        return next((g for g in self.catalogo if g.id == str(grupo_id)), None)

    @property
    def grupo_campana(self) -> Grupo | None:
        """El grupo efectivo que el CRM le puso a la campaña (el suyo o el del evento), si está en el
        catálogo."""
        return self.por_id(self.hechos_campana.get("grupo_whatsapp_id"))

    @property
    def campana_sin_grupo(self) -> bool:
        """Llegó por una campaña publicada que no tiene grupo (ni propio ni del evento): no se le da ninguno,
        ni el de su ciudad ni el general. El equipo decide qué grupo ve cada campaña."""
        return bool(
            self.campana_id and self.hechos_campana and not self.hechos_campana.get("grupo_whatsapp_id")
        )

    @property
    def origen_campana(self) -> str:
        return "EVENTO" if self.hechos_campana.get("grupo_origen") == "EVENTO" else "CAMPANA"

    def de_ciudad(self, ciudad: str | None) -> tuple[Grupo | None, bool]:
        """(grupo que la cubre, vive fuera del Perú). Un país distinto de Perú sin grupo propio da
        (None, True)."""
        norm = normalizar(ciudad)
        if not norm:
            return None, False
        for g in self.catalogo:
            if not g.fuera and norm in g.ciudades:
                return g, False
        fuera = next((g for g in self.catalogo if g.fuera), None)
        if es_pais_fuera(norm) or (fuera is not None and norm in fuera.ciudades):
            return fuera, True
        return None, False

    def depende_de_la_ciudad(self) -> bool:
        return any(g.fuera or g.ciudades for g in self.catalogo)

    def zonas(self) -> list[Grupo]:
        return [g for g in self.catalogo if not g.fuera and g.ciudades]

    def _enlace(self, g: Grupo, motivo: str) -> Eleccion:
        return Eleccion("ENLACE", g.enlace, g.nombre, g.id, motivo, self.campana_id)

    def _respaldo(self) -> Eleccion:
        if self.campana_sin_grupo:
            return Eleccion("NADA", campana_id=self.campana_id)
        g = self.grupo_campana
        if g:
            return self._enlace(g, self.origen_campana)
        if self.general:
            return Eleccion("ENLACE", self.general, "", "general", "GENERAL", self.campana_id)
        return Eleccion("NADA", campana_id=self.campana_id)

    def elegir(self, ciudad: str | None = None, *, sin_conflicto: bool = False) -> Eleccion:
        """El grupo que le toca. `ciudad`: la que acaba de decir (si no, la recordada).
        `sin_conflicto`: no preguntar
        cuál quiere (acaba de mudarse, o el camino no tiene campaña)."""
        if self.campana_sin_grupo:
            return Eleccion("NADA", campana_id=self.campana_id)
        ciudad = ciudad or self.ciudad_conocida
        if not ciudad:
            if self.depende_de_la_ciudad():
                return Eleccion("CIUDAD", campana_id=self.campana_id, opciones=self.zonas())
            return self._respaldo()
        g_ciudad, fuera = self.de_ciudad(ciudad)
        if g_ciudad is None:
            return self._respaldo()
        zona = self.grupo_campana
        if zona and zona.id != g_ciudad.id and not sin_conflicto and self.campana_id:
            elegido = self.por_id(self.eleccion_campana)
            if elegido and elegido.id in (zona.id, g_ciudad.id):
                return self._enlace(elegido, "CAMPANA" if elegido.id == zona.id else _motivo_ciudad(fuera))
            return Eleccion(
                "GRUPO",
                campana_id=self.campana_id,
                opciones=[zona, g_ciudad],
                ciudad=ciudad,
                evento=self.hechos_campana.get("ciudad") or zona.nombre,
            )
        return self._enlace(g_ciudad, _motivo_ciudad(fuera))

    def enlace_para_marcador(self) -> str:
        """El enlace para el marcador `{{grupo}}` de un texto aprobado: nunca pregunta, nunca anota."""
        e = self.elegir(sin_conflicto=True) if self.ciudad_conocida else self._respaldo()
        return e.enlace if e.tipo == "ENLACE" else ""

    def ya_enviado(self, eleccion: Eleccion) -> bool:
        return eleccion.tipo == "ENLACE" and eleccion.enlace in self.enviados


def _motivo_ciudad(fuera: bool) -> str:
    return "FUERA_DEL_PERU" if fuera else "CIUDAD"


class SelectorFijo:
    """Un solo enlace, el general (camino sin catálogo: pruebas antiguas o un CRM que aún no publica
    grupos)."""

    def __init__(self, enlace: str):
        self.enlace = enlace or ""
        self.catalogo: list[Grupo] = []
        self.ciudad_conocida = None

    def elegir(self, ciudad: str | None = None, *, sin_conflicto: bool = False) -> Eleccion:
        if self.enlace:
            return Eleccion("ENLACE", self.enlace, "", "general", "GENERAL")
        return Eleccion("NADA")

    def enlace_para_marcador(self) -> str:
        return self.enlace

    def ya_enviado(self, eleccion: Eleccion) -> bool:
        return False


# --- Mensajes -----------------------------------------------------------------------------------------------
class PropuestaGrupo(Propuesta):
    """Botones de grupos construidos por código; nunca por el modelo."""

    contenido: ContenidoInteractivo


def opcion_elegida(contenido: dict) -> str:
    interactivo = (contenido or {}).get("interactive", {})
    return (interactivo.get("button_reply") or interactivo.get("list_reply") or {}).get("id", "")


def _titulo(texto: str, maximo: int) -> str:
    texto = " ".join(texto.split())
    return texto if len(texto) <= maximo else texto[: maximo - 1] + "…"


def _con_opciones(cuerpo: str, opciones: list[tuple[str, str, str]], motivo: str, **extra) -> Propuesta:
    """Botones si caben (hasta 3, título de 20); si no, una lista de hasta 10 con descripción."""
    if len(opciones) <= 3 and all(len(t) <= 20 for _, t, _ in opciones):
        contenido = ContenidoInteractivo(
            type="interactive", body=cuerpo, buttons=[{"id": i, "title": t} for i, t, _ in opciones]
        )
    else:
        filas = []
        for i, t, d in opciones[:10]:
            fila = {"id": i, "title": _titulo(t, 24)}
            if d:
                fila["description"] = _titulo(d, 72)
            filas.append(fila)
        contenido = ContenidoInteractivo(type="interactive", body=cuerpo, button_text=BOTON_LISTA, rows=filas)
    return PropuestaGrupo(respuesta=cuerpo, contenido=contenido, motivo=motivo, **extra)


def pregunta_ciudad(eleccion: Eleccion, semilla: str = "") -> Propuesta:
    """«¿De qué ciudad eres?» con un botón por zona con grupo, «Otra ciudad» y «Fuera del Perú»."""
    zonas = eleccion.opciones[:8]
    opciones = [(ID_CIUDAD + g.id, g.nombre, "") for g in zonas]
    opciones.append((ID_CIUDAD + "otra", BOTON_OTRA, ""))
    opciones.append((ID_CIUDAD + "fuera", BOTON_FUERA, ""))
    return _con_opciones(_redaccion(PIDE_CIUDAD_VARIANTES, semilla), opciones, "grupo_pregunta_ciudad")


def _redaccion(textos: tuple[str, ...], semilla: str, **hechos: str) -> str:
    """La redacción de esta persona; sin semilla, la primera (la de siempre)."""
    return redactar(list(textos), semilla, **hechos) if semilla else textos[0].format(**hechos)


def pregunta_grupo(eleccion: Eleccion, semilla: str = "") -> Propuesta:
    """«¿Qué grupo te paso?»: el de donde es el evento y el de su ciudad."""
    zona, suyo = eleccion.opciones
    cuerpo = _redaccion(PIDE_GRUPO_VARIANTES, semilla, ciudad=eleccion.ciudad, evento=eleccion.evento)
    campana = eleccion.campana_id
    return _con_opciones(
        cuerpo,
        [
            (
                f"{ID_ELEGIR}{campana}:{zona.id}",
                f"{zona.nombre} (el evento)",
                f"{zona.nombre}, donde es el evento",
            ),
            (f"{ID_ELEGIR}{campana}:{suyo.id}", f"{suyo.nombre} (tu ciudad)", f"{suyo.nombre}, tu ciudad"),
        ],
        "grupo_pregunta_grupo",
    )


def texto_enlace(eleccion: Eleccion, semilla: str = "") -> str:
    if eleccion.nombre:
        return _redaccion(ENLACES, semilla, nombre=eleccion.nombre, enlace=eleccion.enlace)
    return _redaccion(ENLACES_GENERAL, semilla, enlace=eleccion.enlace)


def propuesta_de(
    eleccion: Eleccion,
    *,
    prefijo: str = "",
    datos: list | None = None,
    elegido: bool = False,
    motivo: str = "grupo_enlace",
    semilla: str = "",
) -> Propuesta:
    """La respuesta para una elección: el enlace, la pregunta que falta o «el equipo te lo comparte»."""
    if eleccion.tipo == "CIUDAD":
        return pregunta_ciudad(eleccion, semilla)
    if eleccion.tipo == "GRUPO":
        pregunta = pregunta_grupo(eleccion, semilla)
        if datos:  # la ciudad que acaba de decir se guarda aunque todavía falte elegir el grupo
            pregunta.datos = datos
        return pregunta
    if eleccion.tipo == "NADA":
        return Propuesta(respuesta=prefijo + SIN_GRUPO, datos=datos or [], motivo="grupo_sin_enlace")
    return Propuesta(
        respuesta=prefijo + texto_enlace(eleccion, semilla),
        datos=datos or [],
        motivo=motivo,
        efecto_grupo=eleccion.efecto(eleccion_campana=elegido),
    )


def _semilla(turno: dict) -> str:
    """La semilla de la persona: la misma redacción cada vez que se le escribe en este número."""
    return f"{turno['ambito']}:{turno['interlocutor']}"


def ya_lo_tiene(eleccion: Eleccion) -> Propuesta:
    return Propuesta(
        respuesta=YA_LO_TIENE.format(nombre=eleccion.nombre or "WhatsApp de RENASER"),
        motivo="grupo_ya_enviado",
    )


# --- Lectura de la ciudad -------------------------------------------------------------------------
def ciudad_de_texto(texto: str) -> str | None:
    """La ciudad o el país que escribió la persona: «Cusco», «soy de Chile», «vivo en Lima»."""
    if "?" in (texto or "") or "¿" in (texto or ""):
        return None  # una pregunta no es el nombre de una ciudad
    valor = PREFIJO_CIUDAD.sub("", (texto or "").strip()).strip(" .!¡")
    if not valor or len(valor) > 60 or not CIUDAD_VALIDA.fullmatch(valor):
        return None
    if any(p in NO_CIUDAD for p in normalizar(valor).split()):
        return None
    return valor


def ciudad_de_mudanza(texto: str) -> str | None:
    m = MUDO.search((texto or "").strip())
    if not m:
        return None
    valor = m.group("ciudad").strip(" .!,")
    return valor if ciudad_de_texto(valor) else None


# --- El servicio (lee la base) --------------------------------------------------------------------
class Grupos:
    MODELO = MODELO

    def __init__(self, almacen):
        self.almacen = almacen

    # ---- lectura
    def selector(self, turno: dict, campana_id=None) -> SelectorTurno:
        """Lee lo que la persona ya dijo (su ciudad), lo que ya se le mandó y su campaña, y arma la
        elección."""
        ambito, interlocutor = turno["ambito"], turno["interlocutor"]
        publicaciones = turno["publicaciones"]
        with self.almacen.conexion() as conn:
            ciudad = conn.execute(
                """SELECT o.valor FROM observacion o JOIN conversacion c ON c.id=o.conversacion_id
                JOIN identidad_canal i ON i.id=c.identidad_id
                WHERE o.ambito=%s AND i.interlocutor=%s AND o.campo='ciudad'
                ORDER BY o.created_at DESC, o.id DESC LIMIT 1""",
                (ambito, interlocutor),
            ).fetchone()
            enviados = conn.execute(
                "SELECT DISTINCT enlace FROM grupo_whatsapp_envio WHERE ambito=%s AND interlocutor=%s",
                (ambito, interlocutor),
            ).fetchall()
            hechos = None
            if campana_id is None:
                fila = conn.execute(
                    """SELECT a.codigo FROM atribucion_campana a WHERE a.conversacion_id=%s
                    ORDER BY a.created_at DESC LIMIT 1""",
                    (turno["id"],),
                ).fetchone()
                hechos = campana_de_codigo(publicaciones, fila["codigo"] if fila else None)
                campana_id = (hechos or {}).get("campana_id")
            else:
                hechos = campana_por_id(publicaciones, campana_id)
            eleccion = None
            if campana_id:
                fila = conn.execute(
                    "SELECT grupo_ref FROM grupo_whatsapp_eleccion "
                    "WHERE ambito=%s AND interlocutor=%s AND campana_id=%s",
                    (ambito, interlocutor, UUID(str(campana_id))),
                ).fetchone()
                eleccion = fila["grupo_ref"] if fila else None
        return SelectorTurno(
            catalogo_de(publicaciones),
            self.almacen.settings.grupo_whatsapp_url or "",
            campana_id,
            hechos,
            ciudad["valor"] if ciudad else None,
            frozenset(f["enlace"] for f in enviados),
            eleccion,
        )

    def _campana_nueva(self, turno: dict) -> str | None:
        """El código de campaña que llegó en los mensajes de este turno, si lo hay."""
        ids = [m["id"] for m in turno["entradas"]]
        with self.almacen.conexion() as conn:
            fila = conn.execute(
                "SELECT codigo FROM atribucion_campana WHERE mensaje_id=ANY(%s) "
                "ORDER BY created_at DESC LIMIT 1",
                (ids,),
            ).fetchone()
        return fila["codigo"] if fila else None

    # ---- turnos
    def responder(self, turno: dict) -> Propuesta | None:
        """La persona contesta la pregunta de ciudad o de «¿qué grupo te paso?». Va antes de los
        recorridos."""
        entradas = turno["entradas"]
        if not entradas:
            return None
        salientes = [m for m in turno["historial"] if m["direccion"] == "SALIENTE"]
        ultimo = (salientes[-1]["texto"] or "") if salientes else ""
        en_ciudad = ultimo.endswith(PREGUNTAS)
        en_grupo = ultimo.endswith(MARCA_PIDE_GRUPO)
        if not (en_ciudad or en_grupo):
            return None
        entrada = entradas[-1]
        boton = opcion_elegida(entrada.get("contenido") or {})
        selector = self.selector(turno)
        semilla = _semilla(turno)
        if en_grupo:
            return self._respuesta_grupo(selector, entrada, boton, semilla)
        return self._respuesta_ciudad(selector, entrada, boton, ultimo, semilla)

    def _respuesta_ciudad(
        self, selector: SelectorTurno, entrada: dict, boton: str, ultimo: str, semilla: str = ""
    ) -> Propuesta | None:
        texto = (entrada["texto"] or "").strip()
        if boton.startswith(ID_CIUDAD):
            clave = boton[len(ID_CIUDAD) :]
            if clave == "otra":
                return Propuesta(respuesta=PIDE_CIUDAD_ESCRIBE, motivo="grupo_pide_ciudad_escrita")
            if clave == "fuera":
                ciudad = FUERA_DEL_PERU
            else:
                g = selector.por_id(clave)
                if g is None:
                    return None
                ciudad = g.nombre
        elif entrada["tipo"] == "text" and texto:
            ciudad = ciudad_de_texto(texto)
            if ciudad is None:
                if ultimo.endswith(PIDE_CIUDAD_OTRA_VEZ):
                    return None
                return Propuesta(respuesta=PIDE_CIUDAD_OTRA_VEZ, motivo="grupo_repite_ciudad")
        else:
            return None
        eleccion = selector.elegir(ciudad)
        dato = DatoCaptado(campo="ciudad", valor=ciudad, evidencia=entrada["texto"] or ciudad)
        return propuesta_de(eleccion, datos=[dato], motivo="grupo_enlace_por_ciudad", semilla=semilla)

    def _respuesta_grupo(
        self, selector: SelectorTurno, entrada: dict, boton: str, semilla: str = ""
    ) -> Propuesta | None:
        if not boton.startswith(ID_ELEGIR):
            return None
        partes = boton[len(ID_ELEGIR) :].split(":")
        if len(partes) != 2:
            return None
        campana_id, grupo_id = partes
        g = selector.por_id(grupo_id)
        if g is None:
            return None
        zona = selector.grupo_campana
        motivo = "CAMPANA" if zona and zona.id == g.id else "CIUDAD"
        eleccion = Eleccion("ENLACE", g.enlace, g.nombre, g.id, motivo, campana_id)
        return propuesta_de(eleccion, elegido=True, motivo="grupo_enlace_elegido", semilla=semilla)

    def atender(self, turno: dict) -> Propuesta | None:
        """Mudanza, «quiero unirme al grupo», «reenvíame el enlace» y la bienvenida de una campaña con
        grupo."""
        textos = [e for e in turno["entradas"] if e["tipo"] == "text" and (e["texto"] or "").strip()]
        if not textos:
            return None
        entrada = textos[-1]
        texto = entrada["texto"].strip()
        # Si va en medio de la captación (nombre o ciudad), ese recorrido sigue.
        if self._en_captacion(turno):
            return None

        nueva = ciudad_de_mudanza(texto)
        if nueva:
            selector = self.selector(turno)
            if normalizar(nueva) != normalizar(selector.ciudad_conocida):
                eleccion = selector.elegir(nueva, sin_conflicto=True)
                dato = DatoCaptado(campo="ciudad", valor=nueva, evidencia=entrada["texto"])
                if selector.ya_enviado(eleccion):
                    p = ya_lo_tiene(eleccion)
                    return Propuesta(
                        respuesta=MUDANZA.format(ciudad=nueva) + p.respuesta,
                        datos=[dato],
                        motivo="grupo_mudanza",
                    )
                return propuesta_de(
                    eleccion,
                    prefijo=MUDANZA.format(ciudad=nueva),
                    datos=[dato],
                    motivo="grupo_mudanza",
                    semilla=_semilla(turno),
                )

        pide = PIDE_GRUPO_TEXTO.search(texto) and (QUIERE_UNIRSE.search(texto) or REENVIO.search(texto))
        reenvio = REENVIAR_ENLACE.search(texto)
        if pide or reenvio:
            selector = self.selector(turno)
            if not pide and not selector.enviados:
                return None  # «el enlace» de otra cosa (pago, entrada): no es de los grupos
            eleccion = selector.elegir()
            if (
                eleccion.tipo == "ENLACE"
                and selector.ya_enviado(eleccion)
                and not (REENVIO.search(texto) or reenvio)
            ):
                return ya_lo_tiene(eleccion)
            return propuesta_de(eleccion, motivo="grupo_enlace_pedido", semilla=_semilla(turno))

        return self._bienvenida(turno, texto)

    def _bienvenida(self, turno: dict, texto: str) -> Propuesta | None:
        """Entra con el enlace de una campaña con grupo propio y solo saluda o pide información."""
        codigo = self._campana_nueva(turno)
        if not codigo:
            return None
        limpio = re.sub(r"\(c:[^)]*\)", "", texto).strip()
        if not SALUDO_O_INFO.match(limpio) or SIN_INSCRIPCION.search(limpio):
            return None
        selector = self.selector(turno)
        if selector.grupo_campana is None or not selector.campana_id:
            return None
        eleccion = selector.elegir()
        if eleccion.tipo == "ENLACE" and selector.ya_enviado(eleccion):
            return None  # ya lo tiene: la bienvenida no se repite
        return propuesta_de(eleccion, motivo="grupo_bienvenida_campana", semilla=_semilla(turno))

    @staticmethod
    def _en_captacion(turno: dict) -> bool:
        from renaser_conversacion.dominio import captacion  # tardío: captacion importa este módulo

        salientes = [m for m in turno["historial"] if m["direccion"] == "SALIENTE"]
        ultimo = (salientes[-1]["texto"] or "") if salientes else ""
        return ultimo.endswith(
            (
                captacion.PIDE_NOMBRE,
                captacion.PIDE_NOMBRE_OTRA_VEZ,
                captacion.PIDE_CIUDAD,
                captacion.PIDE_CIUDAD_OTRA_VEZ,
            )
        )


class SelectorPerezoso:
    """El selector de este turno, que se lee de la base solo si alguien lo usa (la mayoría de los
    turnos no)."""

    def __init__(self, grupos: Grupos, turno: dict, campana_id=None):
        self._grupos, self._turno, self._campana_id = grupos, turno, campana_id
        self._real: SelectorTurno | None = None

    @property
    def real(self) -> SelectorTurno:
        if self._real is None:
            self._real = self._grupos.selector(self._turno, self._campana_id)
        return self._real

    @property
    def catalogo(self):
        return self.real.catalogo

    @property
    def ciudad_conocida(self):
        return self.real.ciudad_conocida

    def elegir(self, ciudad: str | None = None, *, sin_conflicto: bool = False) -> Eleccion:
        return self.real.elegir(ciudad, sin_conflicto=sin_conflicto)

    def enlace_para_marcador(self) -> str:
        return self.real.enlace_para_marcador()

    def ya_enviado(self, eleccion: Eleccion) -> bool:
        return self.real.ya_enviado(eleccion)
