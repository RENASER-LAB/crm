"""Qué hace una cuenta con un mensaje directo y de qué campaña es lo que ofrece (spec 016). Puro: sin base
ni red.

Cada cuenta de red responde «¿Qué hace esta cuenta?» con un propósito. Este módulo es el `ResolutorDeFlujo`:
dado el propósito de la cuenta (y, si ganó una, la campaña de la regla) devuelve un `Flujo`. Su espejo en el
CRM es `ResolucionDeFlujo.java`; los dos pasan los mismos casos de
`specs/016-proposito-por-cuenta/contracts/resolucion-casos.json`.

**Falla seguro**: un tipo desconocido, una cuenta no válida (campaña archivada, guía vacía) o un `EVENTO` sin
campaña dan `NINGUNO`: el bot no se llama y el mensaje queda en el Registro con el porqué.

La campaña de una regla tiene tres modos: `CUENTA` (la de la cuenta donde actúa), `EXPLICITA` (la suya) y
`NINGUNA`. Resolverla aquí, por cuenta, es lo que hace que una regla para todas las cuentas ofrezca en cada
una lo suyo."""

from __future__ import annotations

from collections.abc import Iterable, Mapping
from dataclasses import dataclass, field, replace
from typing import Any

from renaser_conversacion.portero.dominio.tipos import Regla

NINGUNO = "NINGUNO"
EVENTO = "EVENTO"
GENERICO = "GENERICO"
SOLO_ENLACE = "SOLO_ENLACE"
HUMANO = "HUMANO"
TIPOS = frozenset({NINGUNO, EVENTO, GENERICO, SOLO_ENLACE, HUMANO})

MODO_CUENTA = "CUENTA"
MODO_EXPLICITA = "EXPLICITA"
MODO_NINGUNA = "NINGUNA"

DE_REGLA = "REGLA"
DE_CUENTA = "CUENTA"
DE_NINGUNA = "NINGUNA"

SIN_PROPOSITO = "Esta cuenta todavía no tiene un propósito: no se contestó. Elige qué hace en Cuentas."


@dataclass(frozen=True)
class CuentaProposito:
    """El propósito de la cuenta tal como lo publica el CRM. `campana` es el código, o None."""

    tipo: str | None = NINGUNO
    valido: bool = True
    campana: str | None = None
    motivo: str | None = None
    texto: str | None = None
    boton: str | None = None
    guia: str | None = None
    preguntas: tuple[tuple[str, str], ...] = ()


@dataclass(frozen=True)
class ReglaCampana:
    modo: str | None = None
    campana: str | None = None


@dataclass(frozen=True)
class Campana:
    codigo: str
    origen: str  # REGLA | CUENTA


@dataclass(frozen=True)
class Flujo:
    tipo: str
    campana: str | None = None
    origen: str = DE_NINGUNA
    motivo: str | None = None  # por qué no se atiende (solo NINGUNO), en llano
    guia: str | None = None
    preguntas: tuple[tuple[str, str], ...] = field(default_factory=tuple)


def cuenta_de_fila(fila: Mapping[str, Any]) -> CuentaProposito:
    """El propósito de una fila de `portero_cuenta` (migración 024)."""
    preguntas = []
    for q in fila.get("proposito_preguntas") or ():
        if isinstance(q, Mapping) and q.get("pregunta") and q.get("respuesta"):
            preguntas.append((str(q["pregunta"]), str(q["respuesta"])))
    return CuentaProposito(
        tipo=fila.get("proposito"),
        valido=bool(fila.get("proposito_valido", True)),
        campana=fila.get("proposito_campana_codigo"),
        motivo=fila.get("proposito_motivo"),
        texto=fila.get("proposito_texto"),
        boton=fila.get("proposito_boton"),
        guia=fila.get("proposito_guia"),
        preguntas=tuple(preguntas),
    )


def _tipo(c: CuentaProposito | None) -> str:
    if c is None or not c.tipo:
        return NINGUNO
    t = c.tipo.strip().upper()
    return t if t in TIPOS else NINGUNO


