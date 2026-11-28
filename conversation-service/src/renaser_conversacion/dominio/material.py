"""Biblioteca de material de la marca (spec 040, C6): el bot envía la pieza que la persona pide.

Regla del Encargo, sin IA: cada pieza trae sus palabras clave y el bot las busca, sin tildes ni mayúsculas y
por palabra completa, en lo que la persona escribió. Lo que hay lo publica el CRM en `facts.material` de la
marca del número (`turno["marca"]`), sin enlaces ni claves de almacén; el enlace firmado se pide al CRM justo
antes de enviar (vence en 15 minutos) y los bytes nunca pasan por el bot.

- Una coincidencia: se envía esa pieza. De 2 a 10: una lista para elegir; más de 10: las 10 con más palabras
  acertadas y luego por nombre. Elegir una fila ya mostrada envía esa pieza sin volver a buscar.
- Sin coincidencia, o una marca sin biblioteca, devuelve None sin consultar nada: el turno sigue como siempre.
- El envío es una respuesta (origen RESPUESTA, ventana de 24 h): pasa por baja, pausa, atención humana y tope
  por hora como cualquier otra respuesta. El audio va sin pie ni nombre de archivo (FR-14).
- Ningún texto de marca vive aquí: la línea de antes del envío es de la marca o una neutra.
"""

import re
from dataclasses import dataclass

from renaser_conversacion.dominio.contratos import ContenidoInteractivo, ContenidoMedio
from renaser_conversacion.dominio.frases import normalizar
from renaser_conversacion.dominio.modelos import ErrorDominio, Propuesta
from renaser_conversacion.dominio.operaciones import PropuestaInteractiva, opcion_elegida

MODELO = "material-v1"
PREFIJO_FILA = "material:"
MAX_FILAS = 10
LINEA_NEUTRA = "Aquí tienes lo que pediste:"
ELEGIR = "Encontré varias opciones. ¿Cuál necesitas?"
BOTON_LISTA = "Ver opciones"
NO_DISPONIBLE = (
    "Ese archivo ya no está disponible. Si lo necesitas, escríbenos y una persona del equipo te ayuda."
)
NO_SALIO = "No pude enviarte el archivo ahora. Una persona del equipo te lo comparte."
# Tipo de la pieza en el CRM -> tipo de medio de WhatsApp. `ENLACE` no es un medio: sale como texto.
MEDIO = {"IMAGEN": "image", "VIDEO": "video", "AUDIO": "audio", "PDF": "document"}
_PALABRA = re.compile(r"\w+")


class PropuestaMaterial(Propuesta):
    """Un medio por enlace armado por el código con una pieza aprobada; nunca por el modelo."""

    contenido: ContenidoMedio


@dataclass(frozen=True)
class Coincidencia:
    pieza: dict
    aciertos: int


def _palabras(texto: str | None) -> list[str]:
    return _PALABRA.findall(normalizar(texto))


def _contiene(mensaje: list[str], clave: list[str]) -> bool:
    n = len(clave)
    return n > 0 and any(mensaje[i : i + n] == clave for i in range(len(mensaje) - n + 1))


def piezas_de(turno: dict) -> list[dict]:
    """Las piezas activas que la marca del número publicó; vacío si no hay marca ni biblioteca."""
    marca = turno.get("marca") or {}
    piezas = marca.get("material")
    if not isinstance(piezas, list):
        return []
    return [p for p in piezas if isinstance(p, dict) and p.get("id") and p.get("tipo") in (*MEDIO, "ENLACE")]


def coincidencias(texto: str | None, piezas: list[dict]) -> list[Coincidencia]:
    """Las piezas con alguna palabra clave en el texto: las de más aciertos primero y luego por nombre."""
    mensaje = _palabras(texto)
    if not mensaje:
        return []
    halladas = []
    for pieza in piezas:
        claves = {tuple(_palabras(c)) for c in pieza.get("palabras") or [] if isinstance(c, str)}
        aciertos = sum(1 for c in claves if _contiene(mensaje, list(c)))
        if aciertos:
            halladas.append(Coincidencia(pieza, aciertos))
    return sorted(
        halladas, key=lambda c: (-c.aciertos, normalizar(c.pieza.get("nombre")), str(c.pieza["id"]))
    )


def _recortar(texto: str, maximo: int) -> str:
    texto = " ".join(texto.split())
    return texto if len(texto) <= maximo else texto[: maximo - 1] + "…"


