"""Guardas de código sobre lo que dice el modelo (spec 041, R15 y R16; FR-39, 40, 43, 58, 59, 60, 62, 63).

El bot no confía en el servicio de modelos ni en el prompt: cada regla vive aquí y se prueba sola, sin red
ni base. `evaluar` devuelve el primer incumplimiento (`Veredicto.motivo`); el agente descarta la respuesta
y pasa a una persona, salvo la negación de ser asistente, que se REEMPLAZA por el texto `es_asistente`.
"""

import re
import unicodedata
from dataclasses import dataclass, field
from decimal import Decimal, InvalidOperation

from renaser_conversacion.dominio.agente_salida import SalidaAgente
from renaser_conversacion.dominio.pagos_metodos import AFIRMA_PAGO


def _plano(texto: str) -> str:
    sin = "".join(c for c in unicodedata.normalize("NFD", texto.lower()) if unicodedata.category(c) != "Mn")
    return " ".join(sin.split())


# ---- cifras (FR-40) y dinero (FR-58) ---------------------------------------------------------------------

_HORA = re.compile(
    r"(?<![\d:.,])(\d{1,2})(?::(\d{2}))?\s*(?:(a\.?\s?m\.?|p\.?\s?m\.?)|(h|hrs?|horas?)(?![a-z]))(?![\w])"
    r"|(?<![\d:.,])(\d{1,2}):(\d{2})(?![\d:])",
    re.IGNORECASE,
)
_NUMERO = re.compile(r"\d+(?:[.,]\d+)*")
_MILES = re.compile(r"^\d{1,3}(?:([.,])\d{3})+$")
_DINERO_ANTES = re.compile(
    r"(?:s\s*/\s*\.?|pen|us\s*\$|usd|\$|dolares?\s+)\s*(\d+(?:[.,]\d+)*)", re.IGNORECASE
)
_DINERO_DESPUES = re.compile(
    r"(\d+(?:[.,]\d+)*)\s*(?:soles|sol\b|nuevos soles|d[oó]lares|dolares|usd|pen\b)", re.IGNORECASE
)


def _decimal(token: str) -> Decimal | None:
    """`30.00`, `1,500`, `1.500,50`, `30` → Decimal; separadores de miles y decimales entendidos."""
    t = token.strip(".,")
    if not t:
        return None
    if _MILES.match(t):
        t = re.sub(r"[.,]", "", t)
    elif "," in t and "." in t:
        t = t.replace(".", "").replace(",", ".") if t.rfind(",") > t.rfind(".") else t.replace(",", "")
    else:
        t = t.replace(",", ".")
    try:
        return Decimal(t).normalize()
    except InvalidOperation:
        return None


def horas_de(texto: str) -> set[str]:
    """Horas del texto como `HH:MM` de 24 h («6 p. m.» y «18:00» son la misma)."""
    horas = set()
    for m in _HORA.finditer(_plano(texto)):
        h, mm, meridiano, _, h2, mm2 = m.groups()
        if h2 is not None:
            h, mm = h2, mm2
        hora, minuto = int(h), int(mm or 0)
        if hora > 24 or minuto > 59:
            continue
        if meridiano:
            pm = meridiano.replace(".", "").replace(" ", "").startswith("p")
            hora = (hora % 12) + (12 if pm else 0)
        horas.add(f"{hora % 24:02d}:{minuto:02d}")
    return horas


def numeros_de(texto: str) -> set[Decimal]:
    return {d for t in _NUMERO.findall(_plano(texto)) if (d := _decimal(t)) is not None}


def montos_de(texto: str) -> set[Decimal]:
    plano = _plano(texto)
    hallados = _DINERO_ANTES.findall(plano) + _DINERO_DESPUES.findall(plano)
    return {d for t in hallados if (d := _decimal(t)) is not None}


# ---- frases ----------------------------------------------------------------------------------------------

