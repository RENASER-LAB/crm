import asyncio

from renaser_conversacion.dominio import captacion, menu
from renaser_conversacion.dominio.presupuesto import SIN_PROVEEDOR
from renaser_conversacion.infraestructura.medios import propuesta_por_medios
from renaser_conversacion.workers.cola import Cola


class Turnos:
    def __init__(self, almacen, coordinador, herramientas=None):
        self.cola = Cola(almacen)
        self.coordinador = coordinador
        self.herramientas = herramientas

    async def una_vez(self) -> bool:
        turno = await asyncio.to_thread(self.cola.tomar)
        if not turno:
            return False
        # Solo se comparte contexto de esta conversación; nunca leases o credenciales.
        contexto = {k: turno[k] for k in ("historial", "entradas", "publicaciones", "interlocutor")}
        # Adjuntos no procesables y audio incierto se resuelven antes de herramientas y modelo.
        propuesta, modelo, consumo = propuesta_por_medios(turno["entradas"]), "medios-v1", SIN_PROVEEDOR
        if not propuesta:
            # Quien llega desde una publicación en redes: saludo, nombre, ciudad y grupo.
            propuesta = captacion.atender(turno, self.cola.almacen.settings.grupo_whatsapp_url)
            modelo = captacion.MODELO if propuesta else modelo
        if not propuesta:
            # Un saludo o una respuesta al menú: opciones y seguimiento, no «te escribe el equipo».
            propuesta = menu.atender(turno, con_inscripcion=self.herramientas is not None)
            modelo = menu.MODELO if propuesta else modelo
        if not propuesta and self.herramientas:
            propuesta, modelo = await self.herramientas.atender_turno(turno), "determinista-comercial-v1"
        if not propuesta:
            modelo = self.coordinador.nombre
            medir = getattr(self.coordinador, "responder_medido", None)
            if medir:
                referencia = (
                    f"turno:{turno['id']}:{turno['ultima_entrada_secuencia']}:{turno['worker_token']}"
                )
                propuesta, consumo = await medir(contexto, ambito=turno["ambito"], referencia=referencia)
            else:
                propuesta, consumo = await self.coordinador.responder(contexto), None
        await asyncio.to_thread(self.cola.completar, turno, propuesta, modelo, consumo)
        return True
