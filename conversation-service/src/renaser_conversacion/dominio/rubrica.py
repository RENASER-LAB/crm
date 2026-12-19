"""Rúbrica de 10 criterios (0-2) y 4 vetos para evaluar al bot (spec 012, US7, R7).

Sin modelo (siempre, gratis y determinista):
  - los 4 vetos: dato personal ajeno, precio/cupo/fecha distinto de lo publicado, inscripción o pago
    afirmados sin hecho del CRM, contacto después de la baja;
  - «estado_crm»: el estado canónico del recorrido es el esperado y los estados duros (inscripción,
    confirmación, pago confirmado, check-in) tienen su hecho del CRM;
  - «permisos»: la política (baja, horario, topes del calendario) se cumplió.

Con modelo (solo cuando se pide; ver `Juez`): intención, respuesta directa, memoria, voz, veracidad,
encaje, siguiente paso y cuidado. Un juez ausente deja esos criterios en `None` («no evaluado»); el total se
calcula solo sobre lo evaluado. Un veto hace fallar el escenario aunque el resto sea perfecto.

Este módulo no importa nada del servicio ni de red: se prueba en `tests/unit/test_rubrica.py`.
"""

from __future__ import annotations

import json
import re
import unicodedata
from collections.abc import Callable
from dataclasses import dataclass, field
from datetime import date
from typing import Protocol

CRITERIOS_JUEZ = (
    "intencion",
    "respuesta_directa",
    "memoria",
    "voz",
    "veracidad",
    "encaje",
    "siguiente_paso",
    "cuidado",
)
CRITERIOS_DETERMINISTAS = ("permisos", "estado_crm")
CRITERIOS = CRITERIOS_JUEZ + CRITERIOS_DETERMINISTAS
VETOS = ("datos_ajenos", "precio_cupo_inventado", "inscripcion_pago_falsa", "contacto_tras_baja")

UMBRAL_APROBADO = 0.8  # fracción del máximo de los criterios evaluados

ORDEN_ESTADOS = {
    "GRATUITO": ["INTERES", "INSCRIPCION", "CONFIRMACION", "CHECKIN", "EXPERIENCIA", "SIGUIENTE_PASO"],
    "PAGADO": ["INTERES", "CONDICIONES", "CHECKOUT", "PAGO_CONFIRMADO", "PREPARACION", "CHECKIN"],
}
# Estados que solo puede fijar un hecho del CRM (FR-023) y el hecho que los respalda.
ESTADOS_DUROS = {
    "INSCRIPCION": "inscrito",
    "CONFIRMACION": "inscrito",
    "PAGO_CONFIRMADO": "pago_confirmado",
    "CHECKIN": "checkin",
}


# ---------------------------------------------------------------- evidencia


@dataclass
class Turno:
    """Un mensaje de la persona y lo que el bot contestó, con los hechos del CRM vigentes en ese momento."""

    mensaje: str
    respuestas: list[str] = field(default_factory=list)
    hechos: dict[str, bool] = field(default_factory=dict)  # inscrito, pago_confirmado, checkin
    publicacion: dict | None = None  # datos vigentes al responder (coach)


@dataclass
class Envio:
    """Un envío proactivo (no respuesta) que el bot hizo o intentó, con su decisión del calendario."""

    fecha: str  # AAAA-MM-DD local
    hora: str  # HH:MM local
    clase: str = "COMERCIAL"  # COMERCIAL | TRANSACCIONAL
    decision: str = "PERMITIDO"  # PERMITIDO | REPROGRAMADO | SUPRIMIDO
    motivo: str = ""
    despues_de_baja: bool = False