def _limpio(codigo: str | None) -> str | None:
    c = (codigo or "").strip()
    return c or None


def campana_de_cuenta(c: CuentaProposito | None) -> str | None:
    """La campaña propia de la cuenta: solo si es válida y su propósito la usa (EVENTO o SOLO_ENLACE)."""
    if c is None or not c.valido:
        return None
    return _limpio(c.campana) if _tipo(c) in (EVENTO, SOLO_ENLACE) else None


def campana_efectiva(regla: ReglaCampana | None, cuenta: CuentaProposito | None) -> Campana | None:
    """La campaña con que actúa una regla en esta cuenta; None si ninguna."""
    if regla is None or regla.modo is None:
        return None
    if regla.modo == MODO_CUENTA:
        codigo = campana_de_cuenta(cuenta)
        return Campana(codigo, DE_CUENTA) if codigo else None
    if regla.modo == MODO_EXPLICITA:
        codigo = _limpio(regla.campana)
        return Campana(codigo, DE_REGLA) if codigo else None
    return None


def reglas_con_campana_efectiva(reglas: Iterable[Regla], cuenta: CuentaProposito | None) -> list[Regla]:
    """Cada regla con su campaña EFECTIVA en esta cuenta (`campana_codigo`): «la de la cuenta» se resuelve
    con el propósito de ESTA cuenta, así una regla para todas ofrece en cada una lo suyo. El motor sigue
    leyendo `campana_codigo` como siempre."""
    salida = []
    for r in reglas:
        efectiva = campana_efectiva(ReglaCampana(r.campana_modo, r.campana_codigo), cuenta)
        salida.append(replace(r, campana_codigo=efectiva.codigo if efectiva else None))
    return salida


def _ninguno(motivo: str) -> Flujo:
    return Flujo(NINGUNO, None, DE_NINGUNA, motivo)


def flujo_de_cuenta(cuenta: CuentaProposito | None) -> Flujo:
    """Qué hace la cuenta con un mensaje directo que ninguna regla atendió."""
    if cuenta is None:
        return _ninguno(SIN_PROPOSITO)
    crudo = (cuenta.tipo or "").strip().upper()
    if crudo and crudo not in TIPOS:
        return _ninguno(
            f"Esta cuenta tiene un propósito que no se reconoce («{crudo[:30]}»): no se contestó."
        )
    tipo = _tipo(cuenta)
    if tipo == NINGUNO:
        return _ninguno(SIN_PROPOSITO)
    if not cuenta.valido:
        detalle = (cuenta.motivo or "ya no se puede cumplir").rstrip(".")
        return _ninguno(f"El propósito de la cuenta no se puede cumplir ({detalle}). No se contestó.")
    campana = campana_de_cuenta(cuenta)
    if tipo == EVENTO and campana is None:
        return _ninguno("La cuenta es de evento pero no tiene campaña: no se contestó.")
    return Flujo(tipo, campana, DE_CUENTA, None, cuenta.guia, cuenta.preguntas)


def flujo_tras_regla(regla: ReglaCampana | None, cuenta: CuentaProposito | None) -> Flujo:
    """Qué hace la cuenta cuando una regla ganó pero no define el flujo (solo etiqueta).

    Si la regla trae campaña, esa campaña manda: salvo en `HUMANO` y `SOLO_ENLACE` (que conservan su forma de
    atender), la conversación sigue como `EVENTO`. Si no la trae, sigue el propósito de la cuenta."""
    de_cuenta = flujo_de_cuenta(cuenta)
    efectiva = campana_efectiva(regla, cuenta)
    if efectiva is None:
        return de_cuenta
    if de_cuenta.tipo in (HUMANO, SOLO_ENLACE):
        return Flujo(de_cuenta.tipo, efectiva.codigo, efectiva.origen)
    return Flujo(EVENTO, efectiva.codigo, efectiva.origen)
