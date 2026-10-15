"""Disparadores de reglas (Strategy, spec 014 FR-011). Añadir uno = una clase + `registrar`.

Un disparador responde una sola pregunta: «¿este evento, con estos parámetros, es de los míos?». No decide si
se envía, ni a quién, ni cuántas veces: eso es del motor (guardas) y de las acciones.
"""

from typing import Any, ClassVar, Protocol, runtime_checkable

from renaser_conversacion.portero.dominio.normalizacion import MODOS, coincidencia, normalizar
from renaser_conversacion.portero.dominio.tipos import Evaluacion, EventoRegla, Regla, TipoEvento

PALABRAS_DERIVACION = ("asesor", "asesora", "humano", "persona real", "hablar con alguien")
MAX_PALABRAS = 50


@runtime_checkable
class Disparador(Protocol):
    nombre: str
    eventos: frozenset[TipoEvento]

    def valida(self, parametros: dict[str, Any]) -> list[str]:
        """Errores en palabras llanas; lista vacía = parámetros correctos."""
        ...

    def evalua(self, evento: EventoRegla, regla: Regla) -> Evaluacion: ...


_REGISTRO: dict[str, Disparador] = {}


def registrar(d: Disparador) -> Disparador:
    if d.nombre in _REGISTRO and type(_REGISTRO[d.nombre]) is not type(d):
        raise ValueError(f"Ya hay un disparador llamado {d.nombre}")
    _REGISTRO[d.nombre] = d
    return d


def obtener(nombre: str) -> Disparador:
    try:
        return _REGISTRO[nombre]
    except KeyError:
        raise KeyError(f"Disparador desconocido: {nombre}") from None


def nombres() -> list[str]:
    return sorted(_REGISTRO)


def _errores_palabras(p: dict[str, Any], obligatorias: bool = True) -> list[str]:
    errores: list[str] = []
    palabras = p.get("palabras")
    if palabras is None:
        palabras = []
    if not isinstance(palabras, list) or not all(isinstance(x, str) for x in palabras):
        return ["Las palabras deben ser una lista de textos"]
    limpias = [x for x in palabras if normalizar(x)]
    if obligatorias and not limpias:
        errores.append("Falta al menos una palabra clave")
    if len(palabras) > MAX_PALABRAS:
        errores.append(f"Demasiadas palabras (máximo {MAX_PALABRAS})")
    if len(limpias) != len(palabras):
        errores.append("Hay una palabra vacía o solo con signos")
    if p.get("modo", "PALABRA_EXACTA") not in MODOS:
        errores.append("El modo debe ser PALABRA_EXACTA, CONTIENE o FRASE")
    excluir = p.get("excluir", [])
    if not isinstance(excluir, list) or not all(isinstance(x, str) for x in excluir):
        errores.append("Las exclusiones deben ser una lista de textos")
    return errores


def _por_palabras(evento: EventoRegla, regla: Regla, palabras: list[str], etiqueta: str) -> Evaluacion:
    p = regla.parametros
    r = coincidencia(evento.texto, palabras, p.get("modo", "PALABRA_EXACTA"), p.get("excluir"))
    if r.coincide:
        return Evaluacion(True, f"Coincidió la palabra «{r.palabra}»", {"palabra": r.palabra})
    if r.excluida_por:
        return Evaluacion(
            False,
            f"Tenía «{r.palabra}» pero también «{r.excluida_por}», que la regla excluye",
            {"excluida_por": r.excluida_por},
        )
    return Evaluacion(False, f"No coincidió ninguna palabra clave {etiqueta}")


class PalabraEnComentario:
    nombre: ClassVar[str] = "PALABRA_EN_COMENTARIO"
    eventos: ClassVar[frozenset[TipoEvento]] = frozenset({"COMENTARIO"})

    def valida(self, parametros: dict[str, Any]) -> list[str]:
        return _errores_palabras(parametros)

    def evalua(self, evento: EventoRegla, regla: Regla) -> Evaluacion:
        return _por_palabras(evento, regla, list(regla.parametros.get("palabras", [])), "en el comentario")


class CualquierComentario:
    """Apagado por defecto: exige un tope por hora, que el motor hace cumplir."""

    nombre: ClassVar[str] = "CUALQUIER_COMENTARIO"
    eventos: ClassVar[frozenset[TipoEvento]] = frozenset({"COMENTARIO"})

    def valida(self, parametros: dict[str, Any]) -> list[str]:
        tope = parametros.get("tope_hora")
        if not isinstance(tope, int) or isinstance(tope, bool) or not 1 <= tope <= 500:
            return ["Responder a cualquier comentario exige un tope por hora entre 1 y 500"]
        return []

    def evalua(self, evento: EventoRegla, regla: Regla) -> Evaluacion:
        if not evento.texto.strip():
            return Evaluacion(False, "El comentario está vacío")
        return Evaluacion(True, "Cualquier comentario", {"tope_hora": regla.parametros.get("tope_hora")})


