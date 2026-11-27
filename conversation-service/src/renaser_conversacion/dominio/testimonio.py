"""La máquina del testimonio: resumen, permiso y video (spec 044, G6 y G7, D-06). Pura.

Recibe el estado del pedido y lo que llegó, y devuelve qué sigue: el estado nuevo, las acciones que ejecuta el
adaptador (guardar, otorgar, subir, revocar) y el permiso. **La IA no decide el permiso**: su propuesta solo
sirve para pedirlo; otorgarlo es de la persona, con el botón o una frase de la tabla de `permiso_testimonio`.
Revocar vale desde cualquier estado y es definitivo.
"""

import re
from dataclasses import dataclass

from renaser_conversacion.dominio.contratos import ContenidoInteractivo
from renaser_conversacion.dominio.grupos import normalizar
from renaser_conversacion.dominio.permiso_testimonio import (
    ANONIMO,
    CON_NOMBRE,
    DUDOSO,
    ID_ANONIMO,
    ID_CON_NOMBRE,
    ID_SIN_PERMISO,
    SIN_PERMISO,
    reconocer,
)
from renaser_conversacion.dominio.variantes import redactar

RESUMEN_PEDIDO, RESUMEN_RECIBIDO, PERMISO_PEDIDO = "RESUMEN_PEDIDO", "RESUMEN_RECIBIDO", "PERMISO_PEDIDO"
VIDEO_PEDIDO, VIDEO_RECIBIDO = "VIDEO_PEDIDO", "VIDEO_RECIBIDO"
REVOCADO = "REVOCADO"  # `SIN_PERMISO` es a la vez el estado final y el permiso negado: el mismo valor

GUARDAR_RESUMEN, PEDIR_PERMISO, OTORGAR_PERMISO = "GUARDAR_RESUMEN", "PEDIR_PERMISO", "OTORGAR_PERMISO"
PEDIR_VIDEO, REPREGUNTAR, REGISTRAR_NEGATIVA = "PEDIR_VIDEO", "REPREGUNTAR", "REGISTRAR_NEGATIVA"
SUBIR_VIDEO, REVOCAR, AGRADECER = "SUBIR_VIDEO", "REVOCAR", "AGRADECER"

PROPONER_TESTIMONIO = (
    "proponer_testimonio"  # la herramienta del agente (lista cerrada del servicio y del bot)
)
ID_REVOCAR = "permiso:revocar"
PREGUNTAS_VIDEO = (
    "¿Cómo estabas antes del taller?",
    "¿Qué cambió después?",
    "¿Qué le dirías a alguien que duda en venir?",
)
_REVOCA = re.compile(
    r"\b(?:revoco|retiro mi (?:permiso|testimonio|video)|borren|eliminen|quiten|"
    r"ya no quiero que (?:usen|publiquen)|no usen mi (?:testimonio|video))\b"
)

TEXTOS = {
    "GRACIAS_RESUMEN": (
        "¡Gracias por contármelo! 🙌 Lo que cuentas me alegra mucho.",
        "Muchas gracias por compartirlo 🙏. Me alegra saber cómo te fue.",
    ),
    "VIDEO_RECIBIDO": (
        "¡Recibimos tu video! 🙌 Muchas gracias por animarte a compartirlo.",
        "¡Listo, ya tenemos tu video! 😊 Gracias por tu tiempo.",
    ),
    "VIDEO_GRANDE": (
        "Tu video pesa más de 16 MB y no pudimos recibirlo. ¿Puedes enviarlo más corto o con menos calidad?",
        "El video es muy pesado (el máximo es 16 MB). ¿Lo puedes recortar y enviarlo otra vez?",
    ),
    "VIDEO_FORMATO": (
        "No pudimos leer ese video. ¿Puedes enviarlo en formato MP4, por favor?",
        "Ese video no se pudo abrir. ¿Me lo mandas en MP4?",
    ),
    "VIDEO_NO_SALIO": (
        "No pude guardar tu video ahora. ¿Lo envías otra vez en un ratito, por favor?",
        "Tuve un problema para guardar tu video. ¿Me lo reenvías en unos minutos?",
    ),
    "PEDIR_PERMISO": (
        "Qué bonito lo que cuentas 🙌. ¿Nos permites usar tu testimonio para animar a otras personas? "
        "Tú eliges cómo.",
        "Gracias por contarlo 🙌. ¿Podemos compartir tu testimonio para inspirar a otras personas? "
        "Elige cómo prefieres.",
    ),
    "REPREGUNTAR": (
        "Para estar seguros, elige una opción: ¿puedo usar tu testimonio con tu nombre, "
        "sin nombre o prefieres que no?",
        "Quiero asegurarme de hacerlo bien. ¿Con tu nombre, sin nombre o prefieres que no lo usemos?",
    ),
    "PEDIR_VIDEO": (
        "¡Gracias por darnos tu permiso! 🙌 Si te animas, envíanos un video corto (hasta 1 minuto) "
        "contándonos: {preguntas}",
        "¡Mil gracias! 😊 Si quieres, grábanos un video corto (hasta 1 minuto) respondiendo: {preguntas}",
    ),
    "AGRADECER_SIN_PERMISO": (
        "Gracias por avisarme, no usaremos tu testimonio. Lo que contaste nos ayuda igual 🙏.",
        "Está bien, no lo usaremos. Gracias por compartir tu experiencia con nosotros 🙏.",
    ),
    "AGRADECER_REVOCACION": (
        "Listo, retiramos tu testimonio y borraremos tu video en los próximos días. "
        "Gracias por habernos confiado tu historia 🙏.",
        "Entendido: ya no usaremos tu testimonio y tu video se borrará en los próximos días. Gracias 🙏.",
    ),
}


