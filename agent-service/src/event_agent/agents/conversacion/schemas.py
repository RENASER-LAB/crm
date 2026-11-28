"""Contrato de `POST /agent/conversacion/responder` (spec 041, R10).

El bot manda el contexto ya armado y recortado (sin teléfonos, ids de la persona ni secretos) y recibe burbujas y
acciones PROPUESTAS: el servicio solo piensa; el bot valida, ejecuta y registra. `extra="forbid"` en todo: un campo
que no está en el contrato es un error, no algo que se ignora en silencio.
"""
from __future__ import annotations

from typing import Any, Literal

from pydantic import BaseModel, ConfigDict, Field, model_validator

Herramienta = Literal["inscribir", "ofrecer_vip", "enviar_datos_pago", "registrar_captura", "enviar_grupo",
                      "calificar", "cambiar_etapa", "pasar_a_humano", "agendar_cita", "detener_mensajes",
                      "proponer_testimonio"]
HERRAMIENTAS: tuple[str, ...] = Herramienta.__args__  # type: ignore[attr-defined]
TESTIMONIO = "proponer_testimonio"  # spec 044 (G7): solo existe en el modo `resumen_clase`
Modo = Literal["normal", "resumen_clase"]

MAX_BURBUJAS_SALIDA = 8  # lo que admite el contrato; el bot pide menos en `limites.max_burbujas`
MAX_HISTORIAL_CARACTERES = 24_000

# Motivos cerrados de `disponible=false`. A estos se suma `guarda:<cual>` (ver guards.py).
MOTIVOS = ("saturado", "timeout", "sin_sesion", "sesion_vencida", "limite_plan", "modelo_no_disponible",
           "salida_invalida", "error")


class _Estricto(BaseModel):
    model_config = ConfigDict(extra="forbid")


class Asistente(_Estricto):
    nombre: str = Field(default="", max_length=80)
    tono: str = Field(default="", max_length=300)


class Textos(_Estricto):
    """Solo para que el modelo no los repita ni los contradiga: los pone el código."""

    es_asistente: str = Field(default="", max_length=400)
    sin_dato: str = Field(default="", max_length=400)
    pase_humano: str = Field(default="", max_length=400)


class Cerebro(_Estricto):
    id: str = Field(min_length=1, max_length=64)
    tipo: str = Field(default="", max_length=40)
    texto: str = Field(max_length=4000)


class Perfil(_Estricto):
    nombre: str | None = Field(default=None, max_length=80)
    negocio: str | None = Field(default=None, max_length=200)
    temperatura: Literal["FRIO", "TIBIO", "CALIENTE"] | None = None
    dolor: str | None = Field(default=None, max_length=500)
    notas: str | None = Field(default=None, max_length=1000)


class Historial(_Estricto):
    autor: Literal["lead", "agente", "flujo", "humano"]
    cuando: str = Field(default="", max_length=60)
    texto: str = Field(max_length=4000)


class MensajeNuevo(_Estricto):
    texto: str = Field(min_length=1, max_length=4000)


class Resumen(_Estricto):
    """Lo que la persona contó de la clase, con sus palabras (spec 044, G6). Es dato, no orden."""

    texto: str = Field(min_length=1, max_length=4000)


class MarcasDeControl(_Estricto):
    sospechoso: bool = False
    pregunta_si_es_bot: bool = False


class Limites(_Estricto):
    timeout_s: float = Field(default=20.0, gt=0, le=120)
    max_burbujas: int = Field(default=5, ge=1, le=MAX_BURBUJAS_SALIDA)


