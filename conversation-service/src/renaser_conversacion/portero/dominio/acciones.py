"""Acciones de reglas (Strategy, spec 014 FR-014). Una acción solo DESCRIBE efectos; no envía nada.

Cada efecto lleva una clave idempotente `(interacción, posición, acción)`: reprocesar la misma interacción
produce las mismas claves y quien ejecuta no duplica. La IA no redacta nada público: el texto sale de
variaciones aprobadas por una persona, elegidas por código con el id del comentario como semilla.
"""

import hashlib
from typing import Any, ClassVar, Protocol, runtime_checkable

from renaser_conversacion.portero.dominio.tipos import ContextoAccion, Efecto

MAX_TEXTO_PUBLICO = 2200  # tope de Instagram para comentarios
MAX_TEXTO_DM = 1000
MAX_BOTONES = 3
MAX_TITULO_BOTON = 20


@runtime_checkable
class Accion(Protocol):
    nombre: str

    def valida(self, parametros: dict[str, Any]) -> list[str]: ...

    def planifica(self, ctx: ContextoAccion, parametros: dict[str, Any]) -> list[Efecto]: ...


_REGISTRO: dict[str, Accion] = {}


def registrar(a: Accion) -> Accion:
    if a.nombre in _REGISTRO and type(_REGISTRO[a.nombre]) is not type(a):
        raise ValueError(f"Ya hay una acción llamada {a.nombre}")
    _REGISTRO[a.nombre] = a
    return a


def obtener(nombre: str) -> Accion:
    try:
        return _REGISTRO[nombre]
    except KeyError:
        raise KeyError(f"Acción desconocida: {nombre}") from None


def nombres() -> list[str]:
    return sorted(_REGISTRO)


def elegir_variacion(variaciones: tuple[str, ...] | list[str], semilla: str) -> str | None:
    """Elección reproducible: mismo comentario, misma variación, siempre. Sin aleatoriedad ni IA."""
    if not variaciones:
        return None
    n = int.from_bytes(hashlib.sha256(semilla.encode()).digest()[:8], "big")
    return variaciones[n % len(variaciones)]


def _clave(ctx: ContextoAccion, nombre: str, sufijo: str = "") -> str:
    return f"{ctx.clave_base}:{ctx.indice}:{nombre}{sufijo}"


def _errores_boton(p: dict[str, Any]) -> list[str]:
    errores: list[str] = []
    botones = p.get("botones", [])
    if not isinstance(botones, list) or len(botones) > MAX_BOTONES:
        return [f"Máximo {MAX_BOTONES} botones"]
    for b in botones:
        if not isinstance(b, dict) or not str(b.get("titulo", "")).strip():
            errores.append("Cada botón necesita un título")
        elif len(str(b["titulo"])) > MAX_TITULO_BOTON:
            errores.append(f"El título del botón «{b['titulo']}» pasa de {MAX_TITULO_BOTON} caracteres")
    return errores


def _texto_ok(p: dict[str, Any], maximo: int, campo: str = "texto") -> list[str]:
    t = p.get(campo)
    if not isinstance(t, str) or not t.strip():
        return [f"Falta el campo «{campo}»"]
    if len(t) > maximo:
        return [f"El campo «{campo}» pasa de {maximo} caracteres"]
    return []


class ResponderPublico:
    """Respuesta pública al comentario con una variación aprobada de la regla."""

    nombre: ClassVar[str] = "RESPONDER_PUBLICO"

    def valida(self, parametros: dict[str, Any]) -> list[str]:
        return []  # las variaciones viven en la regla; el motor avisa si no hay ninguna

    def planifica(self, ctx: ContextoAccion, parametros: dict[str, Any]) -> list[Efecto]:
        if ctx.evento.tipo != "COMENTARIO":
            return [
                Efecto(
                    "IGNORADO",
                    _clave(ctx, self.nombre),
                    {"motivo": "Solo se responde en público a comentarios"},
                )
            ]
        texto = elegir_variacion(ctx.regla.variaciones, ctx.evento.id_externo)
        if texto is None:
            return [
                Efecto(
                    "IGNORADO",
                    _clave(ctx, self.nombre),
                    {"motivo": "La regla no tiene respuestas públicas aprobadas"},
                )
            ]
        return [
            Efecto(
                "RESPUESTA_PUBLICA",
                _clave(ctx, self.nombre),
                {"comentario_id": ctx.evento.id_externo, "texto": texto[:MAX_TEXTO_PUBLICO]},
            )
        ]


class EnviarDM:
    """Mensaje a la persona. Tras un comentario es la respuesta privada (una por comentario, 7 días);
    tras un mensaje, un DM normal dentro de las 24 h."""

    nombre: ClassVar[str] = "ENVIAR_DM"

    def valida(self, parametros: dict[str, Any]) -> list[str]:
        return _texto_ok(parametros, MAX_TEXTO_DM) + _errores_boton(parametros)

    def planifica(self, ctx: ContextoAccion, parametros: dict[str, Any]) -> list[Efecto]:
        datos = {
            "persona": ctx.evento.persona,
            "texto": str(parametros["texto"])[:MAX_TEXTO_DM],
            "botones": [
                {**b, "titulo": str(b["titulo"])[:MAX_TITULO_BOTON]} for b in parametros.get("botones", [])
            ],
        }
        if ctx.evento.tipo == "COMENTARIO":
            datos |= {"comentario_id": ctx.evento.id_externo, "ventana": "PRIVADA_7D"}
            return [Efecto("MENSAJE_PRIVADO", _clave(ctx, self.nombre), datos)]
        return [Efecto("DM", _clave(ctx, self.nombre), datos | {"ventana": "24H"})]


