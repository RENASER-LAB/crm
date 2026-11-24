"""Lo que las campañas publicadas dicen de lo que cuesta ir (spec 021): puro, sin modelo ni base.

Sale de las campañas que publica el CRM (acceso, precio y moneda). Lo usan «¿cuánto cuesta?» y la elección de
la oferta de pago, y ninguno inventa un monto que el CRM no publicó."""

from decimal import Decimal, InvalidOperation

MONEDAS = {"PEN": "S/ ", "USD": "US$ "}


def monto(facts: dict) -> str | None:
    """«S/ 30.00»; None si la campaña de pago no publica un precio válido."""
    try:
        cantidad = Decimal(str(facts.get("precio")))
    except InvalidOperation:
        return None
    if cantidad <= 0:
        return None
    moneda = str(facts.get("moneda") or "PEN")
    return MONEDAS.get(moneda, "") + f"{cantidad:.2f}" + ("" if moneda in MONEDAS else f" {moneda}")


def oferta_de(facts: dict) -> tuple[str, str | None] | None:
    """('GRATIS', None) o ('PAGO', 'S/ 30.00'); None si la campaña no lo dice con claridad."""
    if facts.get("acceso") == "GRATIS":
        return "GRATIS", None
    if facts.get("acceso") == "PAGO" and (precio := monto(facts)):
        return "PAGO", precio
    return None


def precio_del_evento(
    publicaciones: list[dict], evento_id, codigo: str | None = None, evento: dict | None = None
) -> tuple[str, str | None] | None:
    """La oferta única del evento (o de la campaña de su enlace); None si no hay datos o se contradicen.

    Sin campañas publicadas manda el evento: el CRM lo publica gratuito (`acceso`) si no tiene ninguna."""
    campanas = [
        (p.get("contenido") or {}).get("facts") or {}
        for p in publicaciones
        if (p.get("contenido") or {}).get("type") == "CAMPANA"
        and str(((p.get("contenido") or {}).get("facts") or {}).get("evento_id")) == str(evento_id)
    ]
    # Las variantes repiten los hechos de su campaña: solo valen si su código es el del enlace.
    todas = campanas
    campanas = [c for c in todas if not c.get("variante_id")]
    if not campanas and (evento or {}).get("acceso") == "GRATIS":
        return "GRATIS", None
    propia = [c for c in todas if codigo and str(c.get("codigo") or "").lower() == codigo.lower()]
    ofertas = {oferta_de(c) for c in (propia or campanas)}
    return next(iter(ofertas)) if len(ofertas) == 1 and None not in ofertas else None


def evento_de_la_campana(publicaciones: list[dict], codigo: str | None) -> str | None:
    """El evento de la campaña cuyo enlace `(c:…)` trajo a la persona; None si no llegó por uno publicado."""
    if not codigo:
        return None
    for p in publicaciones:
        contenido = p.get("contenido") or {}
        facts = contenido.get("facts") or {}
        if contenido.get("type") == "CAMPANA" and str(facts.get("codigo") or "").lower() == codigo.lower():
            return str(facts.get("evento_id")) if facts.get("evento_id") else None
    return None