class PalabraEnDM:
    nombre: ClassVar[str] = "PALABRA_EN_DM"
    eventos: ClassVar[frozenset[TipoEvento]] = frozenset({"MENSAJE"})

    def valida(self, parametros: dict[str, Any]) -> list[str]:
        return _errores_palabras(parametros)

    def evalua(self, evento: EventoRegla, regla: Regla) -> Evaluacion:
        return _por_palabras(evento, regla, list(regla.parametros.get("palabras", [])), "en el mensaje")


class CualquierDM:
    """Solo el primer mensaje de la persona: los siguientes los atiende la conversación, no la regla."""

    nombre: ClassVar[str] = "CUALQUIER_DM"
    eventos: ClassVar[frozenset[TipoEvento]] = frozenset({"MENSAJE"})

    def valida(self, parametros: dict[str, Any]) -> list[str]:
        return []

    def evalua(self, evento: EventoRegla, regla: Regla) -> Evaluacion:
        if not evento.primer_mensaje:
            return Evaluacion(False, "No es el primer mensaje de la persona")
        return Evaluacion(True, "Primer mensaje de la persona")


class MencionEnHistoria:
    nombre: ClassVar[str] = "MENCION_EN_HISTORIA"
    eventos: ClassVar[frozenset[TipoEvento]] = frozenset({"MENCION_HISTORIA"})

    def valida(self, parametros: dict[str, Any]) -> list[str]:
        return []

    def evalua(self, evento: EventoRegla, regla: Regla) -> Evaluacion:
        return Evaluacion(True, "Mencionó la cuenta en una historia")


class RespuestaAHistoria:
    nombre: ClassVar[str] = "RESPUESTA_A_HISTORIA"
    eventos: ClassVar[frozenset[TipoEvento]] = frozenset({"RESPUESTA_HISTORIA"})

    def valida(self, parametros: dict[str, Any]) -> list[str]:
        return _errores_palabras(parametros, obligatorias=False)

    def evalua(self, evento: EventoRegla, regla: Regla) -> Evaluacion:
        palabras = list(regla.parametros.get("palabras", []))
        if not palabras:
            return Evaluacion(True, "Respondió a una historia")
        return _por_palabras(evento, regla, palabras, "en la respuesta a la historia")


class BotonPulsado:
    nombre: ClassVar[str] = "BOTON_PULSADO"
    eventos: ClassVar[frozenset[TipoEvento]] = frozenset({"BOTON"})

    def valida(self, parametros: dict[str, Any]) -> list[str]:
        p = parametros.get("payload")
        return [] if isinstance(p, str) and p.strip() else ["Falta el identificador del botón"]

    def evalua(self, evento: EventoRegla, regla: Regla) -> Evaluacion:
        if evento.payload == regla.parametros.get("payload"):
            return Evaluacion(True, "Tocó el botón esperado")
        return Evaluacion(False, "Tocó otro botón")


class PrimerMensajeConReferencia:
    """Enlace `ig.me/…?ref=` o equivalente: el `ref` llega en el primer mensaje."""

    nombre: ClassVar[str] = "PRIMER_MENSAJE_CON_REFERENCIA"
    eventos: ClassVar[frozenset[TipoEvento]] = frozenset({"MENSAJE"})

    def valida(self, parametros: dict[str, Any]) -> list[str]:
        r = parametros.get("ref")
        return [] if isinstance(r, str) and r.strip() else ["Falta la referencia del enlace"]

    def evalua(self, evento: EventoRegla, regla: Regla) -> Evaluacion:
        if not evento.ref:
            return Evaluacion(False, "El mensaje no trae referencia de enlace")
        if evento.ref.strip().casefold() != str(regla.parametros.get("ref", "")).strip().casefold():
            return Evaluacion(False, "La referencia del enlace es otra")
        return Evaluacion(True, "Llegó por el enlace esperado", {"ref": evento.ref})


class PalabraDeDerivacion:
    """«Asesor», «humano»…: pasa a una persona del equipo. Siempre se evalúa aunque haya otra regla."""

    nombre: ClassVar[str] = "PALABRA_DE_DERIVACION"
    eventos: ClassVar[frozenset[TipoEvento]] = frozenset({"MENSAJE", "RESPUESTA_HISTORIA"})

    def valida(self, parametros: dict[str, Any]) -> list[str]:
        return _errores_palabras(parametros, obligatorias=False)

    def evalua(self, evento: EventoRegla, regla: Regla) -> Evaluacion:
        palabras = list(regla.parametros.get("palabras") or PALABRAS_DERIVACION)
        r = coincidencia(evento.texto, palabras, regla.parametros.get("modo", "FRASE"))
        if r.coincide:
            return Evaluacion(True, f"Pidió hablar con una persona («{r.palabra}»)", {"palabra": r.palabra})
        return Evaluacion(False, "No pidió hablar con una persona")


for _d in (
    PalabraEnComentario(),
    CualquierComentario(),
    PalabraEnDM(),
    CualquierDM(),
    MencionEnHistoria(),
    RespuestaAHistoria(),
    BotonPulsado(),
    PrimerMensajeConReferencia(),
    PalabraDeDerivacion(),
):
    registrar(_d)
