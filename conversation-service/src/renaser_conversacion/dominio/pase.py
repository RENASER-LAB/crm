"""El pase a una persona (spec 042, R19): cuándo hay uno y cómo termina. El SQL es del repositorio."""

from typing import Protocol

from renaser_conversacion.dominio.pase_motivos import clasificar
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


class Repositorio(Protocol):
    def abrir_o_actualizar(self, conn, convo: dict, origen: str, motivo: str, resumen: str): ...
    def resolver(self, conn, conversacion_id, estado: str, desde: tuple[str, ...], por: str | None): ...
    def nombre_de(self, conn, conversacion_id) -> str | None: ...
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
    ) -> None:
        """Abre el pase de la conversación o, si ya hay uno abierto, le cambia motivo y resumen."""
        clave = clasificar(motivo)
        resumen = resumen_de_pase(
            motivo=clave,
            nombre=self.repositorio.nombre_de(conn, convo["id"]),
            marca=marca,
            ultimo=ultimo,
            resumen_agente=resumen_agente,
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