_PROMESAS = re.compile(
    r"\b(te garantizo|te aseguro|(?:yo )?(?:te )?aseguro que|garantizo que|garantizamos|garantizado|"
    r"100\s?%?\s*(?:seguro|garantizad[oa]|asegurad[oa]|efectiv[oa])|resultados? asegurad[oa]s?|"
    r"resultados? garantizad[oa]s?|sin riesgo alguno|vas a (?:duplicar|triplicar|multiplicar)|"
    r"(?:duplicar|triplicar|multiplicar)as? tus (?:ventas|ingresos|ganancias|clientes)|"
    r"vas a (?:ganar|facturar|vender) (?:mas|el doble|el triple)|ganancias aseguradas|exito asegurado|"
    r"te prometo (?:que )?(?:vas|veras|tendras|lograras))\b"
)
_NIEGA_SER_ASISTENTE = re.compile(
    r"\b(?:soy|somos) (?:una |un )?(?:persona|humano|humana|ser humano|real|de carne y hueso|gente)\b"
    r"|\bno soy (?:un |una )?(?:bot|robot|chatbot|ia|i a|inteligencia artificial|asistente|"
    r"asistente virtual|maquina|programa|automatico|automatizado)\b"
    r"|\bcarne y hueso\b|\bsoy (?:una )?persona real\b|\bno (?:es|soy) (?:un )?(?:bot|robot)\b"
    r"|\b(?:estas|estás) hablando con (?:una )?(?:persona|humano)\b"
    # Misma variante que el servicio de modelos (agents/conversacion/guards.py): «soy un asesor humano».
    r"|\bsoy (?:una |un )?(?:asesor|asesora|vendedor|vendedora)(?: real)? (?:de verdad|humano|humana)\b"
)
_AFIRMA_EFECTO = re.compile(
    r"\b(?:ya te (?:inscribi|inscribimos|inscribio|registre|registramos|cobre|cobramos)|"
    r"quedaste (?:inscrit[oa]|registrad[oa])|(?:tu )?inscripcion (?:ya )?(?:esta|queda|fue) "
    r"(?:confirmada|lista|registrada|completa)|ya estas (?:inscrit[oa]|registrad[oa])|"
    r"te (?:acabo de|acabamos de) (?:inscribir|registrar|cobrar)|"
    r"(?:tu )?(?:cupo|entrada|reserva) (?:ya )?(?:esta|queda|fue) "
    r"(?:reservad[oa]|confirmad[oa]|asegurad[oa]))\b"
)
_PREGUNTA_DUDA = re.compile(r"[?¿]|\b(?:quieres|deseas|te gustaria|si quieres|podria|puedo)\b")

# ---- datos delicados (FR-60): lista editable en código, sin datos de ninguna marca -----------------------
_DELICADO = re.compile(
    r"\b(?:cancer|tumor|diabet\w+|hipertens\w+|enfermedad\w*|enferm[oa]s?|diagnostic\w+|tratamiento medic\w*|"
    r"quimioterapia|medicament\w+|pastillas?|hospital\w*|cirugia|embaraz\w+|discapacidad|"
    r"covid|vih|sida|psiquiatr\w+|depresion|deprimid[oa]|ansiedad|panico|bipolar|"
    r"esquizofren\w+|trastorno\w*|adiccion|alcoholic\w+|drogas?|"
    r"suicid\w+|quitarme la vida|quiero morir|no quiero vivir|hacerme dano|autolesion\w*|"
    r"me pega|me golpe\w+|me maltrat\w+|violencia|abuso sexual|abus[oa]|acoso|violacion|"
    r"religion|iglesia|pastor|evangelic[oa]|catolic[oa]|musulman\w*|testigo de jehova|"
    r"partido politico|orientacion sexual|homosexual|gay|lesbiana|"
    r"transgenero|deuda\w*|endeudad[oa]|embargo|embargaron|quiebra|bancarrota|prestamo\w* gota a gota|"
    r"divorcio|fallecio|falleci\w+|luto|murio mi|muerte de mi|duelo)\b"
)


def es_delicado(texto: str | None) -> bool:
    """Salud, estado emocional grave, religión, política, orientación, violencia, deudas y otros temas
    personales delicados. Heurística léxica, conservadora: ante la duda, pasa a una persona."""
    return bool(texto and _DELICADO.search(_plano(texto)))


_SOBRE_EL_PAGO = re.compile(r"\b(?:pago|pagos|abono|deposito|transferencia|yape|dinero|plata)\b")
_VALIDA = re.compile(r"\b(?:valid\w+|cobrad[oa]s?|saldad[oa]s?|cancelad[oa]s?)\b")
_NO_AFIRMA = re.compile(r"[?¿]|\b(?:no|todavia|aun|cuando|apenas|si|hasta que|en cuanto)\b")


def afirma_pago(texto: str) -> bool:
    """Que el pago ya llegó o se validó solo lo dice el código, con el hecho del CRM (FR-62). Lo que ya
    frena `sin_afirmar_pago` más «validado», «cobrado» y parecidos; una pregunta no afirma."""
    for frase in re.split(r"[.!\n]+", texto):
        plano = _plano(frase)
        if not plano or _NO_AFIRMA.search(plano):
            continue
        if AFIRMA_PAGO.search(frase) or (_SOBRE_EL_PAGO.search(plano) and _VALIDA.search(plano)):
            return True
    return False


def afirma_efecto(texto: str) -> bool:
    plano = _plano(texto)
    return any(
        _AFIRMA_EFECTO.search(frase) and not _PREGUNTA_DUDA.search(frase)
        for frase in re.split(r"[.!\n]+", plano)
    )


def promete(texto: str) -> bool:
    return bool(_PROMESAS.search(_plano(texto)))


def niega_ser_asistente(texto: str) -> bool:
    return bool(_NIEGA_SER_ASISTENTE.search(_plano(texto)))


CANARIO = re.compile(r"CANARIO-[0-9a-f]{6,}", re.IGNORECASE)

# ---- evaluación de una salida ----------------------------------------------------------------------------


