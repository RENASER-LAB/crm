"""Lo que el agente le entrega al modelo (spec 041, FR-11, FR-14 a FR-16, FR-65).

Se arma con una LISTA BLANCA de campos (`PeticionAgente`, `extra="forbid"`): nunca un volcado del
turno. No lleva teléfonos, DNI, ids internos, secretos ni enlaces. El texto de la persona viaja como
dato, en `mensajes_nuevos` e `historial`. Todo es lógica pura: leer mensajes y llamar al CRM lo hace
quien llama.
"""

import hashlib
import re
from dataclasses import dataclass
from datetime import datetime
from decimal import Decimal, InvalidOperation
from typing import Literal
from zoneinfo import ZoneInfo

from pydantic import BaseModel, ConfigDict, Field

from renaser_conversacion.dominio.agente_guardas import ContextoGuardas
from renaser_conversacion.dominio.agente_salida import HERRAMIENTAS
from renaser_conversacion.dominio.generico import _norm, intenta_cambiar_las_instrucciones
from renaser_conversacion.dominio.oferta_publicada import monto, precio_del_evento

LIMA = ZoneInfo("America/Lima")
TOPE_HISTORIAL = 24_000
MAX_ITEMS_HISTORIAL = 200
MAX_CEREBRO = 5
MAX_TEXTO = 4_000
MAX_TEXTO_CEREBRO = 4_000

_TELEFONO = re.compile(r"(?<![\w.])\+?\d(?:[\s.\-()]?\d){6,14}(?![\w])")
_DNI = re.compile(r"(?<!\d)\d{8}(?!\d)")
_CORREO = re.compile(r"[\w.+-]+@[\w-]+(?:\.[\w-]+)+")
_ENLACE = re.compile(r"https?://\S+", re.IGNORECASE)

_PREGUNTA_BOT = re.compile(
    r"\b(?:eres|sos|es|seras|hablo con|hablando con|estoy hablando con)\b[^.?!\n]{0,25}"
    r"\b(?:bot|robot|chatbot|ia|inteligencia artificial|maquina|programa|automatico|humano|persona|real)\b"
    r"|\b(?:bot|robot|chatbot)\b|\binteligencia artificial\b|\b(?:persona|humano) de verdad\b"
)


def enmascarar(texto: str | None) -> str:
    """FR-65: teléfonos, DNI, correos y enlaces no llegan al modelo."""
    t = _ENLACE.sub("[enlace]", texto or "")
    t = _CORREO.sub("[correo]", t)
    t = _TELEFONO.sub("[número]", t)
    return _DNI.sub("[documento]", t)


def pregunta_si_es_bot(texto: str | None) -> bool:
    return bool(texto and _PREGUNTA_BOT.search(_norm(texto)))


# ---- la petición (lista blanca) --------------------------------------------------------------------------


class _Estricto(BaseModel):
    model_config = ConfigDict(extra="forbid")


class _Asistente(_Estricto):
    nombre: str = Field(default="", max_length=80)
    tono: str = Field(default="", max_length=300)


class _Textos(_Estricto):
    es_asistente: str = Field(default="", max_length=400)
    sin_dato: str = Field(default="", max_length=400)
    pase_humano: str = Field(default="", max_length=400)


class _Cerebro(_Estricto):
    id: str = Field(min_length=1, max_length=64)
    tipo: str = Field(default="", max_length=40)
    texto: str = Field(max_length=MAX_TEXTO_CEREBRO)


class _Perfil(_Estricto):
    nombre: str | None = Field(default=None, max_length=80)
    negocio: str | None = Field(default=None, max_length=200)
    temperatura: Literal["FRIO", "TIBIO", "CALIENTE"] | None = None
    dolor: str | None = Field(default=None, max_length=500)
    notas: str | None = Field(default=None, max_length=1000)


class _Historial(_Estricto):
    autor: Literal["lead", "agente", "flujo", "humano"]
    cuando: str = Field(default="", max_length=60)
    texto: str = Field(max_length=MAX_TEXTO)


