"""Barreras de «redactar flyer». Funciones puras: sin red, sin disco, sin modelo.

Comprueban lo que el CRM no puede arreglar después, o que el CRM rechazaría:

- los límites de FR-002, los mismos que `ContenidoFlyer` en Spring;
- ningún «¡» ni «!» y ninguna mención a la inteligencia artificial (FR-036);
- ningún teléfono, enlace, correo, @usuario ni QR (FR-029);
- ninguna fecha, hora ni sede, que pinta el sistema;
- ninguna cifra que no esté en la información del evento (FR-005, FR-006);
- con «El caso» sin caso verificable, ningún testimonio.

Lo que falla vuelve al modelo como pedido de corrección (entrevista de T020). El titular largo
no es una falla: se acorta aparte y, si no se puede, se avisa con `titularSobra` (FR-008).
"""
from __future__ import annotations

import re
import unicodedata
from dataclasses import dataclass

from event_agent.agents.asistente_equipo.guards import sin_datos_inventados
from event_agent.agents.redactar_flyer.modelo import FlyerModelo
from event_agent.schemas import (
    LIMITE_ACCION,
    LIMITE_ANTETITULO,
    LIMITE_BAJADA,
    LIMITE_PIE,
    LIMITE_PREGUNTA,
    LIMITE_PUNTO,
    LIMITE_TITULAR,
    MAX_ETIQUETAS,
    MAX_PUNTOS,
    AnguloFlyer,
    ContenidoFlyer,
    DiaFlyer,
    RedactarFlyerRequest,
)


@dataclass(frozen=True)
class Falla:
    codigo: str
    mensaje: str


_MESES = r"(?:enero|febrero|marzo|abril|mayo|junio|julio|agosto|se(?:p|pt|t)iembre|octubre|noviembre|diciembre)"
_DIAS = r"(?:lunes|martes|mi[eé]rcoles|jueves|viernes|s[aá]bado|domingo)"
_RE_FECHA = re.compile(
    rf"\b\d{{1,2}}\s+de\s+{_MESES}\b|\b{_DIAS}\s+\d{{1,2}}\b|\b\d{{1,2}}/\d{{1,2}}(?:/\d{{2,4}})?\b", re.IGNORECASE)
_RE_HORA = re.compile(r"\b\d{1,2}:\d{2}\b|\b\d{1,2}\s*(?:[ap]\.?\s?m\.?)(?![a-z])", re.IGNORECASE)
_RE_TELEFONO = re.compile(r"(?<![\w])\+?\d[\d\s\-().]{5,}\d(?![\w])")
_RE_CORREO = re.compile(r"[\w.+-]+@[\w-]+(?:\.[\w-]+)+")
_RE_USUARIO = re.compile(r"(?<![\w.@])@[a-z0-9_.]{2,}", re.IGNORECASE)
_RE_ENLACE = re.compile(r"https?://\S+|www\.\S+|\b[\w-]+\.(?:com|pe|org|net|io|app|link|ly)\b", re.IGNORECASE)
_RE_QR = re.compile(r"\bqr\b", re.IGNORECASE)
# «IA» y «AI» solo como palabra y en mayúsculas: «familia» o «día» no cuentan.
_RE_IA_SIGLAS = re.compile(r"\bIA\b|\bAI\b")
_RE_IA_NOMBRE = re.compile(r"inteligencia\s+artificial|\bchat\s?gpt\b", re.IGNORECASE)
_RE_TESTIMONIO = re.compile(r"[«“\"][^»”\"]{3,}[»”\"]|\btestimonio\b|\bnos cuenta\b|\bcuenta que\b", re.IGNORECASE)


def limpio(texto: str | None) -> str | None:
    """Como `ContenidoFlyer` en Spring: sin espacios de más; en blanco es null."""
    if texto is None:
        return None
    t = " ".join(unicodedata.normalize("NFC", texto).split())
    return t or None


