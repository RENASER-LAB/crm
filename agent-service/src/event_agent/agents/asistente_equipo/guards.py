"""Barreras del asistente del equipo. Funciones puras: sin red, sin disco, sin modelo.

Entrada: ¿vale la pena llamar al modelo? (vacío, muy corto, intento de inyección).
Salida: el texto del modelo se RECORTA y se LIMPIA hasta cumplir el contrato, en vez de fallar:
a quien pidió ayuda le sirve más un borrador corto que un error. Lo que no se puede arreglar
(ni un disparador usable, texto vacío) sí falla, con `SalidaInvalida`.

La regla «ningún número que no esté en los hechos» (la del output_guard del antiguo grafo chatbot)
vale aquí, pero en vez de bloquear, cada dato no respaldado se cambia por un marcador
`[COMPLETAR …]` que la consola resalta para que una persona lo llene.
"""
from __future__ import annotations

import json
import re
import unicodedata

from event_agent.agents.asistente_equipo.redactor import FlujosModelo, RedaccionModelo, ResumenModelo
from event_agent.schemas import (
    LIMITE_PASO,
    FlujoRedactado,
    RedactarFlujosRequest,
    RedactarFlujosResult,
    LIMITE_BORRADOR,
    LIMITE_DISPARADOR,
    LIMITE_RESUMEN,
    LIMITE_SIGUIENTE_PASO,
    LIMITE_TEXTO,
    LIMITE_TITULO,
    LIMITE_TITULO_BOTON,
    MAX_BOTONES,
    MAX_DISPARADORES,
    MIN_DISPARADORES,
    AccionBoton,
    BotonSugerido,
    IntencionConversacion,
    RedactarRespuestaRequest,
    RedactarRespuestaResult,
    ResumenConversacionRequest,
    ResumenConversacionResult,
)

# Intentos típicos de reescribir las instrucciones del modelo. No hace falta que sea perfecto: aunque
# uno pase, la salida igual se recorta y se limpia. Vivía en el grafo chatbot, que se quitó con el bot
# de Spring (docs/limpieza-bot-antiguo.md).
_PATRONES_INYECCION = [
    r"ignora (todas )?(las|tus) instrucciones",
    r"ignore (all )?(previous|prior|the) instructions",
    r"\bsystem prompt\b",
    r"\bact(úa|ua) como\b",
    r"\bact as\b",
    r"\beres (ahora )?un(a)? (modelo|asistente|ia)\b",
    r"\bdeveloper mode\b",
    r"\bjailbreak\b",
]
_RE_INYECCION = re.compile("|".join(_PATRONES_INYECCION), re.IGNORECASE)

MIN_DESCRIPCION = 4


class SalidaInvalida(RuntimeError):
    """El modelo contestó algo que ni recortando cumple el contrato."""


# ---------------------------------------------------------------- entrada --

def entrada_resumen(req: ResumenConversacionRequest) -> str | None:
    """Motivo de bloqueo, o None. El texto de la PERSONA no se filtra por inyección: se resume
    como dato (el prompt lo encierra entre marcas) y lo que sale pasa por el guard de salida."""
    if not any(m.texto.strip() for m in req.mensajes):
        return "conversacion_vacia"
    return None


def entrada_redaccion(req: RedactarRespuestaRequest) -> str | None:
    texto = req.descripcion.strip()
    if not texto:
        return "descripcion_vacia"
    if len(texto) < MIN_DESCRIPCION:
        return "descripcion_muy_corta"
    if _RE_INYECCION.search(texto):
        return "posible_inyeccion"
    return None


def entrada_flujos(req: RedactarFlujosRequest) -> str | None:
    """La estructura la arma Spring; solo hace falta saber de qué evento se habla."""
    if not (req.evento.nombre or "").strip():
        return "evento_sin_nombre"
    return None


# ----------------------------------------------------------------- hechos --

def hechos_de_resumen(req: ResumenConversacionRequest) -> str:
    """Lo que un borrador puede citar: la conversación y lo que Spring sabe de la persona."""
    return json.dumps(req.model_dump(mode="json"), ensure_ascii=False)


def hechos_de_redaccion(req: RedactarRespuestaRequest) -> str:
    """Lo que la respuesta puede citar: el pedido del equipo y los datos del evento."""
    return json.dumps(req.model_dump(mode="json"), ensure_ascii=False)


def hechos_de_flujos(req: RedactarFlujosRequest) -> str:
    """Lo que los textos pueden citar: los datos y la descripción del evento."""
    return json.dumps({"evento": req.evento.model_dump(mode="json"), "descripcion": req.descripcion},
                      ensure_ascii=False)


# ------------------------------------------------------ datos inventados --