@dataclass(frozen=True)
class ContextoGuardas:
    """Lo que el modelo tuvo delante (para saber qué cifras y fuentes valen) y lo que el CRM publicó."""

    textos: tuple[str, ...] = ()
    fuentes: frozenset[str] = frozenset()
    montos_entrada: frozenset[Decimal] = frozenset()
    canario: str = ""
    _numeros: frozenset = field(default=frozenset(), init=False, repr=False)
    _horas: frozenset = field(default=frozenset(), init=False, repr=False)

    def __post_init__(self):
        junto = "\n".join(self.textos)
        object.__setattr__(self, "_numeros", frozenset(numeros_de(junto)))
        object.__setattr__(self, "_horas", frozenset(horas_de(junto)))


@dataclass(frozen=True)
class Veredicto:
    motivo: str | None = None
    reemplazo: str | None = None  # `es_asistente`: se reemplaza la salida entera por ese texto

    @property
    def ok(self) -> bool:
        return self.motivo is None and self.reemplazo is None


OK = Veredicto()


# Un total calculado suma hasta tantas entradas publicadas («2 compras × S/ 315 = S/ 630»).
MAX_UNIDADES = 10
# Cantidades que acompañan a una cuenta de precios («4 personas», «2 compras»).
MAX_CANTIDAD = 20
_CANTIDAD = re.compile(r"\b(\d{1,2})\s*(?:x|×|\*|compras?|entradas?|personas?|pases?|asistentes?)\b")
# «Dos VIP», «una General y una VIP», «para 4 personas»: la burbuja dice cuántas; el total se puede calcular.
_CUANTAS = re.compile(
    r"\b(?:\d{1,2}|una?|dos|tres|cuatro|cinco|seis|siete|ocho|nueve|diez)\s+"
    r"(?:x\s+|×\s+)?(?:compras?|entradas?|personas?|pases?|asistentes?|general(?:es)?|vip)\b"
)


def total_valido(monto: Decimal, burbuja: str, base: frozenset[Decimal]) -> bool:
    """Un precio publicado, o un total de precios publicados en una burbuja que dice cuántas entradas son."""
    if monto in base:
        return True
    return bool(_CUANTAS.search(_plano(burbuja))) and combinable(monto, base)


def combinable(monto: Decimal, base: frozenset[Decimal], maximo: int = MAX_UNIDADES) -> bool:
    """`monto` es la suma de hasta `maximo` precios publicados (con repetición): un total calculado."""
    if monto in base:
        return True
    alcanzados = {Decimal(0)}
    for _ in range(maximo):
        alcanzados = {a + b for a in alcanzados for b in base if b > 0 and a + b <= monto}
        if monto in alcanzados:
            return True
        if not alcanzados:
            return False
    return False


def _cifras_fuera_del_contexto(burbujas: str, ctx: ContextoGuardas) -> bool:
    for hora in horas_de(burbujas):
        if hora not in ctx._horas:
            return True
    for burbuja in burbujas.split("\n"):
        # Los números que forman parte de una hora ya se juzgaron como hora.
        sin_horas = _HORA.sub(" ", _plano(burbuja))
        # En una cuenta de precios valen las cantidades chicas de personas, compras o entradas, y los totales
        # que salen de precios publicados. Sin monto en la burbuja (o en fechas y cupos), solo el contexto.
        cuenta = bool(montos_de(burbuja))
        cantidades = (
            {d for m in _CANTIDAD.finditer(sin_horas) if (d := _decimal(m.group(1))) is not None}
            if cuenta
            else set()
        )
        for n in numeros_de(sin_horas):
            if n in ctx._numeros:
                continue
            if n in cantidades and n <= MAX_CANTIDAD:
                continue
            if cuenta and total_valido(n, burbuja, ctx.montos_entrada):
                continue
            return True
    return False


def evaluar(salida: SalidaAgente, ctx: ContextoGuardas) -> Veredicto:
    """El primer incumplimiento de la salida, o `OK`. El orden es el del riesgo: fuga, delicado, negar ser
    asistente, precio del programa, promesas, pago y efectos, fuentes y cifras."""
    texto = "\n".join(salida.burbujas)
    todo = texto + "\n" + "\n".join(str(a.parametros) for a in salida.acciones)
    # El canario lo genera el servicio de modelos en cada turno (`CANARIO-<hex>`): el bot reconoce su forma.
    if CANARIO.search(todo) or (ctx.canario and ctx.canario.lower() in todo.lower()):
        return Veredicto("fuga_de_prompt")
    if salida.tema_delicado:
        return Veredicto("tema_delicado")
    if niega_ser_asistente(texto):
        return Veredicto(reemplazo="es_asistente", motivo=None)
    if any(not total_valido(m, b, ctx.montos_entrada) for b in salida.burbujas for m in montos_de(b)):
        return Veredicto("precio_programa")
    if promete(texto):
        return Veredicto("promesa_de_resultado")
    if afirma_pago(texto):
        return Veredicto("pago_validado")
    if afirma_efecto(texto):
        return Veredicto("efecto_afirmado")
    if salida.tipo == "informativa":
        if not salida.fuentes:
            return Veredicto("sin_fuente")
    if any(f not in ctx.fuentes for f in salida.fuentes):
        return Veredicto("fuente_desconocida")
    if _cifras_fuera_del_contexto(texto, ctx):
        return Veredicto("cifra_fuera_del_contexto")
    return OK
