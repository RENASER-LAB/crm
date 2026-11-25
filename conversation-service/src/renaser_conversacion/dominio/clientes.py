"""Tratar al cliente como cliente (spec 040, C8, FR-40 a FR-44).

Una persona marcada «Cliente» por el equipo (copia `cliente_cuenta`, empujada por el CRM a cada número de
su marca) no recibe la bienvenida de lead nuevo: ni el menú con «Próximos eventos / Inscribirme», ni la
captación (nombre, ciudad, grupo), ni la bienvenida genérica de la cuenta. Se le saluda con el texto de la
marca para clientes (`facts.mensaje_cliente`) o, sin él, con uno neutro de código que no nombra ninguna
marca, y solo una vez por ventana de 24 h. Su consulta la atienden la guía y el cerebro de la marca y, lo
que no se sabe, una persona.

Solo reemplaza lo que sería de «lead nuevo». La frase de una campaña, un código, un botón, el material y la
cita corren antes y funcionan igual para cualquiera (FR-42); la baja y la atención humana mandan (FR-43);
ser cliente de una marca no lo es de otra: la copia es por número y el CRM solo empuja a los números de la
marca (FR-44).
"""

import re
from datetime import timedelta

from renaser_conversacion.dominio import menu
from renaser_conversacion.dominio.generico import cerebro_de
from renaser_conversacion.dominio.modelos import Propuesta, ahora

MODELO = "cliente-v1"
VENTANA = timedelta(hours=24)
MAX_TEXTO = 600
NEUTRO = (
    "¡Hola{nombre}! Ya eres parte de nuestra comunidad. Escríbenos tu consulta o dinos si prefieres "
    "hablar con una persona."
)
_ESPACIO_ANTES = re.compile(r"\s+([,.;:!?])")


class PropuestaCliente(Propuesta):
    """El saludo al cliente: `Cola.completar` anota `saludado_en` en la misma transacción que la respuesta,
    así un turno descartado no lo gasta."""

    saludo_cliente: bool = True


def texto_de_cliente(plantilla: str | None, nombre: str, programas: list[str], asistente: str) -> str:
    """El texto de la marca con `{nombre}`, `{programa}` y `{asistente}` llenos; sin él, el neutro."""
    base = (plantilla or "").strip()
    if not base:
        return NEUTRO.format(nombre=f" {nombre}" if nombre else "")
    texto = base.replace("{nombre}", nombre).replace("{programa}", ", ".join(programas))
    texto = texto.replace("{asistente}", asistente)
    return _ESPACIO_ANTES.sub(r"\1", " ".join(texto.split()))


class Clientes:
    MODELO = MODELO

    def __init__(self, almacen):
        self.almacen = almacen

    def de(self, turno: dict) -> list[dict]:
        """Los programas por los que esta persona es cliente de la marca de este número; vacío si no lo es.

        Una consulta por la clave primaria: un número sin clientes no paga nada más."""
        if turno.get("proveedor", "whatsapp") != "whatsapp":
            return []
        with self.almacen.conexion() as conn:
            return conn.execute(
                """SELECT programa,comprado_en,saludado_en FROM cliente_cuenta
                WHERE cuenta_id=%s AND interlocutor=%s ORDER BY programa""",
                (turno["cuenta_id"], turno["interlocutor"]),
            ).fetchall()

    @staticmethod
    def saludo_pendiente(clientes: list[dict], t=None) -> bool:
        """Todavía no se le saludó en esta ventana de 24 h."""
        t = t or ahora()
        return all(c["saludado_en"] is None or c["saludado_en"] <= t - VENTANA for c in clientes)

    def _nombre(self, turno: dict) -> str:
        with self.almacen.conexion() as conn:
            fila = conn.execute(
                """SELECT valor FROM observacion WHERE conversacion_id=%s AND campo='nombre'
                ORDER BY created_at DESC LIMIT 1""",
                (turno["id"],),
            ).fetchone()
        return " ".join(str(fila["valor"]).split()) if fila else ""

    def saludo(self, turno: dict, clientes: list[dict]) -> str:
        marca = turno.get("marca") or {}
        plantilla = marca.get("mensaje_cliente")
        return texto_de_cliente(
            plantilla if isinstance(plantilla, str) else None,
            self._nombre(turno),
            [c["programa"] for c in clientes],
            turno.get("cuenta_asistente_nombre") or "",
        )[:MAX_TEXTO]

    async def atender(self, turno: dict, clientes: list[dict], guias) -> Propuesta:
        """La respuesta a un cliente: su saludo si toca y la guía y el cerebro de la marca para su consulta.

        Un saludo suelto («hola») se responde solo con el saludo; con una consulta, el saludo va por delante
        de la respuesta de la guía. Lo que la guía no sabe pasa a una persona."""
        pendiente = self.saludo_pendiente(clientes)
        entrada = turno["entradas"][-1] if turno.get("entradas") else {}
        texto = (entrada.get("texto") or "").strip() if entrada.get("tipo") == "text" else ""
        if pendiente and (not texto or menu.es_saludo(texto)):
            return PropuestaCliente(respuesta=self.saludo(turno, clientes), motivo="cliente_saludo")
        datos = {"tipo": "GENERICO", "guia": turno.get("cuenta_guia") or "", "preguntas": cerebro_de(turno)}
        respuesta = await guias.atender(turno, datos)
        if not pendiente:
            return respuesta
        unida = f"{self.saludo(turno, clientes)}\n\n{respuesta.respuesta}"[:4096]
        return PropuestaCliente(
            respuesta=unida,
            derivar=respuesta.derivar,
            fuentes=respuesta.fuentes,
            motivo=f"cliente_saludo+{respuesta.motivo}",
        )
