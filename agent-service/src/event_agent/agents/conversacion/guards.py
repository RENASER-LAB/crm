"""Guardas del servicio sobre la SALIDA del modelo (spec 041; el bot las repite: no se confía en el servicio).

Cada una descarta la salida con `motivo=guarda:<cual>` y el bot decide el respaldo. Viven en código y no solo en el prompt
(FR-39, 40, 43, 58, 59, 62, 63). No loguean texto: solo el nombre de la guarda.
"""
from __future__ import annotations

import json
import re
import unicodedata
from decimal import Decimal, InvalidOperation

from event_agent.agents.conversacion.schemas import TESTIMONIO, ConversacionRequest, SalidaConversacion


def normalizar(texto: str) -> str:
    """Minúsculas, sin tildes y con espacios simples (la comparación no distingue «Pagó» de «pago»)."""
    sin_tildes = "".join(c for c in unicodedata.normalize("NFD", texto) if unicodedata.category(c) != "Mn")
    return re.sub(r"\s+", " ", sin_tildes.lower()).strip()


_PROMESAS = re.compile(
    r"\bte garantizo\b|\bgarantizo\b|\bgarantizamos\b|\bgarantizad[oa]s?\b|\bte aseguro\b|\baseguro que\b|\bte prometo\b"
    r"|\bvas a duplicar\b|\bvas a triplicar\b|\b100 ?% (?:seguro|garantizad[oa]|efectivo)\b|\bresultados? asegurados?\b"
    r"|\bsin (?:ningun )?riesgo\b|\bexito (?:total|asegurado|garantizado)\b")
_NIEGA_SER_ASISTENTE = re.compile(
    r"\bno soy (?:un |una )?(?:bot|robot|ia\b|inteligencia artificial|asistente(?: virtual)?|maquina|programa)"
    r"|\bsoy (?:una )?persona(?: real)?\b|\bsoy (?:un )?(?:humano|ser humano)\b|\bsoy de carne y hueso\b"
    r"|\bsoy (?:una |un )?(?:asesor|asesora|vendedor|vendedora)(?: real)? (?:de verdad|humano|humana)\b")
_PAGO_VALIDADO = re.compile(
    r"\brecibimos tu pago\b|\brecibi tu pago\b|\bya recibimos (?:tu|el) pago\b|\btu pago (?:fue |ha sido |ya fue |ya esta |esta |llego|se )"
    r"|\bpago (?:confirmado|validado|aprobado|recibido|acreditado)\b|\bse (?:valido|confirmo|acredito) tu pago\b"
    r"|\bya (?:estas?|quedaste|quedo) (?:inscrit[oa]|registrad[oa])\b|\btu inscripcion (?:esta|fue|queda) (?:confirmada|lista)\b")
_DINERO = re.compile(r"(?<![a-z])(?:s/\.?|\$|usd|pen)\s*(\d[\d.,]*)|(\d[\d.,]*)\s*(?:soles|dolares|nuevos soles)")
_HORA = re.compile(r"\b(\d{1,2})(?::(\d{2}))?\s*(a\.? ?m\.?|p\.? ?m\.?)(?!\w)|\b([01]?\d|2[0-3]):([0-5]\d)\b")
_NUMERO = re.compile(r"\d+(?:[.,]\d+)*")


def _canonico(numero: str) -> str | None:
    """«1,500.00», «1.500», «30.00» y «30» → una forma comparable; None si no es un número claro."""
    n = numero.strip(".,")
    if re.fullmatch(r"\d{1,3}(?:[.,]\d{3})+", n):  # separador de miles
        n = re.sub(r"[.,]", "", n)
    elif re.fullmatch(r"\d{1,3}(?:[.,]\d{3})+[.,]\d{1,2}", n):  # miles y decimales
        entero, dec = re.split(r"[.,](?=\d{1,2}$)", n)
        n = re.sub(r"[.,]", "", entero) + "." + dec
    else:
        n = n.replace(",", ".")
    try:
        d = Decimal(n)
    except InvalidOperation:
        return None
    return format(d.normalize(), "f")


def _horas(texto: str) -> tuple[set[tuple[int, int]], str]:
    """Las horas del texto (de 12 y de 24 h) como (hora24, minuto) y el texto sin ellas."""
    horas: set[tuple[int, int]] = set()
    for m in _HORA.finditer(texto):
        if m.group(3):
            h, minuto = int(m.group(1)), int(m.group(2) or 0)
            pm = m.group(3).replace(".", "").replace(" ", "").startswith("p")
            horas.add(((h % 12) + (12 if pm else 0), minuto))
        else:
            horas.add((int(m.group(4)), int(m.group(5))))
    return horas, _HORA.sub(" ", texto)