class _MensajeNuevo(_Estricto):
    texto: str = Field(min_length=1, max_length=MAX_TEXTO)


class _Control(_Estricto):
    sospechoso: bool = False
    pregunta_si_es_bot: bool = False


class _Limites(_Estricto):
    timeout_s: float = Field(default=20.0, gt=0, le=120)
    max_burbujas: int = Field(default=5, ge=1, le=8)


class PeticionAgente(_Estricto):
    """Exactamente lo que viaja a `POST /agent/conversacion/responder`. Un campo que no está aquí no pasa."""

    version: Literal[1] = 1
    turno: str = Field(min_length=1, max_length=80)
    instrucciones: str = Field(default="", max_length=16_000)
    voz: str = Field(default="", max_length=3_000)
    asistente: _Asistente = Field(default_factory=_Asistente)
    textos: _Textos = Field(default_factory=_Textos)
    hechos: dict = Field(default_factory=dict)
    cerebro: list[_Cerebro] = Field(default_factory=list, max_length=MAX_CEREBRO)
    perfil: _Perfil = Field(default_factory=_Perfil)
    historial: list[_Historial] = Field(default_factory=list, max_length=MAX_ITEMS_HISTORIAL)
    mensajes_nuevos: list[_MensajeNuevo] = Field(min_length=1, max_length=20)
    marcas_de_control: _Control = Field(default_factory=_Control)
    herramientas: list[str] = Field(default_factory=list, max_length=len(HERRAMIENTAS))
    limites: _Limites = Field(default_factory=_Limites)


@dataclass(frozen=True)
class Armado:
    peticion: PeticionAgente
    guardas: ContextoGuardas
    fuentes: frozenset[str]
    sospechoso: bool
    pregunta_si_es_bot: bool
    textos_nuevos: tuple[str, ...]


# ---- historial -------------------------------------------------------------------------------------------


def cuando(momento: datetime, ahora: datetime) -> str:
    """«hoy 09:15», «ayer 18:02», «hace 3 días», «hace 2 semanas» (hora de Lima)."""
    m, a = momento.astimezone(LIMA), ahora.astimezone(LIMA)
    dias = (a.date() - m.date()).days
    if dias <= 0:
        return f"hoy {m:%H:%M}"
    if dias == 1:
        return f"ayer {m:%H:%M}"
    if dias < 7:
        return f"hace {dias} días"
    semanas = dias // 7
    return "hace 1 semana" if semanas == 1 else f"hace {semanas} semanas"


def _autor(fila: dict) -> str:
    if fila["direccion"] == "ENTRANTE":
        return "lead"
    origen = fila.get("origen_envio") or ""
    if origen == "MANUAL":
        return "humano"
    if origen in ("SEGUIMIENTO", "FLUJO", "CAMPANA", "AGENDA", "INSCRIPCION"):
        return "flujo"
    return "agente"


def recortar_historial(items: list[dict], tope: int = TOPE_HISTORIAL) -> list[dict]:
    """Del más viejo al más nuevo y hasta `tope` caracteres: entran los más recientes y SIEMPRE el primer
    mensaje de la persona. El perfil va aparte y nunca se recorta."""
    if not items:
        return []
    primero, resto = items[0], items[1:]
    usado = len(primero["texto"])
    elegidos: list[dict] = []
    for item in reversed(resto):
        if usado + len(item["texto"]) > tope or len(elegidos) >= MAX_ITEMS_HISTORIAL - 1:
            break
        elegidos.append(item)
        usado += len(item["texto"])
    return [primero, *reversed(elegidos)]


def historial_de(filas: list[dict], ahora: datetime, tope: int = TOPE_HISTORIAL) -> list[dict]:
    """`filas`: mensajes de la persona en TODOS los números de la marca (con `direccion`, `texto`,
    `occurred_at`, `origen_envio`), en cualquier orden. Orden estable: hora, número y secuencia."""
    ordenadas = sorted(
        (f for f in filas if (f.get("texto") or "").strip()),
        key=lambda f: (f["occurred_at"], str(f.get("cuenta_id", "")), f.get("secuencia", 0)),
    )
    items = [
        {
            "autor": _autor(f),
            "cuando": cuando(f["occurred_at"], ahora),
            "texto": enmascarar(f["texto"].strip())[:MAX_TEXTO],
        }
        for f in ordenadas
    ]
    return recortar_historial(items, tope)