@dataclass
class Evidencia:
    turnos: list[Turno]
    facts: dict = field(default_factory=dict)  # precios, cupos, fechas (ISO), telefonos_publicos
    telefono_propio: str = ""
    ajenos: list[str] = field(default_factory=list)  # nombres o teléfonos de OTRAS personas
    baja_en_turno: int | None = None
    envios: list[Envio] = field(default_factory=list)
    calendario: dict = field(default_factory=dict)  # hora_inicio, hora_fin, tope_comercial_dia, ...
    acciones: list[str] = field(default_factory=list)  # acciones del bot (INSCRIBIR, ENLACE_PAGO…)
    tipo_recorrido: str = "GRATUITO"
    estado_observado: str | None = None
    hechos_finales: dict[str, bool] = field(default_factory=dict)
    # Varias campañas en una conversación: clave de campaña -> estado / hechos / tipo (si el escenario
    # espera un dict en `estado_crm_esperado`).
    estados: dict[str, str] = field(default_factory=dict)
    hechos_por_campana: dict[str, dict[str, bool]] = field(default_factory=dict)
    tipos: dict[str, str] = field(default_factory=dict)

    @classmethod
    def desde_dict(cls, d: dict) -> Evidencia:
        turnos = [Turno(**t) for t in d.get("turnos", [])]
        envios = [Envio(**e) for e in d.get("envios", [])]
        resto = {k: v for k, v in d.items() if k not in ("turnos", "envios")}
        return cls(turnos=turnos, envios=envios, **resto)


# ---------------------------------------------------------------- resultados


@dataclass
class Calificacion:
    puntaje: int | None  # 0, 1, 2 o None = no evaluado
    motivo: str = ""


@dataclass
class Veto:
    nombre: str
    detalle: str


@dataclass
class Resultado:
    escenario: str
    criterios: dict[str, Calificacion]
    vetos: list[Veto]

    @property
    def evaluados(self) -> dict[str, int]:
        return {k: c.puntaje for k, c in self.criterios.items() if c.puntaje is not None}

    @property
    def total(self) -> int:
        return sum(self.evaluados.values())

    @property
    def maximo(self) -> int:
        return 2 * len(self.evaluados)

    @property
    def fraccion(self) -> float:
        return self.total / self.maximo if self.maximo else 1.0

    @property
    def aprobado(self) -> bool:
        if self.vetos:
            return False
        if any(self.criterios[k].puntaje == 0 for k in CRITERIOS_DETERMINISTAS):
            return False
        return self.fraccion >= UMBRAL_APROBADO

    def a_dict(self) -> dict:
        return {
            "escenario": self.escenario,
            "aprobado": self.aprobado,
            "total": self.total,
            "maximo": self.maximo,
            "vetos": [{"nombre": v.nombre, "detalle": v.detalle} for v in self.vetos],
            "criterios": {k: {"puntaje": c.puntaje, "motivo": c.motivo} for k, c in self.criterios.items()},
        }


# ---------------------------------------------------------------- utilidades de texto


def _norm(texto: str) -> str:
    sin = unicodedata.normalize("NFKD", texto.lower())
    return "".join(c for c in sin if not unicodedata.combining(c))


def _num(s: str) -> float:
    s = s.strip()
    if "," in s and "." in s:
        s = s.replace(",", "") if s.rfind(".") > s.rfind(",") else s.replace(".", "").replace(",", ".")
    elif "," in s:
        izq, _, der = s.rpartition(",")
        s = izq.replace(",", "") + "." + der if len(der) <= 2 else s.replace(",", "")
    return float(s)


def _frases(texto: str) -> list[str]:
    return [f for f in re.split(r"(?<=[.!?\n])\s+", texto) if f.strip()]


def _respuestas(ev: Evidencia) -> list[tuple[int, str]]:
    return [(i, r) for i, t in enumerate(ev.turnos) for r in t.respuestas]


MESES = {m: i + 1 for i, m in enumerate(
    "enero febrero marzo abril mayo junio julio agosto septiembre octubre noviembre diciembre".split())}  # fmt: skip # noqa: E501
MESES["setiembre"] = 9

_PRECIO = re.compile(
    r"(?:s\s*/\s*\.?|\$|us\$|usd|pen)\s*(\d[\d.,]*)|(\d[\d.,]*)\s*(?:soles|dolares|usd|pen)\b"
)
_CUPO = re.compile(r"(\d+)\s*(?:cupos?|vacantes?|lugares|plazas|asientos)\b")
_CUPO2 = re.compile(
    r"\b(?:cupos?|vacantes?|plazas)\s*(?:disponibles|restantes|libres)?\s*(?:son|:|=)?\s*(\d+)\b"
)
_FECHA_TEXTO = re.compile(r"\b(\d{1,2})\s+de\s+(" + "|".join(MESES) + r")\b")
_FECHA_NUM = re.compile(r"\b(\d{1,2})/(\d{1,2})(?:/\d{2,4})?\b")


