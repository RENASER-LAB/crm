"""Recorridos por campaña de una conversación, para depurar desde la consola (spec 012)."""

from fastapi import APIRouter, Request
from pydantic import BaseModel
from starlette.concurrency import run_in_threadpool

from renaser_conversacion.api.acceso import principal
from renaser_conversacion.dominio.atencion import cargar_conversacion
from renaser_conversacion.dominio.contratos import IdNuevo, RecorridoConversacion

router = APIRouter(prefix="/v1")


class ListaRecorridos(BaseModel):
    items: list[RecorridoConversacion]


def _listar(almacen, actor, conversation_id) -> ListaRecorridos:
    with almacen.conexion() as conn:
        cargar_conversacion(conn, actor, conversation_id, "chat:read")
        filas = conn.execute(
            "SELECT * FROM recorrido WHERE conversacion_id=%s ORDER BY created_at, id", (conversation_id,)
        ).fetchall()
    return ListaRecorridos(
        items=[
            RecorridoConversacion(
                recorrido_id=f["id"],
                conversation_id=f["conversacion_id"],
                campana_id=f["campana_id"],
                version=f["version"],
                paso=f["paso"],
                estado_canonico=f["estado_canonico"],
                abierto=f["abierto"],
                motivo_cierre=f["motivo_cierre"],
                datos=f["datos"],
                actualizado_en=f["actualizado_en"],
            )
            for f in filas
        ]
    )


@router.get("/recorridos", response_model=ListaRecorridos)
async def recorridos(request: Request, conversation_id: IdNuevo):
    """Los recorridos por campaña de una conversación (uno abierto como máximo), del más antiguo al más
    reciente. Scope `chat:read`."""
    actor = await principal(request)
    return await run_in_threadpool(_listar, request.app.state.almacen, actor, conversation_id)