class PasarAWhatsApp:
    """Lleva a la persona a WhatsApp con un botón de enlace; el token `(r:…)` lo agrega quien ejecuta."""

    nombre: ClassVar[str] = "PASAR_A_WHATSAPP"

    def valida(self, parametros: dict[str, Any]) -> list[str]:
        errores = _texto_ok(parametros, MAX_TEXTO_DM)
        if len(str(parametros.get("boton", "Seguir por WhatsApp"))) > MAX_TITULO_BOTON:
            errores.append(f"El título del botón pasa de {MAX_TITULO_BOTON} caracteres")
        return errores

    def planifica(self, ctx: ContextoAccion, parametros: dict[str, Any]) -> list[Efecto]:
        datos = {
            "persona": ctx.evento.persona,
            "texto": str(parametros["texto"])[:MAX_TEXTO_DM],
            "boton": str(parametros.get("boton", "Seguir por WhatsApp"))[:MAX_TITULO_BOTON],
            "campana_codigo": ctx.regla.campana_codigo,
            "vinculo": True,
        }
        if ctx.evento.tipo == "COMENTARIO":
            datos |= {"comentario_id": ctx.evento.id_externo, "ventana": "PRIVADA_7D"}
            return [Efecto("MENSAJE_PRIVADO", _clave(ctx, self.nombre), datos)]
        return [Efecto("DM", _clave(ctx, self.nombre), datos | {"ventana": "24H"})]


class Etiquetar:
    nombre: ClassVar[str] = "ETIQUETAR"

    def valida(self, parametros: dict[str, Any]) -> list[str]:
        e = parametros.get("etiqueta")
        return (
            []
            if e is None or (isinstance(e, str) and 0 < len(e.strip()) <= 64)
            else ["Etiqueta de 1 a 64 caracteres"]
        )

    def planifica(self, ctx: ContextoAccion, parametros: dict[str, Any]) -> list[Efecto]:
        etiqueta = parametros.get("etiqueta") or ctx.regla.etiqueta
        if not etiqueta:
            return [Efecto("IGNORADO", _clave(ctx, self.nombre), {"motivo": "No hay etiqueta que poner"})]
        return [
            Efecto(
                "ETIQUETA", _clave(ctx, self.nombre), {"persona": ctx.evento.persona, "etiqueta": etiqueta}
            )
        ]


class EnviarRecurso:
    """Entrega un recurso aprobado (catálogo, PDF, enlace) por referencia; lo resuelve el bot."""

    nombre: ClassVar[str] = "ENVIAR_RECURSO"

    def valida(self, parametros: dict[str, Any]) -> list[str]:
        return _texto_ok(parametros, 128, "recurso")

    def planifica(self, ctx: ContextoAccion, parametros: dict[str, Any]) -> list[Efecto]:
        return [
            Efecto(
                "RECURSO",
                _clave(ctx, self.nombre),
                {"persona": ctx.evento.persona, "recurso": parametros["recurso"]},
            )
        ]


class AbrirRecorrido:
    """Deja la conversación en el recorrido de la campaña de la regla (spec 012); lo ejecuta el bot."""

    nombre: ClassVar[str] = "ABRIR_RECORRIDO"

    def valida(self, parametros: dict[str, Any]) -> list[str]:
        return []

    def planifica(self, ctx: ContextoAccion, parametros: dict[str, Any]) -> list[Efecto]:
        if not ctx.regla.campana_codigo:
            return [Efecto("IGNORADO", _clave(ctx, self.nombre), {"motivo": "La regla no tiene campaña"})]
        return [
            Efecto(
                "RECORRIDO",
                _clave(ctx, self.nombre),
                {"persona": ctx.evento.persona, "campana_codigo": ctx.regla.campana_codigo},
            )
        ]


class EnviarGrupo:
    """Manda el grupo de WhatsApp que corresponde (spec 013); lo ejecuta el bot."""

    nombre: ClassVar[str] = "ENVIAR_GRUPO"

    def valida(self, parametros: dict[str, Any]) -> list[str]:
        return []

    def planifica(self, ctx: ContextoAccion, parametros: dict[str, Any]) -> list[Efecto]:
        return [
            Efecto(
                "GRUPO",
                _clave(ctx, self.nombre),
                {"persona": ctx.evento.persona, "campana_codigo": ctx.regla.campana_codigo},
            )
        ]


class DerivarHumano:
    nombre: ClassVar[str] = "DERIVAR_HUMANO"

    def valida(self, parametros: dict[str, Any]) -> list[str]:
        return []

    def planifica(self, ctx: ContextoAccion, parametros: dict[str, Any]) -> list[Efecto]:
        return [Efecto("DERIVAR_HUMANO", _clave(ctx, self.nombre), {"persona": ctx.evento.persona})]


class Ignorar:
    """No hacer nada, pero dejando escrito por qué (aparece en el Registro)."""

    nombre: ClassVar[str] = "IGNORAR"

    def valida(self, parametros: dict[str, Any]) -> list[str]:
        m = parametros.get("motivo")
        return [] if isinstance(m, str) and m.strip() else ["Falta el motivo de ignorar"]

    def planifica(self, ctx: ContextoAccion, parametros: dict[str, Any]) -> list[Efecto]:
        return [Efecto("IGNORADO", _clave(ctx, self.nombre), {"motivo": parametros["motivo"]})]


for _a in (
    ResponderPublico(),
    EnviarDM(),
    PasarAWhatsApp(),
    Etiquetar(),
    EnviarRecurso(),
    AbrirRecorrido(),
    EnviarGrupo(),
    DerivarHumano(),
    Ignorar(),
):
    registrar(_a)