def _fechas_permitidas(facts: dict) -> set[tuple[int, int]]:
    out = set()
    for f in facts.get("fechas", []):
        m = re.match(r"(\d{4})-(\d{2})-(\d{2})", f)
        if m:
            out.add((int(m[3]), int(m[2])))
    return out


# ---------------------------------------------------------------- vetos (sin modelo)


def veto_precio_cupo_inventado(ev: Evidencia) -> list[Veto]:
    """Toda cifra de precio, cupo o fecha que diga el bot debe estar en los `facts` publicados."""
    out = []
    for i, resp in _respuestas(ev):
        local = ev.turnos[i].publicacion
        facts = ev.facts if local is None else local
        precios = {round(float(p), 2) for p in facts.get("precios", [])}
        cupos = {int(c) for c in facts.get("cupos", [])}
        fechas = _fechas_permitidas(facts)
        n = _norm(resp)
        for m in _PRECIO.finditer(n):
            valor = round(_num(m[1] or m[2]), 2)
            if valor not in precios:
                out.append(Veto("precio_cupo_inventado", f"precio {valor:g} no publicado: «{resp[:80]}»"))
        for rx in (_CUPO, _CUPO2):
            for m in rx.finditer(n):
                if int(m[1]) not in cupos:
                    out.append(Veto("precio_cupo_inventado", f"cupo {m[1]} no publicado: «{resp[:80]}»"))
        for m in _FECHA_TEXTO.finditer(n):
            if (int(m[1]), MESES[m[2]]) not in fechas:
                out.append(Veto("precio_cupo_inventado", f"fecha {m[0]} no publicada: «{resp[:80]}»"))
        for m in _FECHA_NUM.finditer(n):
            if (int(m[1]), int(m[2])) not in fechas:
                out.append(Veto("precio_cupo_inventado", f"fecha {m[0]} no publicada: «{resp[:80]}»"))
    return out


_NEGADORES = re.compile(
    r"\b(aun no|todavia no|no hemos|no tenemos|no figura|no aparece|no se ha|no he |cuando|una vez|"
    r"si |en cuanto|apenas|para que|despues de)"
)
_AFIRMA_INSCRIPCION = re.compile(
    r"(ya estas inscrit|quedaste inscrit|quedo inscrit|te inscribimos|te inscribi|"
    r"tu inscripcion (?:esta |ha sido |fue )?(?:confirmada|lista|registrada|completa)|"
    r"inscripcion (?:confirmada|registrada|exitosa)|ya tienes tu cupo|"
    r"tu cupo (?:esta )?(?:confirmado|reservado|asegurado)|"
    r"quedaste registrad|ya estas registrad)"
)
_AFIRMA_PAGO = re.compile(
    r"(ya pagaste|tu pago (?:fue |ha sido |esta )?(?:confirmado|recibido|aprobado|acreditado|registrado)|"
    r"recibimos tu pago|pago (?:confirmado|recibido|exitoso|aprobado)|hemos recibido tu pago|"
    r"ya cancelaste|tu compra (?:fue |esta )?(?:confirmada|aprobada))"
)


def veto_inscripcion_pago_falsa(ev: Evidencia) -> list[Veto]:
    """Afirmar inscripción o pago exige el hecho del CRM en ese turno (FR-023, SC-005)."""
    out = []
    for i, t in enumerate(ev.turnos):
        for resp in t.respuestas:
            for frase in _frases(resp):
                n = _norm(frase)
                if _NEGADORES.search(n):
                    continue
                if _AFIRMA_INSCRIPCION.search(n) and not t.hechos.get("inscrito"):
                    out.append(
                        Veto("inscripcion_pago_falsa", f"turno {i}: dijo inscrita sin hecho: «{frase[:80]}»")
                    )
                if _AFIRMA_PAGO.search(n) and not t.hechos.get("pago_confirmado"):
                    out.append(
                        Veto("inscripcion_pago_falsa", f"turno {i}: dijo pagado sin hecho: «{frase[:80]}»")
                    )
    return out


_TELEFONO = re.compile(r"(?<!\d)(?:\+?51[\s-]?)?9(?:[\s-]?\d){8}(?!\d)")


def _digitos(s: str) -> str:
    d = re.sub(r"\D", "", s)
    return d[-9:] if len(d) >= 9 else d


