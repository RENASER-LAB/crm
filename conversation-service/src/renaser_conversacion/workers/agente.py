"""El trabajador del agente con IA (spec 041, FR-47): un proceso propio con varias tareas.

Cada tarea toma turnos de los números con agente encendido (`Turnos.una_vez(modo="agente")`) y los atiende con
el mismo orden de siempre; la llamada al modelo (hasta 20 s) no frena `envios`, `medios`, `pagos` ni a los
números sin agente, que siguen en el worker general. Si este proceso está caído, a los `espera + 40 s` el worker
general toma el turno en modo respaldo (FR-51): nadie queda sin respuesta.
"""

import asyncio
import logging

from renaser_conversacion.agentes.coordinador import Coordinador, motor_configurado
from renaser_conversacion.dominio.operaciones import HerramientasNegocio
from renaser_conversacion.dominio.presupuesto import Presupuestos
from renaser_conversacion.infraestructura.agente_modelo import modelo_configurado
from renaser_conversacion.infraestructura.crm import ClienteCRM
from renaser_conversacion.infraestructura.ex import cliente_ex
from renaser_conversacion.infraestructura.postgres import Almacen
from renaser_conversacion.settings import Settings
from renaser_conversacion.workers.postulantes import PasoPostulantes
from renaser_conversacion.workers.turnos import Turnos

logger = logging.getLogger("renaser.agente")


async def tarea(turnos: Turnos, almacen: Almacen, numero: int) -> None:
    """Una tarea del trabajador: toma un turno del agente; sin trabajo, espera un instante."""
    while True:
        try:
            if not await asyncio.to_thread(almacen.listo):
                raise RuntimeError("Migraciones pendientes")
            if not await turnos.una_vez(modo="agente"):
                await asyncio.sleep(0.2)
        except asyncio.CancelledError:
            raise
        except Exception:
            logger.warning("Trabajador del agente %s detenido temporalmente; reintento", numero)
            await asyncio.sleep(1)


async def main() -> None:
    settings = Settings()
    if not settings.database_url.get_secret_value():
        raise RuntimeError("Configure CONVERSATION_DATABASE_URL; no existe almacenamiento en RAM")
    if settings.agente_modo == "apagado":
        raise RuntimeError(
            "El agente con IA está apagado (CONVERSATION_AGENTE_MODO=apagado): nada que atender"
        )
    almacen = Almacen(settings)
    almacen.abrir()
    crm = ClienteCRM.configurado(settings)
    if crm is None:
        raise RuntimeError("El agente con IA necesita el CRM configurado")
    herramientas = HerramientasNegocio(almacen, crm)
    ex = cliente_ex(settings, almacen)
    coordinador = Coordinador(settings, motor_configurado(settings), presupuestos=Presupuestos(almacen))
    turnos = Turnos(
        almacen,
        coordinador,
        herramientas,
        PasoPostulantes(almacen, ex) if ex else None,
        agente_modelo=modelo_configurado(settings),
    )
    try:
        await asyncio.gather(*(tarea(turnos, almacen, i) for i in range(settings.agente_trabajadores)))
    finally:
        await crm.http.aclose()
        if ex:
            await ex.aclose()
        almacen.cerrar()


if __name__ == "__main__":
    logging.basicConfig(level=logging.INFO)
    asyncio.run(main())
