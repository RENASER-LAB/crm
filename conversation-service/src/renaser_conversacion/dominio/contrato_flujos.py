"""Flujos simples del recorrido (spec 039, R4): disparador, espera, condición «respondió» y acciones.

Es el bloque opcional `flujos` de la definición del recorrido (`DefinicionRecorrido.flujos`). El CRM es su
autor y lo valida completo antes de publicar; aquí se revisa lo que el motor necesita, con las
reglas de FR-22 que se pueden comprobar sin datos de la campaña: forma, rangos, que una condición no cabe
dentro de otra, que el disparador corresponda al tipo del recorrido, que el paso o la etapa existan y que el
flujo no pase de 14 días.

Lo que depende de la campaña (plantilla aprobada, bienvenida cargada) se comprueba al ejecutar: ese paso queda
OMITIDO con su motivo y nunca sale nada a medias.

Una definición sin `flujos` no cambia: el campo es opcional y los datos publicados se guardan tal cual llegan.
"""

import re
from typing import Annotated, Literal

from pydantic import BaseModel, ConfigDict, Field, model_validator

MAX_FLUJOS = 5
MAX_PASOS = 10  # filas de la agenda por flujo: acciones y condiciones, contando las de las dos ramas
MAX_ELEMENTOS = 20  # esperas incluidas: solo es una guarda de tamaño
MINUTOS_MAXIMOS = 14 * 24 * 60
# La lista cerrada de marcadores del bot (`recorridos.MARCADORES`); una prueba exige que coincidan.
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
_PERMITIDOS = re.compile(r"\{nombre\}|\{\{\s*(?:" + "|".join(MARCADORES) + r")\s*\}\}")

IdFlujo = Annotated[str, Field(pattern=r"^[a-z0-9_]{1,32}$")]


class _Base(BaseModel):
    model_config = ConfigDict(extra="forbid")


class Disparador(_Base):
    """FRASE_ENTRADA: la persona abrió el recorrido con la frase de la campaña; los otros, un hecho del CRM"""

    tipo: Literal["FRASE_ENTRADA", "INSCRIPCION_CONFIRMADA", "PAGO_CONFIRMADO"]


class Esperar(_Base):
    tipo: Literal["ESPERAR"]
    minutos: int = Field(ge=15, le=10080)


class EnviarTexto(_Base):
    tipo: Literal["ENVIAR_TEXTO"]
    variantes: list[str] = Field(min_length=1, max_length=3)
    ab: bool = False  # spec 043: «medir A/B»; exige exactamente 2 variantes

    @model_validator(mode="after")
    def marcadores_cerrados(self):
        if self.ab and len(self.variantes) != 2:
            raise ValueError("Un paso con A/B lleva exactamente 2 variantes")
        for variante in self.variantes:
            if not variante.strip() or len(variante) > 1024:
                raise ValueError("Cada variante tiene de 1 a 1024 caracteres")
            if re.search(r"[{}]", _PERMITIDOS.sub("", variante)):
                raise ValueError("Variables permitidas: {nombre} y los marcadores de la lista cerrada")
        return self


class EnviarPlantilla(_Base):
    tipo: Literal["ENVIAR_PLANTILLA"]
    plantilla: str = Field(pattern=r"^[a-z0-9_]{1,512}$")


class EnviarPaso(_Base):
    tipo: Literal["ENVIAR_PASO"]
    paso: IdFlujo


class EnviarBienvenida(_Base):
    tipo: Literal["ENVIAR_BIENVENIDA"]


class MarcarEtapa(_Base):
    tipo: Literal["MARCAR_ETAPA"]
    etapa: str = Field(pattern=r"^[A-Z_]{1,32}$")


# Dentro de una rama no cabe otra condición.
PasoRama = Annotated[
    Esperar | EnviarTexto | EnviarPlantilla | EnviarPaso | EnviarBienvenida | MarcarEtapa,
    Field(discriminator="tipo"),
]


class Condicion(_Base):
    tipo: Literal["CONDICION"]
    condicion: Literal["RESPONDIO"]
    si: list[PasoRama] = Field(default_factory=list, max_length=MAX_ELEMENTOS)
    no: list[PasoRama] = Field(default_factory=list, max_length=MAX_ELEMENTOS)


PasoFlujo = Annotated[
    Esperar | Condicion | EnviarTexto | EnviarPlantilla | EnviarPaso | EnviarBienvenida | MarcarEtapa,
    Field(discriminator="tipo"),
]


def _espera(pasos: list) -> int:
    return sum(p.minutos for p in pasos if p.tipo == "ESPERAR")


def duracion_minutos(pasos: list) -> int:
    """El camino más largo del flujo: las esperas del tronco más las de la rama que más tarde."""
    total = 0
    for p in pasos:
        if p.tipo == "ESPERAR":
            total += p.minutos
        elif p.tipo == "CONDICION":
            total += max(_espera(p.si), _espera(p.no))
    return total


def filas(pasos: list) -> int:
    """Pasos que ocupan una fila de la agenda: acciones y condiciones (la espera solo suma tiempo)."""
    n = 0
    for p in pasos:
        if p.tipo == "CONDICION":
            n += 1 + filas(p.si) + filas(p.no)
        elif p.tipo != "ESPERAR":
            n += 1
    return n


def acciones_de(pasos: list):
    """Todas las acciones del flujo, ramas incluidas."""
    for p in pasos:
        if p.tipo == "CONDICION":
            yield from acciones_de(p.si)
            yield from acciones_de(p.no)
        elif p.tipo != "ESPERAR":
            yield p


class FlujoRecorrido(_Base):
    id: IdFlujo
    nombre: str = Field(min_length=1, max_length=60)
    activo: bool = False  # nace apagado: nada sale sin que una persona lo encienda (D-06)
    disparador: Disparador
    pasos: list[PasoFlujo] = Field(min_length=1, max_length=MAX_ELEMENTOS)

    @model_validator(mode="after")
    def coherente(self):
        if filas(self.pasos) > MAX_PASOS:
            raise ValueError("Un flujo tiene como máximo 10 pasos, contando los de sus dos ramas")
        if not any(True for _ in acciones_de(self.pasos)):
            raise ValueError("El flujo no tiene ninguna acción que enviar")
        if duracion_minutos(self.pasos) > MINUTOS_MAXIMOS:
            raise ValueError("El flujo no puede durar más de 14 días en total")
        return self


def validar_flujos(
    flujos: list[FlujoRecorrido], *, tipo: str, pasos_ids: set[str], etapas: tuple[str, ...]
) -> None:
    """Lo que solo se ve junto a la definición: el tipo del recorrido, sus pasos y sus etapas."""
    if len(flujos) > MAX_FLUJOS:
        raise ValueError("Una campaña tiene como máximo 5 flujos")
    if len({f.id for f in flujos}) != len(flujos):
        raise ValueError("Los flujos requieren identificadores distintos")
    for f in flujos:
        d = f.disparador.tipo
        if (d == "INSCRIPCION_CONFIRMADA" and tipo != "GRATUITO") or (
            d == "PAGO_CONFIRMADO" and tipo != "PAGADO"
        ):
            raise ValueError(f"El disparador {d} no corresponde a un recorrido {tipo.lower()}")
        for a in acciones_de(f.pasos):
            if a.tipo == "ENVIAR_PASO" and a.paso not in pasos_ids:
                raise ValueError("Un flujo envía un paso que no existe")
            if a.tipo == "MARCAR_ETAPA" and a.etapa not in etapas:
                raise ValueError("Un flujo marca una etapa que no existe")
