"""Catálogo por número de WhatsApp (spec 025, R10): cada número ve solo los eventos que atiende.

Las publicaciones se guardan por ámbito; el CRM publica en cada EVENTO `facts.numeros = [{cuenta_id, numero,
nombre}]` (en el orden elegido). Menú, captación, recorridos, precios e IA parten de `turno["publicaciones"]`:
al recortarlo aquí, ninguna respuesta puede nombrar un evento que ese número no atiende. Es el mismo recurso
que `recortar_a_campana` (spec 016) para las redes.

Reglas:
- un EVENTO queda si su lista incluye la cuenta del turno, o si no tiene lista y la cuenta es la principal;
- una CAMPAÑA y sus recorridos quedan si queda su evento;
- lo que no tiene evento (preguntas frecuentes generales, grupos) queda solo en el principal, porque es de
  Renaser;
- la marca (spec 038): una publicación `MARCA` y las FAQ con `facts.marca_id` quedan solo si el
  número está en `cuentas` de esa marca. Esta regla corre siempre, también con un solo número: una pregunta de
  una marca no llega nunca a un número de otra marca ni a uno sin marca.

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


def _marca_de(p: dict) -> str | None:
    """La marca a la que pertenece la publicación: la suya si es `MARCA`; la de la pregunta si es una FAQ con
    marca; None si es general."""
    if _tipo(p) not in ("MARCA", "FAQ", "DOCUMENTO"):
        return None
    marca = _hechos(p).get("marca_id")
    return str(marca) if marca else None


def _cuentas_de_la_marca(p: dict) -> set[str]:
    return {str(c) for c in _hechos(p).get("cuentas") or []}


def _aislar_marcas(publicaciones: list[dict], cuenta: dict) -> list[dict]:
    """Quita lo de las marcas que no son la de este número. Sin marcas publicadas devuelve la misma lista."""
    if not any(_marca_de(p) for p in publicaciones):
        return publicaciones
    propias = {
        _marca_de(p)
        for p in publicaciones
        if _tipo(p) == "MARCA" and _marca_de(p) and str(cuenta["id"]) in _cuentas_de_la_marca(p)
    }
    return [p for p in publicaciones if not _marca_de(p) or _marca_de(p) in propias]


def documentos_de(publicaciones: list[dict]) -> tuple[list[dict], list[dict]]:
    """`(publicaciones sin los DOCUMENTO, documentos del segundo cerebro)` (spec 041, FR-10).

    Se llama después de `recortar_a_numero`, que ya aisló por marca los DOCUMENTO igual que las FAQ. No son
    contenido para el menú ni para la IA de siempre: solo los usa el agente. Cada uno es
    `{id, tipo, titulo, texto, palabras, siempre}`."""
    documentos = []
    for p in publicaciones:
        if _tipo(p) != "DOCUMENTO":
            continue
        h, c = _hechos(p), _contenido(p)
        if h.get("doc_id") and str(c.get("respuesta") or "").strip():
            documentos.append(
                {
                    "id": f"doc-{h['doc_id']}"[:64],
                    "tipo": str(h.get("tipo") or "CEREBRO"),
                    "titulo": str(h.get("titulo") or ""),
                    "texto": str(c["respuesta"]),
                    "palabras": list(c.get("palabras") or []),
                    "siempre": bool(h.get("siempre")),
                }
            )
    return [p for p in publicaciones if _tipo(p) != "DOCUMENTO"], documentos


def separar_marca(publicaciones: list[dict]) -> tuple[list[dict], dict | None, list[dict]]:
    """`(publicaciones sin las MARCA, la marca del número o None, su cerebro)`.

    Se llama después de `recortar_a_numero`, así que lo que sobra es de este número. La publicación `MARCA` no
    es contenido para el menú ni para la IA; sus preguntas siguen en `publicaciones` (se usan en DUDA como
    cualquier FAQ) y además se devuelven como `cerebro`: `{pregunta, respuesta, palabras}`."""
    marca = next((_hechos(p) for p in publicaciones if _tipo(p) == "MARCA"), None)
    cerebro = [
        {
            "pregunta": str(_hechos(p).get("pregunta") or ""),
            "respuesta": str(_contenido(p).get("respuesta") or ""),
            "palabras": list(_contenido(p).get("palabras") or []),
        }
        for p in publicaciones
        if _tipo(p) == "FAQ" and _marca_de(p)
    ]
    return [p for p in publicaciones if _tipo(p) != "MARCA"], marca, cerebro


def recortar_a_numero(publicaciones: list[dict], cuenta: dict) -> list[dict]:
    """Lo publicado que ve el número `cuenta` (`{"id": …, "principal": bool}`), según las reglas del módulo.

    Con un solo número de WhatsApp en el ámbito (`cuentas_whatsapp` < 2) no se recortan los eventos: todo se
    comporta como antes de la spec 025. El aislamiento por marca corre siempre."""
    publicaciones = _aislar_marcas(publicaciones, cuenta)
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
        if _marca_de(p):
            return True  # ya pasó el aislamiento por marca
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
