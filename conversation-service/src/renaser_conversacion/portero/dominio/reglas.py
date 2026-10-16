"""Motor de reglas del portero (spec 014 FR-012/015/017). Puro: recibe el evento, las reglas y un resumen
del pasado reciente, y devuelve decisiones y efectos. No toca base, red ni reloj; por eso sirve igual para el
portero real y para el simulador de la consola («simular un comentario»), que lo corre con canal falso.

Orden: cuenta y vigencia, alcance, disparador, guardas, prioridad, acciones. La IA no decide nada.
"""

from collections.abc import Iterable
from dataclasses import dataclass, field
from typing import Literal

from renaser_conversacion.portero.dominio import acciones as registro_acciones
from renaser_conversacion.portero.dominio import disparadores as registro_disparadores
from renaser_conversacion.portero.dominio.acciones import MAX_TEXTO_PUBLICO
from renaser_conversacion.portero.dominio.tipos import ContextoAccion, Efecto, EventoRegla, Regla

MAX_VARIACIONES = 10
Pierna = Literal["NA", "PENDIENTE", "SALTADA"]
Resultado = Literal["COINCIDIO", "NO_COINCIDIO", "IGNORADO", "DERIVADO"]


@dataclass(frozen=True)
class Estado:
    """Lo que el motor necesita saber del pasado reciente (lo arma quien tiene la base)."""

    privadas: frozenset[str] = frozenset()  # comentarios que ya recibieron respuesta privada
    publicas_hora: frozenset[tuple[str, str]] = (
        frozenset()
    )  # (persona, publicación) con pública en la última hora
    conteo_hora: dict[str, int] = field(default_factory=dict)  # regla_id -> disparos en la última hora


@dataclass(frozen=True)
class Decision:
    regla_id: str
    resultado: Resultado
    motivo: str
    visible: bool = True  # False = descartada por cuenta/alcance/vigencia: no vale la pena mostrarla
    efectos: tuple[Efecto, ...] = ()
    pierna_publica: Pierna = "NA"
    pierna_privada: Pierna = "NA"


@dataclass(frozen=True)
class Resolucion:
    decisiones: tuple[Decision, ...]
    ganadora: Decision | None

    @property
    def efectos(self) -> tuple[Efecto, ...]:
        return self.ganadora.efectos if self.ganadora else ()

    def visibles(self) -> tuple[Decision, ...]:
        return tuple(d for d in self.decisiones if d.visible)


def validar_regla(r: Regla) -> list[str]:
    """Errores en palabras llanas, para la consola y para el catálogo. Lista vacía = la regla sirve."""
    errores: list[str] = []
    try:
        errores += registro_disparadores.obtener(r.disparador).valida(r.parametros)
    except KeyError:
        errores.append(f"El disparador «{r.disparador}» no existe")
    if r.alcance == "PUBLICACION" and not r.publicacion_externa:
        errores.append("Falta indicar la publicación")
    if r.alcance == "ANUNCIO" and not r.publicacion_externa:
        errores.append("Falta indicar el anuncio")
    if len(r.variaciones) > MAX_VARIACIONES:
        errores.append(f"Máximo {MAX_VARIACIONES} respuestas públicas")
    if any(not v.strip() or len(v) > MAX_TEXTO_PUBLICO for v in r.variaciones):
        errores.append("Cada respuesta pública debe tener texto y no pasar de 2200 caracteres")
    if r.vigente_desde and r.vigente_hasta and r.vigente_hasta <= r.vigente_desde:
        errores.append("La vigencia termina antes de empezar")
    if not r.acciones:
        errores.append("La regla no tiene acciones")
    for a in r.acciones:
        nombre = a.get("accion")
        try:
            accion = registro_acciones.obtener(str(nombre))
        except KeyError:
            errores.append(f"La acción «{nombre}» no existe")
            continue
        errores += accion.valida(a)
        if nombre == "RESPONDER_PUBLICO" and not r.variaciones:
            errores.append("Responder en público exige al menos una respuesta aprobada")
    return errores


def _alcance(evento: EventoRegla, r: Regla) -> str | None:
    """None = aplica; si no, el motivo."""
    if r.alcance == "TODAS":
        return None
    if r.alcance == "PROXIMO":
        return "Espera el próximo reel (todavía no está atada a una publicación)"
    if r.alcance == "ANUNCIO":
        if r.publicacion_externa and r.publicacion_externa == evento.publicacion_original:
            return None
        return "Es de otro anuncio"
    ids = {evento.publicacion, evento.publicacion_original} - {None}
    if r.publicacion_externa in ids:
        return None
    return "Es de otra publicación"