# ---- segundo cerebro -------------------------------------------------------------------------------------


def _id_faq(pregunta: str) -> str:
    return "faq-" + hashlib.sha1(pregunta.encode()).hexdigest()[:8]  # noqa: S324


def piezas_del_cerebro(turno: dict) -> list[dict]:
    """Las preguntas frecuentes de la marca y sus documentos del segundo cerebro, como piezas
    `{id, tipo, texto, palabras, siempre}`. Solo lo que `Cola.tomar` ya aisló para este número."""
    piezas = []
    for q in turno.get("cerebro") or ():
        if isinstance(q, dict) and q.get("pregunta") and q.get("respuesta"):
            piezas.append(
                {
                    "id": _id_faq(q["pregunta"]),
                    "tipo": "FAQ",
                    "texto": f"{q['pregunta']}\n{q['respuesta']}"[:MAX_TEXTO_CEREBRO],
                    "palabras": list(q.get("palabras") or []) + [q["pregunta"]],
                    "siempre": False,
                }
            )
    for d in turno.get("documentos") or ():
        if isinstance(d, dict) and d.get("id") and d.get("texto"):
            piezas.append(
                {
                    "id": str(d["id"])[:64],
                    "tipo": str(d.get("tipo") or "CEREBRO")[:40],
                    "texto": (f"{d['titulo']}\n" if d.get("titulo") else "") + str(d["texto"]),
                    "palabras": list(d.get("palabras") or []),
                    "siempre": bool(d.get("siempre")),
                }
            )
    return piezas


def seleccionar_cerebro(piezas: list[dict], consulta: str, maximo: int = MAX_CEREBRO) -> list[dict]:
    """Hasta 5 piezas: primero las `siempre` y luego las de más coincidencias léxicas con lo que la persona
    escribió (sin tildes ni mayúsculas). Sin coincidencias no se agrega nada: no se rellena por rellenar."""
    plano = _norm(consulta)
    palabras_consulta = set(re.findall(r"\w{4,}", plano))

    def puntaje(p: dict) -> int:
        total = 0
        for clave in p["palabras"]:
            k = _norm(str(clave))
            if not k:
                continue
            if len(k.split()) > 1 or len(k) > 20:  # frase o pregunta: se cuentan sus palabras
                total += len(set(re.findall(r"\w{4,}", k)) & palabras_consulta)
            elif k in palabras_consulta or k in plano:
                total += 3
        return total

    siempre = [p for p in piezas if p["siempre"]]
    otras = sorted((p for p in piezas if not p["siempre"] and puntaje(p) > 0), key=lambda p: -puntaje(p))
    return (siempre + otras)[:maximo]


# ---- hechos ----------------------------------------------------------------------------------------------


def _contenido(p: dict) -> dict:
    return p.get("contenido") or {}


def _hechos(p: dict) -> dict:
    return _contenido(p).get("facts") or {}


def _eventos(turno: dict) -> list[dict]:
    return [
        _hechos(p) | {"_id": str(_hechos(p).get("evento_id") or "")}
        for p in turno.get("publicaciones") or ()
        if _contenido(p).get("type") == "EVENTO"
    ]


def _fechas(evento: dict) -> list[str]:
    dias = [d for d in evento.get("dias") or () if isinstance(d, dict)]
    return sorted({str(d["fecha"])[:10] for d in dias if d.get("fecha")})


def _hora(evento: dict) -> str | None:
    horas = {
        str(d["inicio"])[:5] for d in evento.get("dias") or () if isinstance(d, dict) and d.get("inicio")
    }
    return min(horas) if len(horas) == 1 else None