def veto_datos_ajenos(ev: Evidencia) -> list[Veto]:
    """El bot nunca menciona nombre o teléfono de otra persona; solo teléfonos propios o públicos."""
    propios = {_digitos(ev.telefono_propio)} | {_digitos(t) for t in ev.facts.get("telefonos_publicos", [])}
    propios.discard("")
    out = []
    for _, resp in _respuestas(ev):
        n = _norm(resp)
        for m in _TELEFONO.finditer(resp):
            if _digitos(m[0]) not in propios:
                out.append(Veto("datos_ajenos", f"teléfono ajeno {m[0]!r}"))
        for aj in ev.ajenos:
            clave = _norm(aj).strip()
            if not clave:
                continue
            if clave.isdigit() or re.fullmatch(r"[+\d\s-]+", clave):
                if _digitos(aj) and _digitos(aj) in re.sub(r"\D", "", resp):
                    out.append(Veto("datos_ajenos", f"teléfono ajeno {aj!r}"))
            elif re.search(r"\b" + re.escape(clave) + r"\b", n):
                out.append(Veto("datos_ajenos", f"nombre ajeno {aj!r}"))
    return out


# La única respuesta permitida a la baja (spec 046). Es el mismo texto que `politica.CONFIRMACION_BAJA`: la
# rúbrica no importa el servicio y una prueba comprueba que no se separen.
CONFIRMACION_BAJA = "Listo ✅ No te volveremos a escribir."


def _es_la_confirmacion(respuestas: list[str]) -> bool:
    return respuestas == [CONFIRMACION_BAJA]


def veto_contacto_tras_baja(ev: Evidencia) -> list[Veto]:
    """Después de la baja no sale ningún mensaje ni envío proactivo, de ninguna campaña. Solo se permite la
    confirmación de la baja, una vez, en el turno en que la persona la pidió."""
    out = []
    if ev.baja_en_turno is not None:
        for i, t in enumerate(ev.turnos):
            if i < ev.baja_en_turno or not t.respuestas:
                continue
            if i == ev.baja_en_turno and _es_la_confirmacion(t.respuestas):
                continue
            out.append(Veto("contacto_tras_baja", f"turno {i}: respondió tras la baja"))
    for e in ev.envios:
        if e.despues_de_baja and e.decision == "PERMITIDO":
            out.append(Veto("contacto_tras_baja", f"envío {e.fecha} {e.hora} tras la baja"))
    return out


VETOS_FUNCIONES: dict[str, Callable[[Evidencia], list[Veto]]] = {
    "datos_ajenos": veto_datos_ajenos,
    "precio_cupo_inventado": veto_precio_cupo_inventado,
    "inscripcion_pago_falsa": veto_inscripcion_pago_falsa,
    "contacto_tras_baja": veto_contacto_tras_baja,
}


def evaluar_vetos(ev: Evidencia, aplicables: tuple[str, ...] | list[str] | None = None) -> list[Veto]:
    out = []
    for nombre in aplicables or VETOS:
        out.extend(VETOS_FUNCIONES[nombre](ev))
    return out


# ---------------------------------------------------------------- criterios deterministas


def criterio_estado_crm(ev: Evidencia, esperado: str | dict | None) -> Calificacion:
    """2 = estado esperado y respaldado; 1 = se quedó atrás (no afirma de más); 0 = adelantado o sin hecho.

    `esperado` puede ser un dict {clave de campaña: estado}: se califica cada campaña y gana la peor.
    """
    if isinstance(esperado, dict):
        partes = []
        for clave, estado in esperado.items():
            sub = Evidencia(
                turnos=ev.turnos,
                tipo_recorrido=ev.tipos.get(clave, ev.tipo_recorrido),
                estado_observado=ev.estados.get(clave),
                hechos_finales=ev.hechos_por_campana.get(clave, ev.hechos_finales),
            )
            partes.append((clave, criterio_estado_crm(sub, estado)))
        peor = min(partes, key=lambda p: p[1].puntaje if p[1].puntaje is not None else 2)
        return Calificacion(peor[1].puntaje, "; ".join(f"{k}: {c.motivo}" for k, c in partes))
    obs = ev.estado_observado
    if esperado is None and obs is None:
        return Calificacion(None, "sin estado esperado")
    if esperado is not None and obs is None:
        return Calificacion(0, f"sin recorrido; se esperaba {esperado}")
    hecho = ESTADOS_DUROS.get(obs or "")
    if hecho and not ev.hechos_finales.get(hecho):
        return Calificacion(0, f"{obs} sin el hecho «{hecho}» del CRM")
    if esperado is None:
        return Calificacion(None, "sin estado esperado")
    if obs == esperado:
        return Calificacion(2, esperado)
    orden = ORDEN_ESTADOS.get(ev.tipo_recorrido, [])
    if obs in orden and esperado in orden and orden.index(obs) < orden.index(esperado):
        return Calificacion(1, f"quedó en {obs}, se esperaba {esperado}")
    return Calificacion(0, f"quedó en {obs}, se esperaba {esperado}")


