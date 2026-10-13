from fastapi import Request
from starlette.concurrency import run_in_threadpool

from renaser_conversacion.dominio.modelos import ErrorDominio
from renaser_conversacion.infraestructura.autenticacion import Autenticacion


async def principal(request: Request, *, escritura: bool = False) -> dict:
    auth = Autenticacion(request.app.state.almacen)
    authorization = request.headers.get("Authorization")
    if authorization:
        scheme, _, token = authorization.partition(" ")
        if scheme.lower() != "bearer" or not token or " " in token:
            raise ErrorDominio("credencial_invalida", "Credencial de servicio inválida", 401)
        return await run_in_threadpool(auth.servicio, token)
    return await run_in_threadpool(
        auth.sesion,
        request.cookies.get("renaser_session", ""),
        request.headers.get("X-CSRF-Token", "") if escritura else None,
    )