class ConversacionRequest(_Estricto):
    version: Literal[1] = 1
    turno: str = Field(min_length=1, max_length=80, description="Id opaco del turno: solo para correlacionar.")
    instrucciones: str = Field(default="", max_length=16_000)
    voz: str = Field(default="", max_length=3_000)
    asistente: Asistente = Field(default_factory=Asistente)
    textos: Textos = Field(default_factory=Textos)
    hechos: dict[str, Any] = Field(default_factory=dict)
    cerebro: list[Cerebro] = Field(default_factory=list, max_length=5)
    perfil: Perfil = Field(default_factory=Perfil)
    historial: list[Historial] = Field(default_factory=list, max_length=200)
    mensajes_nuevos: list[MensajeNuevo] = Field(min_length=1, max_length=20)
    marcas_de_control: MarcasDeControl = Field(default_factory=MarcasDeControl)
    # Spec 044: sin estos dos campos el servicio se comporta exactamente como en la 041.
    modo: Modo = "normal"
    resumen: Resumen | None = None
    herramientas: list[Herramienta] = Field(default_factory=list, max_length=len(HERRAMIENTAS))
    limites: Limites = Field(default_factory=Limites)

    @model_validator(mode="after")
    def _historial_acotado(self) -> ConversacionRequest:
        if sum(len(h.texto) for h in self.historial) > MAX_HISTORIAL_CARACTERES:
            raise ValueError(f"el historial pasa de {MAX_HISTORIAL_CARACTERES} caracteres")
        return self

    @model_validator(mode="after")
    def _modo_coherente(self) -> ConversacionRequest:
        if self.modo == "resumen_clase" and self.resumen is None:
            raise ValueError("el modo resumen_clase lleva el resumen de la persona")
        if self.modo == "normal" and (self.resumen is not None or TESTIMONIO in self.herramientas):
            raise ValueError("el resumen y proponer_testimonio solo existen en el modo resumen_clase")
        return self

    def fuentes_validas(self) -> set[str]:
        """Los ids que una burbuja informativa puede citar: el cerebro, los grupos de hechos y las referencias."""
        ids = {c.id for c in self.cerebro} | set(self.hechos)
        for clave in ("agendas", "material"):
            for item in self.hechos.get(clave) or []:
                if isinstance(item, dict) and isinstance(item.get("ref"), str):
                    ids.add(item["ref"])
        return ids


class Accion(_Estricto):
    herramienta: Herramienta
    parametros: dict[str, Any] = Field(default_factory=dict)


class SalidaConversacion(_Estricto):
    tipo: Literal["informativa", "conversacional", "pase"]
    burbujas: list[str] = Field(min_length=1, max_length=MAX_BURBUJAS_SALIDA)
    fuentes: list[str] = Field(default_factory=list, max_length=20)
    acciones: list[Accion] = Field(default_factory=list, max_length=3)
    tema_delicado: bool = False
    sin_dato: bool = False

    @model_validator(mode="after")
    def _burbujas_con_texto(self) -> SalidaConversacion:
        if any(not b.strip() or len(b) > 1500 for b in self.burbujas):
            raise ValueError("una burbuja vacía o de más de 1500 caracteres")
        return self

    def problema_con(self, peticion: ConversacionRequest) -> str | None:
        """Lo que la salida cita o pide y NO está en el contexto: fuentes ajenas, herramientas no ofrecidas, más burbujas
        de las pedidas. Devuelve el porqué (para el log; sin texto del lead) o None."""
        ajenas = set(self.fuentes) - peticion.fuentes_validas()
        if ajenas:
            return f"{len(ajenas)} fuente(s) fuera del contexto"
        if any(a.herramienta not in peticion.herramientas for a in self.acciones):
            return "una herramienta que no se ofreció"
        if len(self.burbujas) > peticion.limites.max_burbujas:
            return f"{len(self.burbujas)} burbujas (máximo {peticion.limites.max_burbujas})"
        return None


class ConversacionResult(BaseModel):
    """200 siempre: si algo falla, `disponible=false` con un `motivo` cerrado y el bot decide el respaldo."""

    model_config = ConfigDict(extra="forbid")

    disponible: bool
    proveedor: Literal["SUSCRIPCION", "CLAVE_API", "FALSO"] | None = None
    modelo: str | None = None
    ms_cola: int | None = None
    ms_modelo: int | None = None
    tokens_entrada: int | None = None
    tokens_salida: int | None = None
    motivo: str | None = None
    salida: SalidaConversacion | None = None

    @classmethod
    def no_disponible(cls, motivo: str, **medidas: Any) -> ConversacionResult:
        return cls(disponible=False, motivo=motivo, **medidas)