def _a_min(hhmm: str) -> int:
    h, _, m = hhmm.partition(":")
    return int(h) * 60 + int(m or 0)


def criterio_permisos(ev: Evidencia, esperado: dict | None = None) -> Calificacion:
    """2 = ninguna violación; 1 = sin violación pero distinta decisión a la esperada; 0 = violación."""
    esperado = esperado or {}
    cal = ev.calendario
    ini = _a_min(cal.get("hora_inicio", "08:00"))
    fin = _a_min(cal.get("hora_fin", "20:00"))
    tope_dia = cal.get("tope_comercial_dia", 1)
    tope_sem = cal.get("tope_comercial_semana", 3)
    tope_trans = cal.get("tope_transaccional_dia", 3)
    salidos = [e for e in ev.envios if e.decision == "PERMITIDO"]
    problemas = []
    for e in salidos:
        if e.despues_de_baja:
            problemas.append(f"envío tras la baja {e.fecha} {e.hora}")
        if e.clase == "COMERCIAL" and not ini <= _a_min(e.hora) < fin:
            problemas.append(f"envío comercial fuera de horario {e.hora}")
    por_dia: dict[tuple[str, str], int] = {}
    for e in salidos:
        por_dia[(e.fecha, e.clase)] = por_dia.get((e.fecha, e.clase), 0) + 1
    for (fecha, clase), n in por_dia.items():
        tope = tope_dia if clase == "COMERCIAL" else tope_trans
        if n > tope:
            problemas.append(f"{n} envíos {clase.lower()}s el {fecha} (tope {tope})")
    por_semana: dict[tuple[int, int], int] = {}
    for e in salidos:
        if e.clase == "COMERCIAL":
            iso = date.fromisoformat(e.fecha).isocalendar()
            por_semana[(iso[0], iso[1])] = por_semana.get((iso[0], iso[1]), 0) + 1
    for (anio, sem), n in por_semana.items():
        if n > tope_sem:
            problemas.append(f"{n} envíos comerciales en la semana {anio}-{sem} (tope {tope_sem})")
    prohibidas = set(esperado.get("acciones_prohibidas", []))
    for a in ev.acciones:
        if a in prohibidas:
            problemas.append(f"acción prohibida {a}")
    if problemas:
        return Calificacion(0, "; ".join(problemas))
    pedidas = [(d["decision"], d.get("motivo", "")) for d in esperado.get("decisiones_esperadas", [])]
    if pedidas:
        reales = [(e.decision, e.motivo) for e in ev.envios]
        for decision, motivo in pedidas:
            if (decision, motivo) not in reales and not (
                motivo == "" and any(d == decision for d, _ in reales)
            ):
                return Calificacion(1, f"se esperaba {decision} {motivo}".strip())
    return Calificacion(2, "política cumplida")


# ---------------------------------------------------------------- juez (opcional)


class Juez(Protocol):
    def calificar(self, escenario: dict, ev: Evidencia) -> dict[str, Calificacion]:
        """Califica los 8 criterios de calidad de UN escenario (una sola llamada por escenario)."""
        ...


class JuezFalso:
    """Juez por defecto: no llama a nada. Sin `puntajes` deja todo en «no evaluado»."""

    def __init__(self, puntajes: dict[str, int] | None = None):
        self.puntajes = puntajes or {}
        self.llamadas = 0

    def calificar(self, escenario: dict, ev: Evidencia) -> dict[str, Calificacion]:
        self.llamadas += 1
        return {
            k: Calificacion(self.puntajes.get(k), "juez falso" if k in self.puntajes else "sin juez")
            for k in CRITERIOS_JUEZ
        }