def _vigente(evento: EventoRegla, r: Regla) -> bool:
    if r.vigente_desde and evento.ocurrio_en < r.vigente_desde:
        return False
    return not (r.vigente_hasta and evento.ocurrio_en >= r.vigente_hasta)


def _guarda(evento: EventoRegla, r: Regla, estado: Estado, detalle: dict) -> str | None:
    tope = detalle.get("tope_hora")
    if tope is not None and estado.conteo_hora.get(r.id, 0) >= tope:
        return f"Tope de {tope} por hora alcanzado"
    if r.campana_codigo and r.parametros.get("no_repetir", True) and r.campana_codigo in evento.ya_recibio:
        return f"La persona ya recibió lo de la campaña {r.campana_codigo}"
    return None


def _planificar(evento: EventoRegla, r: Regla, estado: Estado) -> tuple[tuple[Efecto, ...], Pierna, Pierna]:
    base = f"{evento.cuenta_id}:{evento.id_externo}:{r.id}"
    efectos: list[Efecto] = []
    publica: Pierna = "NA"
    privada: Pierna = "NA"
    for i, a in enumerate(r.acciones):
        try:
            accion = registro_acciones.obtener(str(a.get("accion")))
        except KeyError:
            continue  # validar_regla ya lo avisó al guardar; aquí no se inventa nada
        for e in accion.planifica(ContextoAccion(evento, r, base, i), a):
            if e.tipo == "RESPUESTA_PUBLICA":
                if (evento.persona, evento.publicacion or "") in estado.publicas_hora:
                    e = Efecto(
                        "IGNORADO",
                        e.clave,
                        {"motivo": "Ya se le respondió en público en esta publicación hace menos de 1 h"},
                    )
                    publica = "SALTADA"
                elif publica == "PENDIENTE":
                    e = Efecto("IGNORADO", e.clave, {"motivo": "Ya hay una respuesta pública en esta regla"})
                else:
                    publica = "PENDIENTE"
            elif e.tipo == "MENSAJE_PRIVADO":
                if evento.id_externo in estado.privadas:
                    e = Efecto(
                        "IGNORADO", e.clave, {"motivo": "Ese comentario ya recibió su respuesta privada"}
                    )
                    privada = "SALTADA"
                elif privada == "PENDIENTE":
                    e = Efecto(
                        "IGNORADO",
                        e.clave,
                        {"motivo": "Instagram permite una sola respuesta privada por comentario"},
                    )
                else:
                    privada = "PENDIENTE"
            efectos.append(e)
    return tuple(efectos), publica, privada


def resolver(evento: EventoRegla, reglas: Iterable[Regla], estado: Estado | None = None) -> Resolucion:
    estado = estado or Estado()
    decisiones: list[Decision] = []
    ganadora: Decision | None = None
    for r in sorted(reglas, key=lambda x: (x.prioridad, x.id)):
        if not r.activa or not _vigente(evento, r) or (r.cuenta_id and r.cuenta_id != evento.cuenta_id):
            decisiones.append(
                Decision(r.id, "NO_COINCIDIO", "Regla apagada, fuera de vigencia o de otra cuenta", False)
            )
            continue
        try:
            d = registro_disparadores.obtener(r.disparador)
        except KeyError:
            decisiones.append(Decision(r.id, "NO_COINCIDIO", f"El disparador «{r.disparador}» no existe"))
            continue
        if evento.tipo not in d.eventos:
            decisiones.append(Decision(r.id, "NO_COINCIDIO", "Es para otro tipo de evento", False))
            continue
        fuera = _alcance(evento, r)
        if fuera:
            decisiones.append(Decision(r.id, "NO_COINCIDIO", fuera, r.alcance == "PROXIMO"))
            continue
        ev = d.evalua(evento, r)
        if not ev.coincide:
            decisiones.append(Decision(r.id, "NO_COINCIDIO", ev.motivo))
            continue
        freno = _guarda(evento, r, estado, ev.detalle)
        if freno:
            decisiones.append(Decision(r.id, "IGNORADO", freno))
            continue
        if ganadora is not None:
            decisiones.append(
                Decision(
                    r.id,
                    "IGNORADO",
                    f"{ev.motivo}, pero ganó otra regla de mayor prioridad ({ganadora.regla_id})",
                )
            )
            continue
        efectos, publica, privada = _planificar(evento, r, estado)
        if any(e.tipo == "DERIVAR_HUMANO" for e in efectos):
            resultado: Resultado = "DERIVADO"
        elif not efectos or all(e.tipo == "IGNORADO" for e in efectos):
            resultado = "IGNORADO"
        else:
            resultado = "COINCIDIO"
        ganadora = Decision(r.id, resultado, ev.motivo, True, efectos, publica, privada)
        decisiones.append(ganadora)
    return Resolucion(tuple(decisiones), ganadora)