@dataclass(frozen=True)
class Entrada:
    tipo: str  # TEXTO, AUDIO, BOTON, VIDEO o PROPUESTA
    texto: str = ""
    boton: str | None = None

    @classmethod
    def de_texto(cls, texto: str) -> "Entrada":
        return cls("TEXTO", texto=texto)

    @classmethod
    def de_audio(cls, transcripcion: str = "") -> "Entrada":
        return cls("AUDIO", texto=transcripcion)

    @classmethod
    def de_boton(cls, id_: str) -> "Entrada":
        return cls("BOTON", boton=id_)

    @classmethod
    def de_video(cls) -> "Entrada":
        return cls("VIDEO")

    @classmethod
    def del_agente(cls) -> "Entrada":
        return cls("PROPUESTA")


@dataclass(frozen=True)
class Orden:
    estado: str
    acciones: tuple[str, ...] = ()
    permiso: str | None = None


def _revoca(entrada: Entrada) -> bool:
    return entrada.boton == ID_REVOCAR or (
        entrada.tipo in ("TEXTO", "AUDIO") and bool(_REVOCA.search(normalizar(entrada.texto)))
    )


def siguiente(estado: str, entrada: Entrada, *, pedir: bool, tiene_resumen: bool) -> Orden:
    """Qué sigue. `pedir`: la marca pide testimonios; `tiene_resumen`: ya hay un resumen guardado."""
    if estado == REVOCADO:
        return Orden(REVOCADO)
    if _revoca(entrada):
        return Orden(REVOCADO, (REVOCAR, AGRADECER))
    if estado == RESUMEN_PEDIDO:
        if entrada.tipo in ("TEXTO", "AUDIO") and entrada.texto.strip():
            return Orden(RESUMEN_RECIBIDO, (GUARDAR_RESUMEN,))
    elif estado == RESUMEN_RECIBIDO:
        if entrada.tipo == "PROPUESTA" and pedir and tiene_resumen:
            return Orden(PERMISO_PEDIDO, (PEDIR_PERMISO,))
    elif estado == PERMISO_PEDIDO:
        return _responder_al_permiso(entrada)
    elif estado == VIDEO_PEDIDO and entrada.tipo == "VIDEO":
        return Orden(VIDEO_RECIBIDO, (SUBIR_VIDEO,))
    return Orden(estado)


def _responder_al_permiso(entrada: Entrada) -> Orden:
    if entrada.tipo not in ("TEXTO", "BOTON"):
        return Orden(PERMISO_PEDIDO)
    permiso = reconocer(entrada.texto, entrada.boton)
    if permiso in (CON_NOMBRE, ANONIMO):
        return Orden(VIDEO_PEDIDO, (OTORGAR_PERMISO, PEDIR_VIDEO), permiso)
    if permiso == SIN_PERMISO:
        return Orden(SIN_PERMISO, (REGISTRAR_NEGATIVA, AGRADECER), SIN_PERMISO)
    assert permiso == DUDOSO
    return Orden(PERMISO_PEDIDO, (REPREGUNTAR,))


def texto_de(clave: str, semilla: str, **hechos: str) -> str:
    """La redacción de esta persona (estable) de un texto fijo del diálogo."""
    return redactar(list(TEXTOS[clave]), semilla, **hechos)


def preguntas_del_video() -> str:
    return " ".join(f"{i}) {p}" for i, p in enumerate(PREGUNTAS_VIDEO, 1))


def contenido_de_permiso(semilla: str, repregunta: bool = False) -> ContenidoInteractivo:
    """La pregunta del permiso con tres botones: con nombre, anónimo y no."""
    cuerpo = texto_de("REPREGUNTAR" if repregunta else "PEDIR_PERMISO", semilla)
    return ContenidoInteractivo(
        type="interactive",
        body=cuerpo,
        buttons=[
            {"id": ID_CON_NOMBRE, "title": "Sí, con mi nombre"},
            {"id": ID_ANONIMO, "title": "Sí, anónimo"},
            {"id": ID_SIN_PERMISO, "title": "No, gracias"},
        ],
    )
