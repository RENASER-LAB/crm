import secrets

from fastapi import APIRouter, Request, Response
from pydantic import BaseModel, Field, SecretStr
from starlette.concurrency import run_in_threadpool

from renaser_conversacion.api.esquemas import SesionCreada
from renaser_conversacion.dominio.modelos import ErrorDominio
from renaser_conversacion.infraestructura.autenticacion import Autenticacion, huella

router = APIRouter()


class Login(BaseModel):
    login: str = Field(min_length=1, max_length=100)
    password: SecretStr = Field(min_length=1, max_length=1024)


class SesionRestaurada(SesionCreada):
    cuentas: list[str]


def restaurar(almacen, token):
    # El token CSRF original nunca se conserva en claro. Restaurar rota su hash.
    with almacen.conexion() as conn:
        sesion = conn.execute(
            "SELECT operador_id FROM sesion WHERE token_hash=%s", (huella(token),)
        ).fetchone()
        operador = (
            None
            if not sesion
            else conn.execute(
                "SELECT id,scopes,cuentas FROM operador WHERE id=%s AND activo FOR SHARE",
                (sesion["operador_id"],),
            ).fetchone()
        )
        if not operador:
            raise ErrorDominio("sesion_invalida", "Sesión inválida o expirada", 401)
        row = conn.execute(
            """SELECT * FROM sesion WHERE token_hash=%s AND operador_id=%s
            AND NOT revocada AND expires_at>now() FOR UPDATE""",
            (huella(token), operador["id"]),
        ).fetchone()
        if not row:
            raise ErrorDominio("sesion_invalida", "Sesión inválida o expirada", 401)
        csrf = secrets.token_urlsafe(32)
        conn.execute("UPDATE sesion SET csrf_hash=%s WHERE token_hash=%s", (huella(csrf), huella(token)))
        return {
            "csrf_token": csrf,
            "expires_at": row["expires_at"],
            "operador_id": row["operador_id"],
            "scopes": operador["scopes"],
            "cuentas": [str(c) for c in operador["cuentas"]],
        }


@router.get("/v1/sesion", response_model=SesionRestaurada)
async def restaurar_sesion(request: Request):
    return await run_in_threadpool(
        restaurar, request.app.state.almacen, request.cookies.get("renaser_session", "")
    )


@router.post("/v1/sesion", response_model=SesionCreada)
async def login(body: Login, request: Request, response: Response):
    auth = Autenticacion(request.app.state.almacen)
    result = await run_in_threadpool(
        auth.login,
        body.login,
        body.password.get_secret_value(),
        request.client.host if request.client else "desconocido",
    )
    response.set_cookie(
        "renaser_session",
        result.pop("token"),
        httponly=True,
        secure=request.app.state.settings.session_secure,
        samesite="strict",
        path="/v1",
        max_age=request.app.state.settings.session_hours * 3600,
    )
    return result


@router.delete("/v1/sesion", status_code=204)
async def logout(request: Request, response: Response):
    auth = Autenticacion(request.app.state.almacen)
    await run_in_threadpool(
        auth.logout, request.cookies.get("renaser_session", ""), request.headers.get("X-CSRF-Token", "")
    )
    response.delete_cookie("renaser_session", path="/v1")