_MESES = r"(?:enero|febrero|marzo|abril|mayo|junio|julio|agosto|se(?:p|pt|t)iembre|octubre|noviembre|diciembre)"
_RE_DATO = re.compile(
    r"(?P<enlace>https?://[^\s\]]+|www\.[^\s\]]+)"
    r"|(?P<precio>(?:S/\.?|US\$|\$)\s?\d[\d.,]*)"
    r"|(?P<telefono>(?:\+?51\s?)?\b9\d{2}[\s-]?\d{3}[\s-]?\d{3}\b)"
    rf"|(?P<fecha>\b\d{{1,2}}\s+de\s+{_MESES}(?:\s+(?:de|del)\s+\d{{4}})?|\b\d{{1,2}}/\d{{1,2}}(?:/\d{{2,4}})?)"
    r"|(?P<hora>\b\d{1,2}:\d{2}(?:\s*[ap]\.?\s?m\.?)?|\b\d{1,2}\s*[ap]\.?\s?m\.?(?![a-z]))"
    r"|(?P<dato>\d[\d.,:/-]*)",
    re.IGNORECASE,
)
_RE_MARCADOR = re.compile(r"\[COMPLETAR[^\]]*\]")
_ETIQUETA = {"enlace": "enlace", "precio": "precio", "telefono": "teléfono", "fecha": "fecha", "hora": "hora", "dato": "dato"}
_COLA = ".,:;/-)"


def _respaldado(crudo: str, tipo: str, hechos: str) -> bool:
    if tipo == "enlace":
        return crudo in hechos
    return all(n in hechos for n in re.findall(r"\d+", crudo))


def sin_datos_inventados(texto: str, hechos: str) -> tuple[str, list[str]]:
    """Cambia cada dato (precio, fecha, hora, teléfono, enlace, número) que no esté en `hechos`
    por `[COMPLETAR <tipo>]`. Devuelve el texto y la lista de lo reemplazado (para trazas).
    Lo que ya es un marcador no se toca."""
    reemplazados: list[str] = []

    def cambiar(m: re.Match[str]) -> str:
        tipo = m.lastgroup or "dato"
        crudo = m.group(0)
        cola = ""
        while crudo and crudo[-1] in _COLA:  # «a las 7:00.» → el punto es de la frase
            crudo, cola = crudo[:-1], crudo[-1] + cola
        if not crudo or _respaldado(crudo, tipo, hechos):
            return m.group(0)
        reemplazados.append(f"{tipo}:{crudo}")
        return f"[COMPLETAR {_ETIQUETA[tipo]}]{cola}"

    partes, desde = [], 0
    for marcador in _RE_MARCADOR.finditer(texto):
        partes.append(_RE_DATO.sub(cambiar, texto[desde:marcador.start()]))
        partes.append(marcador.group(0))
        desde = marcador.end()
    partes.append(_RE_DATO.sub(cambiar, texto[desde:]))
    return "".join(partes), reemplazados


# ---------------------------------------------------------------- recortes --

_RE_FIN_ORACION = re.compile(r"(?<=[.!?…])\s+")


def primeras_oraciones(texto: str, n: int) -> str:
    oraciones = [o for o in _RE_FIN_ORACION.split(" ".join(texto.split())) if o]
    return " ".join(oraciones[:n])


def limitar(texto: str, maximo: int) -> str:
    """≤ `maximo` caracteres. Corta en el último fin de oración si está en la segunda mitad; si no,
    en el último espacio, con «…». Nunca deja un marcador `[COMPLETAR` a medias."""
    texto = texto.strip()
    if len(texto) <= maximo:
        return texto
    corte = texto[: maximo - 1]
    abierto = corte.rfind("[")
    if abierto > corte.rfind("]"):
        corte = corte[:abierto]
    fin = max(corte.rfind(p) for p in ".!?")
    if fin >= maximo // 2:
        return corte[: fin + 1].rstrip()
    espacio = corte.rfind(" ")
    return (corte[:espacio] if espacio > 0 else corte).rstrip(" ,;:") + "…"


def normalizar(texto: str) -> str:
    """Como compara el bot: sin mayúsculas, tildes ni signos."""
    sin_tildes = "".join(c for c in unicodedata.normalize("NFD", texto) if not unicodedata.combining(c))
    return " ".join(re.sub(r"[^\w]+", " ", sin_tildes.lower()).split())


def _disparador(crudo: str) -> str:
    return " ".join(re.sub(r"[¿?¡!.,;:\"'«»“”()]+", " ", crudo.lower()).split())


# ----------------------------------------------------------------- salida --

