"""Atribución por frase de entrada (spec 037, R2/R3).

El cliente no ve el código `(c:…)` (A-04): la campaña se decide por la frase con la que escribe, que es el
«saludo de WhatsApp» (`saludo_wa`) de la campaña publicada. Si el mensaje no trae código y contiene una de
esas frases, se trata exactamente como si hubiera escrito el código de esa campaña: la misma atribución y el
mismo arranque de recorrido. El código, si llega, manda.

Coincide cuando el mensaje EMPIEZA con la frase: el enlace de WhatsApp prellena el texto y la persona lo envía
al inicio, así que una frase genérica en medio de otra oración no enruta. Y solo se evalúa en una entrada
nueva: `registrar_atribucion` no la aplica mientras la conversación tenga un recorrido abierto (la persona ya
está en una campaña); cuando el recorrido se cierra, o nunca hubo, la frase vuelve a valer.

Se lee de lo publicado en cada ingreso (no hay caché): cambiar la frase en el panel y publicar basta.
"""

import re
import unicodedata

from renaser_conversacion.agentes.conocimiento import publicaciones
from renaser_conversacion.dominio.campanas import CODIGO, CODIGO_CAMPANA
from renaser_conversacion.dominio.numero_catalogo import recortar_a_numero

# Una frase más corta («hola», «info») enrutaría a cualquiera.
MINIMO = 8
# Puntuación que la frase puede traer al final («…información.») y que el mensaje no necesita repetir.
PUNTUACION = ".,;:!?¡¿…-–—\"'"


def _abre_con(mensaje: str, frase: str) -> bool:
    """El mensaje empieza con la frase, que acaba en límite de palabra (no «gratis» en «gratisimo»)."""
    if not mensaje.startswith(frase):
        return False
    resto = mensaje[len(frase) :]
    return not resto or not resto[0].isalnum()


def normalizar(texto: str | None) -> str:
    """Sin mayúsculas, sin tildes y con los espacios normalizados."""
    sin_tildes = "".join(c for c in unicodedata.normalize("NFD", texto or "") if not unicodedata.combining(c))
    return re.sub(r"\s+", " ", sin_tildes.casefold()).strip()


def codigo_por_frase(texto: str | None, publicadas: list[dict]) -> str | None:
    """El código de la campaña cuya frase abre el texto; gana la frase más larga y, si empatan, la
    campaña publicada más reciente. None si ninguna coincide."""
    mensaje = normalizar(texto)
    if not mensaje:
        return None
    mejor, clave_mejor = None, None
    for p in publicadas:
        contenido = p["contenido"] or {}
        hechos = contenido.get("facts") or {}
        codigo = str(hechos.get("codigo") or "").lower()
        if contenido.get("type") != "CAMPANA" or not CODIGO_CAMPANA.fullmatch(codigo):
            continue
        frase = normalizar(CODIGO.sub("", str(hechos.get("saludo_wa") or ""))).rstrip(PUNTUACION).rstrip()
        if len(frase) < MINIMO or not _abre_con(mensaje, frase):
            continue
        clave = (len(frase), p.get("published_at"), p.get("revision") or 0)
        if clave_mejor is None or clave > clave_mejor:
            mejor, clave_mejor = codigo, clave
    return mejor


def codigo_de_entrada(conn, cuenta: dict, texto: str | None) -> str | None:
    """Lo publicado para ESE número (con varios números, solo los eventos que atiende) contra el texto."""
    if not normalizar(texto):
        return None
    publicadas = publicaciones(conn, cuenta["ambito"])
    if cuenta.get("proveedor", "whatsapp") == "whatsapp":
        total = conn.execute(
            "SELECT count(*) AS n FROM cuenta_canal WHERE ambito=%s AND proveedor='whatsapp'",
            (cuenta["ambito"],),
        ).fetchone()["n"]
        publicadas = recortar_a_numero(
            publicadas,
            {"id": cuenta["id"], "principal": cuenta.get("principal"), "cuentas_whatsapp": total},
        )
    return codigo_por_frase(texto, publicadas)
