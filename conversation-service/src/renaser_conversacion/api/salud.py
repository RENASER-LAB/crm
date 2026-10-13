from fastapi import APIRouter, Request
from fastapi.responses import JSONResponse
from starlette.concurrency import run_in_threadpool

router = APIRouter()


@router.get("/health/live")
def live():
    return {"status": "alive"}


@router.get("/health/ready")
async def ready(request: Request):
    listo = await run_in_threadpool(request.app.state.almacen.listo)
    return JSONResponse(
        status_code=200 if listo else 503,
        content={
            "status": "ready" if listo else "unavailable",
            "persistence": listo,
            "crm": "no_configurado",
            "channel": "fake",
        },
    )
