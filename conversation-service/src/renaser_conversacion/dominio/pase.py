"""El pase a una persona (spec 042, R19): cuándo hay uno y cómo termina. El SQL es del repositorio."""

from typing import Protocol

from renaser_conversacion.dominio.atencion import cargar_conversacion
from renaser_conversacion.dominio.contratos import AlertaDelPase, PaseDeConversacion
from renaser_conversacion.dominio.modelos import ErrorDominio
from renaser_conversacion.dominio.pase_motivos import MOTIVOS, clasificar
from renaser_conversacion.dominio.pase_resumen import resumen_de_pase

ORIGEN_PORTERO = "PORTERO"


def origen_de(motivo: str) -> str:
    """Quién derivó, según el motivo crudo: el agente, una cita, un pago o el bot de botones."""
    if motivo.startswith("agente_"):
        return "AGENTE"
    if motivo.startswith("cita:"):
        return "CITA"
    return "PAGO" if clasificar(motivo) in ("pago", "captura_pago") else "BOT"


def resumen_del_agente(propuesta) -> str | None:
    """El `resumen` que el agente dio al pasar a una persona, si ejecutó esa herramienta en este turno."""
    for accion in getattr(propuesta, "acciones", ()):
        if accion.herramienta == "pasar_a_humano" and accion.estado == "EJECUTADA":
            return accion.parametros.get("resumen") or None
    return None


def vista_de_pase(pase: dict, alertas: list[dict]) -> PaseDeConversacion:
    """El pase como lo ve la consola: motivo legible, 3 líneas y alertas sin teléfonos."""
    return PaseDeConversacion(
        motivo=pase["motivo"],
        motivo_texto=MOTIVOS.get(pase["motivo"], MOTIVOS["otro"]).texto,
        resumen=pase["resumen"].split("\n"),
        estado=pase["estado"],
        abierto_en=pase["abierto_en"],
        alertas=[
            AlertaDelPase(
                nivel=a["nivel"],
                responsable=a["responsable_nombre"],
                estado=a["estado"],
                motivo=a["motivo"],
                enviada_en=a["enviada_en"],
            )
            for a in alertas
        ],
    )


class Repositorio(Protocol):
    def abrir_o_actualizar(self, conn, convo: dict, origen: str, motivo: str, resumen: str): ...
    def resolver(self, conn, conversacion_id, estado: str, desde: tuple[str, ...], por: str | None): ...
    def nombre_de(self, conn, conversacion_id) -> str | None: ...
    def vigentes(self, conn, conversaciones: list) -> dict: ...
    def auditar(self, conn, ambito: str, conversacion_id, actor: str, accion: str, datos: dict) -> None: ...


class Pases:
    def __init__(self, repositorio: Repositorio):
        self.repositorio = repositorio

    def abrir(
        self,
        conn,
        convo: dict,
        *,
        motivo: str,
        ultimo: str | None,
        marca: str | None,
        resumen_agente: str | None = None,
        origen: str | None = None,
        nombre: str | None = None,
        evento: str | None = None,
    ) -> None:
        """Abre el pase de la conversación o, si ya hay uno abierto, le cambia motivo y resumen. `nombre` y
        `evento` los da quien ya los sabe (el recordatorio de EX trae nombre y vacante); sin ellos, el nombre
        captado en la conversación."""
        clave = clasificar(motivo)
        resumen = resumen_de_pase(
            motivo=clave,
            nombre=nombre or self.repositorio.nombre_de(conn, convo["id"]),
            marca=marca,
            ultimo=ultimo,
            resumen_agente=resumen_agente,
            evento=evento,
        )
        pase = self.repositorio.abrir_o_actualizar(conn, convo, origen or origen_de(motivo), clave, resumen)
        if pase["nuevo"]:
            self.repositorio.auditar(
                conn, convo["ambito"], convo["id"], "bot", "pase:abrir", {"motivo": clave}
            )

    def atender(self, conn, convo: dict, operador) -> None:
        self._resolver(conn, convo, "ATENDIDO", ("ABIERTO",), str(operador), "pase:atender")

    def cerrar(self, conn, convo: dict, por: str) -> None:
        self._resolver(conn, convo, "CERRADO", ("ABIERTO", "ATENDIDO"), por, "pase:cerrar")

    def _resolver(self, conn, convo, estado, desde, por, accion) -> None:
        if self.repositorio.resolver(conn, convo["id"], estado, desde, por):
            self.repositorio.auditar(conn, convo["ambito"], convo["id"], por, accion, {})

    def vistas(self, conn, conversaciones: list) -> dict:
        """El pase vigente (abierto o atendido) de cada conversación que lo tenga, por id de conversación."""
        return {
            cid: vista_de_pase(pase, alertas)
            for cid, (pase, alertas) in self.repositorio.vigentes(conn, conversaciones).items()
        }

    def de_conversacion(self, conn, actor, conversation_id) -> PaseDeConversacion:
        cargar_conversacion(conn, actor, conversation_id, "chat:read")
        vista = self.vistas(conn, [conversation_id]).get(conversation_id)
        if vista is None:
            raise ErrorDominio("pase_no_disponible", "La conversación no tiene un pase vigente", 404)
        return vista