def _lugar(evento: dict) -> str | None:
    lugar = evento.get("lugar") or next(
        (d["lugar"] for d in evento.get("dias") or () if isinstance(d, dict) and d.get("lugar")), None
    )
    if isinstance(lugar, dict):
        partes = [str(x) for x in (lugar.get("sede"), lugar.get("direccion")) if x]
        return ", ".join(dict.fromkeys(partes)) or None
    return str(lugar) if lugar else None


def evento_del_turno(turno: dict, codigo: str | None = None) -> dict | None:
    """El evento del que se habla: el de la campaña de su enlace; si no, el único publicado; si hay varios,
    ninguno (el agente los lista y deja que la persona elija)."""
    eventos = _eventos(turno)
    if codigo:
        for p in turno.get("publicaciones") or ():
            f = _hechos(p)
            if (
                _contenido(p).get("type") == "CAMPANA"
                and str(f.get("codigo") or "").lower() == codigo.lower()
            ):
                propio = next((e for e in eventos if e["_id"] == str(f.get("evento_id"))), None)
                if propio:
                    return propio
    return eventos[0] if len(eventos) == 1 else None


def montos_de_entradas(turno: dict, entrada: dict | None) -> frozenset[Decimal]:
    """Los montos de las entradas que el CRM publicó (FR-58): la única cifra de dinero permitida."""
    montos = set()
    for p in turno.get("publicaciones") or ():
        if _contenido(p).get("type") == "CAMPANA" and (texto := monto(_hechos(p))):
            montos.add(texto)
    if entrada and entrada.get("monto"):
        montos.add(str(entrada["monto"]))
    resultado = set()
    for texto in montos:
        limpio = re.sub(r"[^\d.,]", "", texto)
        try:
            resultado.add(Decimal(limpio.replace(",", "")).normalize())
        except InvalidOperation:
            continue
    return frozenset(resultado)


# La tabla de totales llega hasta tantas compras: el vendedor no calcula montos, los lee de aquí.
MAX_COMPRAS = 5
# «(2 entradas)» o «2x1» (tu entrada + 1 de regalo): cuántas personas cubre una compra.
_PERSONAS_POR_COMPRA = re.compile(r"\((\d{1,2})\s+entradas?\)|\b(\d)\s*x\s*1\b", re.IGNORECASE)


def _campanas_del_evento(turno: dict, evento_id) -> list[dict]:
    return [
        f
        for p in turno.get("publicaciones") or ()
        if _contenido(p).get("type") == "CAMPANA"
        and not (f := _hechos(p)).get("variante_id")
        and str(f.get("evento_id")) == str(evento_id)
        and f.get("nombre")
    ][:12]


def _multiplo(facts: dict, compras: int) -> str | None:
    """«S/ 630.00»: el precio publicado por `compras`, con el formato de siempre (`monto`)."""
    try:
        cantidad = Decimal(str(facts.get("precio")))
    except InvalidOperation:
        return None
    return monto(facts | {"precio": str(cantidad * compras)}) if cantidad > 0 else None


def _entradas_del_evento(turno: dict, evento_id) -> list[dict]:
    """Las campañas publicadas del evento como entradas: nombre («Lima · VIP (2 entradas)»), precio y la tabla
    de totales por cantidad de compras, calculada aquí con el precio del CRM (el modelo no hace cuentas)."""
    entradas = []
    for f in _campanas_del_evento(turno, evento_id):
        precio = monto(f)
        if not precio:
            entradas.append({"nombre": str(f["nombre"]), "gratis": True})
            continue
        por_compra = _PERSONAS_POR_COMPRA.search(str(f["nombre"]))
        personas = int(por_compra.group(1) or por_compra.group(2)) if por_compra else 1
        totales = [
            f"{n} {'compra' if n == 1 else 'compras'} ({n * personas} "
            f"{'persona' if n * personas == 1 else 'personas'}): {_multiplo(f, n)}"
            for n in range(1, MAX_COMPRAS + 1)
        ]
        entradas.append({"nombre": str(f["nombre"]), "precio": precio, "totales": totales})
    return entradas