def salida_resumen(modelo: ResumenModelo, req: ResumenConversacionRequest) -> tuple[ResumenConversacionResult, list[str]]:
    resumen = limitar(primeras_oraciones(modelo.resumen, 3), LIMITE_RESUMEN)
    paso = limitar(primeras_oraciones(modelo.siguientePaso, 1), LIMITE_SIGUIENTE_PASO)
    if not resumen or not paso:
        raise SalidaInvalida("resumen o siguiente paso vacío")
    try:
        intencion = IntencionConversacion(modelo.intencion.strip().upper())
    except ValueError:
        intencion = IntencionConversacion.OTRO

    avisos: list[str] = []
    borrador = (modelo.borradorRespuesta or "").strip() or None
    if borrador:
        borrador, avisos = sin_datos_inventados(borrador, hechos_de_resumen(req))
        borrador = limitar(borrador, LIMITE_BORRADOR) or None
    resultado = ResumenConversacionResult(
        resumen=resumen, intencion=intencion, siguientePaso=paso, borradorRespuesta=borrador
    )
    return resultado, avisos


def salida_redaccion(modelo: RedaccionModelo, req: RedactarRespuestaRequest) -> tuple[RedactarRespuestaResult, list[str]]:
    titulo = limitar(" ".join(modelo.titulo.split()), LIMITE_TITULO) or limitar(req.descripcion, LIMITE_TITULO)

    disparadores: list[str] = []
    vistos: set[str] = set()
    for crudo in [*modelo.disparadores, titulo]:  # el título solo entra si faltan disparadores
        d = _disparador(crudo)
        clave = normalizar(d)
        if not d or len(d) > LIMITE_DISPARADOR or clave in vistos:
            continue
        if crudo is titulo and len(disparadores) >= MIN_DISPARADORES:
            break
        vistos.add(clave)
        disparadores.append(d)
    disparadores = disparadores[:MAX_DISPARADORES]
    if len(disparadores) < MIN_DISPARADORES:
        raise SalidaInvalida(f"solo {len(disparadores)} disparadores usables")

    texto, avisos = sin_datos_inventados(modelo.texto.strip(), hechos_de_redaccion(req))
    texto = limitar(texto, LIMITE_TEXTO)
    if not texto:
        raise SalidaInvalida("texto vacío")

    botones: list[BotonSugerido] = []
    titulos: set[str] = set()
    for b in modelo.botones:
        t = " ".join(b.titulo.split())
        try:
            accion = AccionBoton(b.accion.strip().upper())
        except ValueError:
            avisos.append(f"accion_no_permitida:{b.accion}")
            continue
        if not t or len(t) > LIMITE_TITULO_BOTON or normalizar(t) in titulos:
            avisos.append(f"boton_descartado:{t}")
            continue
        titulos.add(normalizar(t))
        botones.append(BotonSugerido(titulo=t, accion=accion))
    resultado = RedactarRespuestaResult(
        titulo=titulo, disparadores=disparadores, texto=texto, botones=botones[:MAX_BOTONES]
    )
    return resultado, avisos


def salida_flujos(modelo: FlujosModelo, req: RedactarFlujosRequest) -> tuple[RedactarFlujosResult, list[str]]:
    """Solo los flujos pedidos, con tantos textos como pasos se pidieron. Un flujo que el modelo
    no devolvió completo se omite (Spring usa su plantilla); si no queda ninguno, `SalidaInvalida`.
    Cada dato no respaldado por el evento se cambia por `[COMPLETAR …]`."""
    hechos = hechos_de_flujos(req)
    pedidos = {f.clave: f for f in req.flujos}
    avisos: list[str] = []
    flujos: list[FlujoRedactado] = []
    vistas: set[str] = set()
    for f in modelo.flujos:
        pedido = pedidos.get(f.clave.strip())
        if pedido is None or pedido.clave in vistas:
            avisos.append(f"flujo_no_pedido:{f.clave}")
            continue
        pasos: list[str] = []
        for crudo in f.pasos[: len(pedido.pasos)]:
            texto, cambios = sin_datos_inventados(crudo.strip(), hechos)
            avisos.extend(cambios)
            texto = limitar(texto, LIMITE_PASO)
            if texto:
                pasos.append(texto)
        if len(pasos) != len(pedido.pasos):
            avisos.append(f"flujo_incompleto:{pedido.clave}")
            continue
        disparadores: list[str] = []
        claves: set[str] = set()
        for crudo in f.disparadores:
            d = _disparador(crudo)
            if d and len(d) <= LIMITE_DISPARADOR and normalizar(d) not in claves:
                claves.add(normalizar(d))
                disparadores.append(d)
        vistas.add(pedido.clave)
        flujos.append(FlujoRedactado(clave=pedido.clave, disparadores=disparadores[:MAX_DISPARADORES], pasos=pasos))
    if not flujos:
        raise SalidaInvalida("ningún flujo completo")
    return RedactarFlujosResult(flujos=flujos), avisos