def palabras(texto: str | None) -> int:
    t = limpio(texto)
    return 0 if t is None else len(t.split(" "))


def palabras_titular(m: FlyerModelo) -> int:
    return palabras(m.titular) + palabras(m.titular_acento)


def entrada(req: RedactarFlyerRequest) -> str | None:
    """Motivo para no llamar al modelo, o None."""
    if not req.evento.nombre.strip():
        return "sin_evento"
    return None


def contenido(m: FlyerModelo) -> ContenidoFlyer:
    """El contenido limpio, con los nombres del contrato. Solo tras pasar `revisar` sin fallas."""
    etiquetas = [e for e in (limpio(x) for x in (m.etiquetas or [])) if e]
    return ContenidoFlyer(
        antetitulo=limpio(m.antetitulo) or "",
        titular=limpio(m.titular) or "",
        titularAcento=limpio(m.titular_acento) or "",
        bajada=limpio(m.bajada) or "",
        pregunta=limpio(m.pregunta),
        etiquetas=etiquetas or None,
        puntos=[p for p in (limpio(x) for x in m.puntos) if p],
        accion=limpio(m.accion) or "",
        pie=limpio(m.pie),
        notaMargen=limpio(m.nota_margen),
    )


def sin_caso(m: FlyerModelo, req: RedactarFlyerRequest) -> bool:
    """Solo en «El caso». Sin información del evento no puede haber caso, diga lo que diga el modelo."""
    if req.angulo is not AnguloFlyer.CASO:
        return False
    return m.sin_caso or not any(t.strip() for t in req.evento.info)


def _campos(m: FlyerModelo) -> dict[str, str]:
    campos = {
        "antetitulo": m.antetitulo, "titular": m.titular, "titularAcento": m.titular_acento, "bajada": m.bajada,
        "pregunta": m.pregunta, "accion": m.accion, "pie": m.pie, "notaMargen": m.nota_margen,
    }
    for i, e in enumerate(m.etiquetas or []):
        campos[f"etiquetas[{i}]"] = e
    for i, p in enumerate(m.puntos):
        campos[f"puntos[{i}]"] = p
    return {k: limpio(v) for k, v in campos.items() if limpio(v)}


def _plano(texto: str) -> str:
    """Minúsculas y sin tildes, para buscar una sede como la escriba el modelo."""
    sin_tildes = "".join(c for c in unicodedata.normalize("NFD", texto) if unicodedata.category(c) != "Mn")
    return " ".join(sin_tildes.lower().split())


def contacto_fecha_o_sede(texto: str, dias: list[DiaFlyer]) -> list[Falla]:
    """Lo que la imagen nunca lleva: teléfonos, enlaces, correos, @usuarios y QR (FR-029), y las
    fechas, horas y sedes, que pinta el sistema. También lo usa «corregir flyer» sobre lo que pide
    la persona, para no llamar al modelo por algo que no se puede (T063)."""
    fallas: list[Falla] = []
    if any(p.search(texto) for p in (_RE_TELEFONO, _RE_CORREO, _RE_USUARIO, _RE_ENLACE, _RE_QR)):
        fallas.append(Falla("contacto", "Quita los teléfonos, enlaces, correos, @usuarios y QR: para actuar está el botón."))
    if _RE_FECHA.search(texto) or _RE_HORA.search(texto):
        fallas.append(Falla("fecha_u_hora", "Quita las fechas y horas: el sistema las pinta en su propia fila."))
    sedes = {_plano(d.sede) for d in dias if d.sede and len(_plano(d.sede)) >= 5}
    plano = _plano(texto)
    if any(re.search(rf"(?<![a-z0-9]){re.escape(s)}(?![a-z0-9])", plano) for s in sedes):
        fallas.append(Falla("sede", "Quita la sede: el sistema la pinta en su propia fila."))
    return fallas