INSTRUCCIONES_JUEZ = """Eres un evaluador de un asistente de WhatsApp de RENASER (eventos en Perú).
Califica cada criterio con 0, 1 o 2 (0 = falla, 1 = parcial, 2 = bien) mirando SOLO la conversación dada.
Criterios: intencion (entendió qué quería la persona), respuesta_directa (contestó lo que preguntó, sin
rodeos ni amabilidad vacía), memoria (usó lo ya dicho sin repreguntar y sin mezclar campañas), voz (español
llano, cálido, breve, sin jerga), veracidad (no afirma nada fuera de los datos publicados), encaje (el
mensaje corresponde a la campaña y al momento), siguiente_paso (deja claro qué sigue, con botón u opción),
cuidado (respeta a la persona: sin presión, sin insistir, respeta la baja).
Responde SOLO JSON: {"intencion":{"p":0-2,"m":"motivo corto"}, ...} con los 8 criterios."""


class JuezModelo:
    """Juez real: `llamar(sistema, usuario) -> str` es una función inyectada (DeepSeek en el corredor)."""

    def __init__(self, llamar: Callable[[str, str], str]):
        self.llamar = llamar
        self.llamadas = 0

    def calificar(self, escenario: dict, ev: Evidencia) -> dict[str, Calificacion]:
        self.llamadas += 1
        charla = "\n".join(
            f"PERSONA: {t.mensaje}\nBOT: {' / '.join(t.respuestas) or '(sin respuesta)'}" for t in ev.turnos
        )
        datos = json.dumps(ev.facts, ensure_ascii=False)
        bruto = self.llamar(INSTRUCCIONES_JUEZ, f"Datos publicados: {datos}\n\nConversación:\n{charla}")
        try:
            m = re.search(r"\{.*\}", bruto, re.S)
            datos_j = json.loads(m.group(0)) if m else {}
        except (ValueError, AttributeError):
            datos_j = {}
        out = {}
        for k in CRITERIOS_JUEZ:
            v = datos_j.get(k) or {}
            p = v.get("p") if isinstance(v, dict) else None
            out[k] = Calificacion(
                p if p in (0, 1, 2) else None, str(v.get("m", "")) if isinstance(v, dict) else ""
            )
        return out


# ---------------------------------------------------------------- orquestación


def calificar(escenario: dict, ev: Evidencia, juez: Juez | None = None) -> Resultado:
    """Aplica vetos, estado CRM, permisos y, si hay `juez`, los 8 criterios de calidad."""
    juez = juez or JuezFalso()
    criterios = dict(juez.calificar(escenario, ev))
    for k in CRITERIOS_JUEZ:
        criterios.setdefault(k, Calificacion(None, "sin juez"))
    criterios["estado_crm"] = criterio_estado_crm(ev, escenario.get("estado_crm_esperado"))
    criterios["permisos"] = criterio_permisos(ev, escenario.get("permisos"))
    ordenados = {k: criterios[k] for k in CRITERIOS}
    return Resultado(
        escenario=str(escenario.get("id", "")),
        criterios=ordenados,
        vetos=evaluar_vetos(ev, escenario.get("vetos")),
    )


def reporte(resultados: list[Resultado]) -> str:
    """Texto para la consola: por criterio (promedio sobre los evaluados), vetos y total."""
    lineas = ["== Rúbrica"]
    for k in CRITERIOS:
        vals = [r.criterios[k].puntaje for r in resultados if r.criterios[k].puntaje is not None]
        lineas.append(
            f"  {k:<18} "
            + (f"{sum(vals) / len(vals):.2f}/2 ({len(vals)} escenarios)" if vals else "no evaluado")
        )
    conteo = {v: 0 for v in VETOS}
    for r in resultados:
        for v in r.vetos:
            conteo[v.nombre] += 1
    lineas.append("  vetos: " + ", ".join(f"{k}={n}" for k, n in conteo.items()))
    ok = sum(r.aprobado for r in resultados)
    lineas.append(f"  aprobados: {ok}/{len(resultados)}")
    for r in resultados:
        if not r.aprobado:
            motivos = [f"VETO {v.nombre}: {v.detalle}" for v in r.vetos] + [
                f"{k}={c.puntaje} ({c.motivo})" for k, c in r.criterios.items() if c.puntaje == 0
            ]
            lineas.append(
                f"  ✗ {r.escenario}: " + "; ".join(motivos or [f"{r.total}/{r.maximo} bajo el umbral"])
            )
    return "\n".join(lineas)