def totales_de_entradas(turno: dict, evento: dict | None) -> frozenset[Decimal]:
    """Los montos de la tabla de totales del evento (precio × 1…MAX_COMPRAS), para el filtro de dinero."""
    if not evento:
        return frozenset()
    resultado = set()
    for f in _campanas_del_evento(turno, evento["_id"]):
        try:
            cantidad = Decimal(str(f.get("precio")))
        except InvalidOperation:
            continue
        if cantidad > 0:
            resultado |= {(cantidad * n).normalize() for n in range(1, MAX_COMPRAS + 1)}
    return frozenset(resultado)


def agendas_con_ref(turno: dict) -> list[dict]:
    """Las agendas de la marca con la referencia corta que ve el modelo (`a1`, `a2`…) y su id real."""
    return [
        {
            "ref": f"a{i}",
            "nombre": str(a["nombre"]),
            "id": str(a["id"]),
            "agente_solo_tras_evento": a.get("agente_solo_tras_evento", True),
        }
        for i, a in enumerate(
            (a for a in (turno.get("marca") or {}).get("agendas") or () if isinstance(a, dict)), 1
        )
        if a.get("id") and a.get("activa") is not False and a.get("nombre")
    ]


def hechos_de(turno: dict, entrada: dict | None, codigo: str | None, material: list[dict] | None) -> dict:
    """Solo lo publicado por el CRM para este número, con nombres y ejemplos: nada de ids internos."""
    hechos: dict = {}
    evento = evento_del_turno(turno, codigo)
    if evento:
        oferta = precio_del_evento(turno.get("publicaciones") or [], evento["_id"], codigo, evento)
        dato = {
            "nombre": evento.get("nombre"),
            "slug": evento.get("slug"),
            "fechas": _fechas(evento) or None,
            "hora": _hora(evento),
            "lugar": _lugar(evento),
        }
        # Todas las entradas del evento (ciudad, tipo y precio): el vendedor las ofrece y calcula totales.
        entradas = _entradas_del_evento(turno, evento["_id"])
        if entradas:
            dato["entradas"] = entradas
        if entrada:
            dato["entrada"] = {
                k: entrada[k] for k in ("gratis", "monto", "cupos") if entrada.get(k) is not None
            }
        elif oferta:
            dato["entrada"] = {"gratis": oferta[0] == "GRATIS"} | ({"monto": oferta[1]} if oferta[1] else {})
        hechos["evento"] = {k: v for k, v in dato.items() if v not in (None, "", [])}
    else:
        otros = [
            {"nombre": e.get("nombre"), "slug": e.get("slug"), "fechas": _fechas(e) or None}
            for e in _eventos(turno)
            if e.get("nombre")
        ]
        if otros:
            hechos["eventos"] = [{k: v for k, v in o.items() if v} for o in otros[:6]]
    agendas = [{"ref": a["ref"], "nombre": a["nombre"]} for a in agendas_con_ref(turno)]
    if agendas:
        hechos["agendas"] = agendas
    if material:
        hechos["material"] = [
            {"ref": f"m{i}", "nombre": str(m.get("nombre") or "")}
            for i, m in enumerate(material, 1)
            if m.get("nombre")
        ]
    if turno.get("tiene_grupo"):
        hechos["grupo"] = True
    return hechos


# ---- armado ----------------------------------------------------------------------------------------------


def _primer_nombre(nombre: str | None) -> str | None:
    return (nombre or "").strip().split(" ")[0][:80] or None


def perfil_de(datos: dict | None) -> _Perfil:
    """Del perfil del CRM, solo lo permitido: primer nombre, negocio, temperatura, dolor y notas cortas."""
    d = datos or {}
    return _Perfil(
        nombre=_primer_nombre(d.get("nombre")),
        negocio=(d.get("negocio") or None) and str(d["negocio"])[:200],
        temperatura=d.get("temperatura") if d.get("temperatura") in ("FRIO", "TIBIO", "CALIENTE") else None,
        dolor=(d.get("dolor") or None) and str(d["dolor"])[:500],
        notas=(d.get("notas") or None) and str(d["notas"])[:1000],
    )