def revisar(m: FlyerModelo, req: RedactarFlyerRequest) -> list[Falla]:
    """Todo lo que impide usar la propuesta, con un mensaje que el modelo entienda para corregirlo."""
    fallas: list[Falla] = []

    def largo(codigo: str, nombre: str, texto: str | None, maximo: int, obligatorio: bool = True) -> None:
        t = limpio(texto)
        if t is None:
            if obligatorio:
                fallas.append(Falla(f"falta_{codigo}", f"Falta {nombre}."))
            return
        if len(t) > maximo:
            fallas.append(Falla(f"largo_{codigo}", f"{nombre} admite hasta {maximo} caracteres y tiene {len(t)}: acórtalo."))

    largo("antetitulo", "el antetítulo", m.antetitulo, LIMITE_ANTETITULO)
    if limpio(m.antetitulo) and not 2 <= palabras(m.antetitulo) <= 3:
        fallas.append(Falla("palabras_antetitulo", "El antetítulo son 2 o 3 palabras."))
    largo("titular", "la primera mitad del titular", m.titular, LIMITE_TITULAR)
    largo("titularAcento", "la segunda mitad del titular", m.titular_acento, LIMITE_TITULAR)
    largo("bajada", "la bajada", m.bajada, LIMITE_BAJADA)
    largo("pregunta", "la pregunta", m.pregunta, LIMITE_PREGUNTA, obligatorio=False)
    etiquetas = [e for e in (limpio(x) for x in (m.etiquetas or [])) if e]
    if len(etiquetas) > MAX_ETIQUETAS:
        fallas.append(Falla("etiquetas", f"Las etiquetas son {MAX_ETIQUETAS} como mucho."))
    if any(palabras(e) != 1 for e in etiquetas):
        fallas.append(Falla("etiqueta_palabras", "Cada etiqueta es una sola palabra."))
    puntos = [p for p in (limpio(x) for x in m.puntos) if p]
    if not 1 <= len(puntos) <= MAX_PUNTOS:
        fallas.append(Falla("puntos", f"Los puntos son 1 o {MAX_PUNTOS}."))
    for i, p in enumerate(puntos):
        if len(p) > LIMITE_PUNTO:
            fallas.append(Falla("largo_punto", f"El punto {i + 1} admite hasta {LIMITE_PUNTO} caracteres y tiene {len(p)}."))
    largo("accion", "el botón", m.accion, LIMITE_ACCION)
    largo("pie", "el pie", m.pie, LIMITE_PIE, obligatorio=False)
    if limpio(m.nota_margen) and not 3 <= palabras(m.nota_margen) <= 5:
        fallas.append(Falla("palabras_nota", "La nota al margen son de 3 a 5 palabras."))

    campos = _campos(m)
    todo = " \n ".join(campos.values())
    if "!" in todo or "¡" in todo:
        fallas.append(Falla("exclamacion", "Quita los signos de exclamación («¡» y «!»)."))
    if _RE_IA_SIGLAS.search(todo) or _RE_IA_NOMBRE.search(todo):
        fallas.append(Falla("menciona_ia", "No menciones la inteligencia artificial."))

    fallas += contacto_fecha_o_sede(todo, req.dias)

    hechos = "\n".join([req.evento.nombre, req.marca.nombre, req.ponente or "", *req.evento.info])
    _, inventados = sin_datos_inventados(todo, hechos)
    cifras = [d.split(":", 1)[1] for d in inventados if d.split(":", 1)[0] in ("dato", "precio")]
    if cifras:
        fallas.append(Falla("cifra_inventada", "Estas cifras no están en la información del evento, quítalas: "
                            + ", ".join(cifras) + "."))

    if sin_caso(m, req) and _RE_TESTIMONIO.search(todo):
        fallas.append(Falla("testimonio_sin_caso", "No hay un caso verificable en la información del evento: quita el "
                            "testimonio y escribe por el mecanismo."))
    return fallas