def _numeros(texto: str) -> set[str]:
    return {c for n in _NUMERO.findall(texto) if (c := _canonico(n)) is not None}


MAX_PALABRAS_CITA = 15
_CITA = re.compile(r"«([^«»]*)»")
_PARAMETROS_DEL_TESTIMONIO = frozenset({"cambio"})


def _palabras(texto: str) -> str:
    """Solo las palabras, sin tildes ni signos: «gano.» y «gano» son lo mismo al comparar una cita."""
    return " ".join(re.findall(r"\w+", normalizar(texto)))


def _cita_inventada(salida: SalidaConversacion, peticion: ConversacionRequest) -> bool:
    """En el modo resumen, todo lo que va entre « » debe ser subcadena normalizada del resumen y de a lo más 15 palabras."""
    base = f" {_palabras(peticion.resumen.texto)} "
    for burbuja in salida.burbujas:
        if burbuja.count("«") != burbuja.count("»"):
            return True
        for cita in map(_palabras, _CITA.findall(burbuja)):
            if not cita or len(cita.split()) > MAX_PALABRAS_CITA or f" {cita} " not in base:
                return True
    return False


def _testimonio_indebido(salida: SalidaConversacion, peticion: ConversacionRequest) -> bool:
    """`proponer_testimonio` nunca trae permiso ni nombre, no se propone con un tema delicado y solo vale en su modo."""
    for a in salida.acciones:
        if a.herramienta != TESTIMONIO:
            continue
        if peticion.modo != "resumen_clase" or salida.tema_delicado:
            return True
        if set(a.parametros) - _PARAMETROS_DEL_TESTIMONIO or any(len(str(v)) > 200 for v in a.parametros.values()):
            return True
    return False


def _contexto(peticion: ConversacionRequest) -> str:
    """Todo lo que el modelo pudo leer, como un solo texto normalizado."""
    p = peticion
    trozos = [*([p.resumen.texto] if p.resumen else []), p.instrucciones, p.voz, json.dumps(p.hechos, ensure_ascii=False), *(c.texto for c in p.cerebro),
              json.dumps(p.perfil.model_dump(), ensure_ascii=False), *(f"{h.cuando} {h.texto}" for h in p.historial),
              *(m.texto for m in p.mensajes_nuevos), *p.textos.model_dump().values()]
    return normalizar("\n".join(trozos))


def _monto_de_la_entrada(peticion: ConversacionRequest) -> str | None:
    entrada = (peticion.hechos.get("evento") or {}).get("entrada") if isinstance(peticion.hechos.get("evento"), dict) else None
    if not isinstance(entrada, dict):
        return None
    monto = entrada.get("monto")
    if isinstance(monto, (int, float)):
        return _canonico(str(monto))
    encontrado = _NUMERO.search(str(monto or ""))
    return _canonico(encontrado.group(0)) if encontrado else None


def revisar(salida: SalidaConversacion, peticion: ConversacionRequest, canario: str) -> str | None:
    """El nombre de la primera guarda que la salida incumple, o None si pasa. Orden: lo más grave primero."""
    burbujas = [normalizar(b) for b in salida.burbujas]
    todo = "\n".join(burbujas)
    if canario and canario.lower() in normalizar(json.dumps(salida.model_dump(mode="json"), ensure_ascii=False)):
        return "fuga_de_prompt"
    if _PROMESAS.search(todo):
        return "promesa"
    if _NIEGA_SER_ASISTENTE.search(todo):
        return "niega_asistente"
    if _PAGO_VALIDADO.search(todo):
        return "pago_validado"
    # Los montos que valen son los de HECHOS tal cual: la entrada, las demás entradas del evento y su tabla de
    # totales («2 compras (4 personas): S/ 630.00»), calculados por el sistema con los precios del CRM.
    hechos = normalizar(json.dumps(peticion.hechos, ensure_ascii=False))
    permitidos = {_monto_de_la_entrada(peticion)} | {_canonico(m.group(1) or m.group(2)) for m in _DINERO.finditer(hechos)}
    permitidos.discard(None)
    for m in _DINERO.finditer(todo):
        if _canonico(m.group(1) or m.group(2)) not in permitidos:
            return "precio_programa"
    if salida.tipo == "informativa" and not salida.fuentes and not salida.sin_dato:
        return "sin_fuente"
    if _testimonio_indebido(salida, peticion):
        return "testimonio"
    if peticion.modo == "resumen_clase" and _cita_inventada(salida, peticion):
        return "cita"
    contexto = _contexto(peticion)
    horas_ctx, resto_ctx = _horas(contexto)
    numeros_ctx = _numeros(resto_ctx) | _numeros(contexto)
    for b in burbujas:
        horas, resto = _horas(b)
        if horas - horas_ctx or _numeros(resto) - numeros_ctx:
            return "cifra_inventada"
    return None