def lista_para_elegir(halladas: list[Coincidencia]) -> Propuesta:
    filas = []
    for c in halladas[:MAX_FILAS]:
        fila = {
            "id": PREFIJO_FILA + str(c.pieza["id"]),
            "title": _recortar(str(c.pieza.get("nombre") or ""), 24),
        }
        if c.pieza.get("descripcion"):
            fila["description"] = _recortar(str(c.pieza["descripcion"]), 72)
        filas.append(fila)
    contenido = ContenidoInteractivo(type="interactive", body=ELEGIR, button_text=BOTON_LISTA, rows=filas)
    return PropuestaInteractiva(respuesta=ELEGIR, contenido=contenido, motivo="material:lista")


def propuesta_de_pieza(pieza: dict, enlace: str, linea: str | None) -> Propuesta:
    """El mensaje con la pieza. Imagen y video: la línea y el nombre de pie. PDF: la línea de pie y el nombre
    como archivo. Audio: nada. Un enlace sale como texto."""
    nombre = " ".join(str(pieza.get("nombre") or "").split())
    linea = " ".join((linea or LINEA_NEUTRA).split())
    motivo = f"material:{pieza['id']}"
    if pieza["tipo"] == "ENLACE":
        return Propuesta(respuesta=f"{linea}\n{nombre}\n{enlace}"[:4096], motivo=motivo)
    tipo = MEDIO[pieza["tipo"]]
    campos: dict = {"type": "media", "kind": tipo, "link": enlace}
    if tipo in ("image", "video"):
        campos["caption"] = f"{linea}\n{nombre}"[:1024]
    elif tipo == "document":
        campos["caption"] = linea[:1024]
        campos["filename"] = (nombre.replace("/", "-") or "archivo")[:230] + ".pdf"
    contenido = ContenidoMedio(**campos)
    return PropuestaMaterial(
        respuesta=campos.get("caption") or nombre or tipo, contenido=contenido, motivo=motivo
    )


def _texto(turno: dict) -> str:
    """Lo último que la persona escribió; solo texto (un botón o una foto no piden material)."""
    entradas = turno.get("entradas") or []
    if not entradas or entradas[-1].get("tipo") != "text":
        return ""
    return entradas[-1].get("texto") or ""


def _fila_elegida(turno: dict) -> str | None:
    entradas = turno.get("entradas") or []
    if not entradas:
        return None
    elegida = opcion_elegida(entradas[-1].get("contenido") or {})
    return elegida[len(PREFIJO_FILA) :] if elegida.startswith(PREFIJO_FILA) else None


class Material:
    MODELO = MODELO

    def __init__(self, crm_material=None):
        self.crm = crm_material

    async def atender(self, turno: dict) -> Propuesta | None:
        piezas = piezas_de(turno)
        if not piezas or self.crm is None:
            return None
        elegida = _fila_elegida(turno)
        if elegida is not None:
            pieza = next((p for p in piezas if str(p["id"]) == elegida), None)
            return await self._enviar(turno, pieza, pedida=True) if pieza else self._ya_no_esta()
        halladas = coincidencias(_texto(turno), piezas)
        if not halladas:
            return None
        if len(halladas) == 1:
            return await self._enviar(turno, halladas[0].pieza)
        return lista_para_elegir(halladas)

    @staticmethod
    def _ya_no_esta() -> Propuesta:
        return Propuesta(respuesta=NO_DISPONIBLE, motivo="material:ya_no_disponible")

    async def _enviar(self, turno: dict, pieza: dict, pedida: bool = False) -> Propuesta | None:
        """`pedida`: la persona tocó esa fila. Si el CRM ya no la entrega, a quien la tocó se le dice; a quien
        solo escribió una palabra no se le contesta nada de esto y el turno sigue como siempre."""
        try:
            dato = await self.crm.enlace(turno["cuenta_id"], str(pieza["id"]))
        except ErrorDominio:
            # El CRM no entregó el enlace (caído o fuera de contrato): no se inventa nada, pasa a una persona.
            return Propuesta(respuesta=NO_SALIO, derivar=True, motivo=f"material:sin_enlace:{pieza['id']}")
        if dato is None:
            return self._ya_no_esta() if pedida else None
        linea = (turno.get("marca") or {}).get("material_linea")
        return propuesta_de_pieza(pieza, dato.enlace, linea if isinstance(linea, str) else None)
