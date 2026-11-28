"""El estado del publicador asistido en la API (spec 044, G2). Solo lectura y sin teléfonos."""

from fastapi import APIRouter, Request
from pydantic import BaseModel
from starlette.concurrency import run_in_threadpool

from renaser_conversacion.api.acceso import principal
from renaser_conversacion.dominio.contratos import IdNuevo
from renaser_conversacion.dominio.modelos import ErrorDominio
from renaser_conversacion.infraestructura.autenticacion import Autenticacion

router = APIRouter(prefix="/v1")


class EstadoDelPublicador(BaseModel):
    modo: str
    entregadas: int
    sin_marcar: int
    marcadas: int
    fallidas: int


def _contar(almacen, actor: dict, account_id) -> dict:
    with almacen.conexion() as conn:
        cuenta = conn.execute("SELECT * FROM cuenta_canal WHERE id=%s", (account_id,)).fetchone()
        if not cuenta:
            raise ErrorDominio("cuenta_no_disponible", "Cuenta no disponible", 404)
        Autenticacion.vigente(conn, actor, "chat:read", account_id, cuenta["ambito"])
        return conn.execute(
            """SELECT
            count(DISTINCT publicacion_id) FILTER (WHERE estado='ENTREGADA') AS entregadas,
            count(DISTINCT publicacion_id) FILTER (WHERE estado='ENTREGADA' AND publicacion_id NOT IN (
                SELECT publicacion_id FROM estado_publicacion_envio WHERE estado='PUBLICADA')) AS sin_marcar,
            count(DISTINCT publicacion_id) FILTER (WHERE estado='PUBLICADA') AS marcadas,
            count(DISTINCT publicacion_id) FILTER (WHERE estado='FALLIDA') AS fallidas
            FROM estado_publicacion_envio"""
        ).fetchone()


@router.get("/publicador/estado", response_model=EstadoDelPublicador)
async def estado(request: Request, account_id: IdNuevo):
    """Cuántas publicaciones se entregaron, siguen sin marcar, se marcaron o fallaron (scope `chat:read`)."""
    actor = await principal(request)
    almacen = request.app.state.almacen
    conteo = await run_in_threadpool(_contar, almacen, actor, account_id)
    return EstadoDelPublicador(modo=almacen.settings.publicador_modo, **conteo)
