"""Textos y estructuras de lo que el bot dice por un ofrecimiento de la landing (spec 026). Puro y fijo:
la IA no redacta nada de esto."""

from renaser_conversacion.dominio.contratos import Boton, ContenidoInteractivo, Fila
from renaser_conversacion.dominio.interes import EVENTO, NO, SI

BOTON_SI, BOTON_SI_DIA, BOTON_NO = "Sí, inscribirme", "Sí, terminar", "Ahora no"
RESPUESTA_NO = "¡Entendido{nombre}! 🙌 Si cambias de idea, aquí estamos."
ELEGIR = "{saludo} ¿Cuál te interesa? Elige y te ayudo a inscribirte."
SALUDO = "¡Genial{nombre}! 🎉"
BOTON_LISTA = "Ver eventos"
GRATIS = "Gratis"


def recortar(texto: str, maximo: int) -> str:
    texto = " ".join(texto.split())
    return texto if len(texto) <= maximo else texto[: maximo - 1] + "…"


def _con_nombre(nombre: str) -> str:
    """«, Ana» para pegarlo tras la exclamación; vacío si no hay nombre."""
    return f", {nombre}" if nombre.strip() else ""


def saludo(nombre: str) -> str:
    return SALUDO.format(nombre=_con_nombre(nombre))


def respuesta_no(nombre: str) -> str:
    return RESPUESTA_NO.format(nombre=_con_nombre(nombre))


def botones(oferta_id, unico_dia: bool) -> list[Boton]:
    return [
        Boton(id=f"{SI}:{oferta_id}", title=BOTON_SI_DIA if unico_dia else BOTON_SI),
        Boton(id=f"{NO}:{oferta_id}", title=BOTON_NO),
    ]


def precio_o_gratis(evento: dict) -> str:
    return evento.get("precio") or GRATIS


def descripcion(evento: dict) -> str:
    """«sáb 15/11 18:00 · S/ 30.00» o «… · Gratis»; hasta 72 caracteres."""
    partes = [p for p in (evento.get("dia"), precio_o_gratis(evento)) if p]
    return recortar(" · ".join(partes), 72)


def lista(oferta_id, eventos: list[dict], nombre: str) -> ContenidoInteractivo:
    """La lista de eventos ofrecidos: hasta 10 filas, título de 24 y descripción de 72 con día y precio."""
    cuerpo = ELEGIR.format(saludo=saludo(nombre))
    filas = [
        Fila(
            id=f"{EVENTO}:{oferta_id}:{n}",
            title=recortar(e["nombre"], 24),
            description=descripcion(e),
        )
        for n, e in enumerate(eventos[:10])
    ]
    return ContenidoInteractivo(type="interactive", body=cuerpo, button_text=BOTON_LISTA, rows=filas)


def con_saludo(respuesta: str, cuerpo: str | None, saludo_: str) -> tuple[str, str | None]:
    """El saludo por delante de la respuesta (y del cuerpo interactivo, si cabe en los 1024 de WhatsApp)."""
    nuevo = f"{saludo_} {respuesta}"
    if cuerpo is not None and len(saludo_) + 1 + len(cuerpo) <= 1024:
        cuerpo = f"{saludo_} {cuerpo}"
    return nuevo, cuerpo
