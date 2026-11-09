"""Catálogo por número de WhatsApp (spec 025, R10): cada número ve solo los eventos que atiende.

Las publicaciones se guardan por ámbito; el CRM publica en cada EVENTO `facts.numeros = [{cuenta_id, numero,
nombre}]` (en el orden elegido). Menú, captación, recorridos, precios e IA parten de `turno["publicaciones"]`:
al recortarlo aquí, ninguna respuesta puede nombrar un evento que ese número no atiende. Es el mismo recurso
que `recortar_a_campana` (spec 016) para las redes.

Reglas:
- un EVENTO queda si su lista incluye la cuenta del turno, o si no tiene lista y la cuenta es la principal;
- una CAMPAÑA y sus recorridos quedan si queda su evento;
- lo que no tiene evento (preguntas frecuentes generales, grupos) queda solo en el principal, porque es de
  Renaser.

Antes de recortar se arma el mapa `código de campaña → número que la atiende`, para que el bot pueda redirigir
a quien llegó con el código de otro número (AC-04) sin volver a leer la tabla.
"""

from urllib.parse import quote

from renaser_conversacion.dominio.modelos import Propuesta

MODELO = "numero-redireccion-v1"
REDIRIGE = "Ese evento lo atiende {nombre} 🙌. Escríbele a su número y ahí te ayuda con todo:\n{enlace}"
REDIRIGE_SIN_ENLACE = (
    "Ese evento lo atiende otro número de WhatsApp del equipo 🙏. Le aviso a una persona para que te pase el "
    "contacto."
)


def _contenido(p: dict) -> dict:
    return p.get("contenido") or {}


def _hechos(p: dict) -> dict:
    return _contenido(p).get("facts") or {}


def _tipo(p: dict) -> str | None:
    return _contenido(p).get("type")


def _numeros(evento: dict) -> list[dict]:
    return [n for n in _hechos(evento).get("numeros") or [] if isinstance(n, dict)]


def atiende(evento: dict, cuenta: dict) -> bool:
    """¿Este número atiende este EVENTO publicado?"""
    numeros = _numeros(evento)
    if numeros:
        return any(str(n.get("cuenta_id")) == str(cuenta["id"]) for n in numeros)
    return bool(cuenta.get("principal"))


def _eventos_atendidos(publicaciones: list[dict], cuenta: dict) -> set[str]:
    return {
        str(_hechos(p).get("evento_id"))
        for p in publicaciones
        if _tipo(p) == "EVENTO" and _hechos(p).get("evento_id") and atiende(p, cuenta)
    }


def recortar_a_numero(publicaciones: list[dict], cuenta: dict) -> list[dict]:
    """Lo publicado que ve el número `cuenta` (`{"id": …, "principal": bool}`), según las reglas del módulo.

    Con un solo número de WhatsApp en el ámbito (`cuentas_whatsapp` < 2) no se recorta nada: todo se comporta
    como antes de la spec 025."""
    if cuenta.get("cuentas_whatsapp", 2) < 2:
        return publicaciones
    eventos = _eventos_atendidos(publicaciones, cuenta)
    campanas = {
        str(_hechos(p).get("campana_id")): str(_hechos(p).get("evento_id"))
        for p in publicaciones
        if _tipo(p) == "CAMPANA"
    }
    principal = bool(cuenta.get("principal"))

    def queda(p: dict) -> bool:
        tipo, hechos = _tipo(p), _hechos(p)
        if tipo == "EVENTO":
            # Sin `evento_id` no se puede cruzar con nada: se trata como un evento sin lista (del principal).
            return str(hechos.get("evento_id")) in eventos if hechos.get("evento_id") else principal
        if tipo == "CAMPANA":
            return str(hechos.get("evento_id")) in eventos
        if tipo == "RECORRIDO":
            evento = hechos.get("evento_id") or campanas.get(str(hechos.get("campana_id")))
            return str(evento) in eventos
        return principal

    return [p for p in publicaciones if queda(p)]


def mapa_redireccion(
    publicaciones: list[dict], cuenta: dict, principal: dict | None = None
) -> dict[str, dict]:
    """`código de campaña → {numero, nombre}` del número que SÍ atiende la campaña, para las campañas que este
    número no atiende. El destino es el primero de la lista del evento; sin lista, el principal (`principal`
    lleva su `numero` y `nombre`, que pueden faltar)."""
    if cuenta.get("cuentas_whatsapp", 2) < 2:
        return {}
    eventos = {str(_hechos(p).get("evento_id")): p for p in publicaciones if _tipo(p) == "EVENTO"}
    atendidos = _eventos_atendidos(publicaciones, cuenta)
    mapa = {}
    for p in publicaciones:
        hechos = _hechos(p)
        codigo, evento_id = str(hechos.get("codigo") or "").lower(), str(hechos.get("evento_id"))
        if _tipo(p) != "CAMPANA" or not codigo or evento_id in atendidos or evento_id not in eventos:
            continue
        numeros = _numeros(eventos[evento_id])
        if numeros:
            destino = {"numero": numeros[0].get("numero"), "nombre": numeros[0].get("nombre")}
        else:
            destino = {"numero": (principal or {}).get("numero"), "nombre": (principal or {}).get("nombre")}
        mapa[codigo] = destino
    return mapa


def enlace_wa(numero: str, codigo: str) -> str:
    """El `wa.me` al otro número, con el código de la campaña para que allá quede la atribución."""
    return f"https://wa.me/{numero}?text=" + quote(f"Hola, quiero información (c:{codigo})")


def redirigir(turno: dict) -> Propuesta | None:
    """La respuesta fija para quien escribe con el código de una campaña que este número no atiende (AC-04):
    el enlace al otro número y nada más, sin un solo dato del evento ni de la campaña. None si no aplica."""
    mapa = turno.get("redireccion") or {}
    codigo = next((c for c in reversed(turno.get("codigos") or []) if c in mapa), None)
    if codigo is None:
        return None
    destino = mapa[codigo]
    numero = "".join(ch for ch in str(destino.get("numero") or "") if ch.isdigit())
    if not numero:
        return Propuesta(respuesta=REDIRIGE_SIN_ENLACE, derivar=True, motivo="redireccion_sin_numero")
    nombre = (destino.get("nombre") or "").strip() or "otro número del equipo"
    return Propuesta(
        respuesta=REDIRIGE.format(nombre=nombre, enlace=enlace_wa(numero, codigo)),
        motivo="redireccion_numero",
    )