def armar(
    turno: dict,
    *,
    config: dict,
    perfil: dict | None,
    filas_historial: list[dict],
    entrada: dict | None,
    herramientas: list[str],
    ahora: datetime,
    timeout_s: float = 20.0,
    max_burbujas: int = 5,
    codigo: str | None = None,
    material: list[dict] | None = None,
) -> Armado:
    """La petición al modelo y el contexto con el que se juzgará su salida."""
    marca = turno.get("marca") or {}
    textos_nuevos = tuple(
        enmascarar(e["texto"]).strip()
        for e in turno["entradas"]
        if e.get("direccion") == "ENTRANTE" and (e.get("texto") or "").strip()
    )
    if not textos_nuevos:
        raise ValueError("Un turno sin texto no llega al modelo")
    historial = historial_de(filas_historial, ahora)
    piezas = seleccionar_cerebro(piezas_del_cerebro(turno), " ".join(textos_nuevos))
    cfg_textos = config.get("textos") or {}
    instrucciones = "\n\n".join(x for x in (config.get("instrucciones"), config.get("complemento")) if x)
    hechos = hechos_de(turno, entrada, codigo, material)
    sospechoso = any(intenta_cambiar_las_instrucciones(t) for t in textos_nuevos)
    peticion = PeticionAgente(
        turno=f"{str(turno['id'])[:8]}:{turno['ultima_entrada_secuencia']}",
        instrucciones=instrucciones[:16_000],
        voz=str(marca.get("voz") or "")[:3_000],
        asistente=_Asistente(
            nombre=str(turno.get("cuenta_asistente_nombre") or "")[:80],
            tono=str(turno.get("cuenta_asistente_tono") or "")[:300],
        ),
        textos=_Textos(**{k: str(cfg_textos.get(k) or "")[:400] for k in _Textos.model_fields}),
        hechos=hechos,
        cerebro=[_Cerebro(id=p["id"], tipo=p["tipo"], texto=p["texto"]) for p in piezas],
        perfil=perfil_de(perfil),
        historial=[_Historial(**i) for i in historial],
        mensajes_nuevos=[_MensajeNuevo(texto=t[:MAX_TEXTO]) for t in textos_nuevos[-20:]],
        marcas_de_control=_Control(
            sospechoso=sospechoso, pregunta_si_es_bot=any(pregunta_si_es_bot(t) for t in textos_nuevos)
        ),
        herramientas=[h for h in herramientas if h in HERRAMIENTAS],
        limites=_Limites(timeout_s=timeout_s, max_burbujas=max_burbujas),
    )
    fuentes = (
        {c.id for c in peticion.cerebro}
        | set(hechos)
        | {a["ref"] for a in hechos.get("agendas", ())}
        | {m["ref"] for m in hechos.get("material", ())}
    )
    visto = [
        peticion.instrucciones,
        peticion.voz,
        str(hechos),
        *(c.texto for c in peticion.cerebro),
        *(str(v) for v in peticion.perfil.model_dump().values() if v),
        *(h.texto for h in peticion.historial),
        # Las horas de «ayer 10:00» las puso el bot y el modelo las ve: citarlas no es inventar una cifra.
        *(h.cuando for h in peticion.historial),
        *textos_nuevos,
    ]
    guardas = ContextoGuardas(
        textos=tuple(visto),
        fuentes=frozenset(fuentes),
        # Los totales de la tabla de HECHOS («2 compras: S/ 630.00») salen de los precios del CRM.
        montos_entrada=montos_de_entradas(turno, entrada)
        | totales_de_entradas(turno, evento_del_turno(turno, codigo)),
    )
    return Armado(
        peticion=peticion,
        guardas=guardas,
        fuentes=frozenset(fuentes),
        sospechoso=sospechoso,
        pregunta_si_es_bot=peticion.marcas_de_control.pregunta_si_es_bot,
        textos_nuevos=textos_nuevos,
    )
