"""Cliente hacia EX (spec 007), con el molde de `ClienteCRM`.

Solo HTTPS, un semáforo, un tiempo máximo por llamada, peticiones firmadas y errores de dominio:
`ex_temporal` (reintentable: tiempo agotado, red, `401`, `429` o `5xx`), `ex_rechazo` y
`ex_protocolo_invalido`. Las respuestas esperadas (`200`, `204` y los `404`/`409` de `/vinculos`) se
interpretan, no se lanzan como error.

El circuito evita que, con EX caído, el worker (un bucle secuencial) espere el tiempo máximo en cada
turno: tras `circuito_fallos` errores reintentables seguidos deja de llamar `circuito_abierto_s`.

Con `CONVERSATION_EX_MODE=fake`, `ExFake` responde desde la base del servicio, sin red.

Contrato v2 (spec 014): `contexto` llama a `/api/v2/integraciones/whatsapp/contexto` solo con
`CONVERSATION_EX_VERSION=2`; con 1 no se llama nunca (`ex_version_1`). `404 SIN_ACCESO` se interpreta
(`SinAccesoEX`); una respuesta fuera de contrato es `ex_protocolo_invalido` y no se usa ninguno de sus
datos.
"""

import asyncio
import hashlib
import hmac
import logging
import re
import time

import httpx
from pydantic import BaseModel, SecretStr, ValidationError

from renaser_conversacion.dominio.contrato_ex import (
    AnunciosEX,
    ContextoEX,
    ErrorEX,
    EsperaEX,
    ListadoEX,
    NovedadesEX,
    NovedadEX,
    PeticionContexto,
    PeticionTelefono,
    PeticionVinculo,
    PostulacionEX,
    RechazoVinculo,
    ResultadoRecordatorio,
    SinAccesoEX,
    VinculoEX,
)
from renaser_conversacion.dominio.modelos import ErrorDominio, ahora
from renaser_conversacion.infraestructura import ex_simulado

PREFIJO = "/api/v1/integraciones/whatsapp"
PREFIJO_V2 = "/api/v2/integraciones/whatsapp"
VENTANA_FIRMA_S = 300
MAX_RESPUESTA = 64 * 1024
RECHAZOS_VINCULO = {404: {"SIN_ANUNCIO"}, 409: {"PROCESO_TERMINADO", "BETA_APAGADA"}}
_MARCA = re.compile(r"^[0-9]{1,12}$")
_FIRMA = re.compile(r"^[0-9a-fA-F]{64}$")
logger = logging.getLogger("renaser.ex")


def firmar(secreto: bytes, marca: str, ruta: str, cuerpo: bytes) -> str:
    """HMAC-SHA256 en hexadecimal de `marca + "." + ruta + "." + cuerpo` (igual en las dos direcciones)."""
    return hmac.new(
        secreto, marca.encode() + b"." + ruta.encode() + b"." + cuerpo, hashlib.sha256
    ).hexdigest()


def firma_valida(
    secreto: bytes, marca: str, firma: str, ruta: str, cuerpo: bytes, ahora_s: float | None = None
) -> bool:
    """Compara en tiempo constante y rechaza una marca a más de 5 minutos de la hora del servidor."""
    if not secreto or not _MARCA.match(marca or "") or not _FIRMA.match(firma or ""):
        return False
    if abs((time.time() if ahora_s is None else ahora_s) - int(marca)) > VENTANA_FIRMA_S:
        return False
    return hmac.compare_digest(firma.lower(), firmar(secreto, marca, ruta, cuerpo))


def _protocolo(mensaje: str = "Respuesta de EX fuera de contrato") -> ErrorDominio:
    return ErrorDominio("ex_protocolo_invalido", mensaje, 502)


class Circuito:
    """En memoria: el worker es un único proceso y la API nunca llama a EX."""

    def __init__(self, fallos: int, abierto_s: float, reloj=time.monotonic):
        self.umbral, self.abierto_s, self.reloj = fallos, abierto_s, reloj
        self.fallos, self.hasta = 0, None

    def abierto(self) -> bool:
        return self.hasta is not None and self.reloj() < self.hasta

    def fallo(self):
        # Pasado el plazo, el siguiente intento es de prueba: si vuelve a fallar se abre otra vez.
        self.fallos += 1
        if self.fallos >= self.umbral:
            self.hasta = self.reloj() + self.abierto_s

    def exito(self):
        self.fallos, self.hasta = 0, None


class ClienteEX:
    def __init__(
        self,
        base_url: str,
        secreto_salida: SecretStr,
        timeout_s: float = 3,
        circuito_fallos: int = 3,
        circuito_abierto_s: float = 60,
        transport=None,
        reloj=time.monotonic,
        version: int = 1,
    ):
        url = httpx.URL(base_url)
        if url.scheme != "https":
            raise ValueError("EX requiere HTTPS")
        if url.username or url.password or url.query or url.fragment or url.path not in ("", "/"):
            raise ValueError("Configure únicamente el origen de EX, sin credenciales ni rutas en la URL")
        if not secreto_salida.get_secret_value() or not 0 < timeout_s <= 10:
            raise ValueError("Secreto de salida y timeout de EX requeridos")
        self._secreto = secreto_salida.get_secret_value().encode()
        self.timeout_s = timeout_s
        self.version = version
        self.circuito = Circuito(circuito_fallos, circuito_abierto_s, reloj)
        self.semaforo = asyncio.BoundedSemaphore(4)
        self.http = httpx.AsyncClient(
            base_url=base_url,
            follow_redirects=False,
            headers={"Accept": "application/json"},
            timeout=httpx.Timeout(timeout_s),
            limits=httpx.Limits(max_connections=4, max_keepalive_connections=2),
            transport=transport,
        )

    async def aclose(self):
        await self.http.aclose()

    async def _post(self, ruta: str, peticion: BaseModel, prefijo: str = PREFIJO) -> httpx.Response:
        if self.circuito.abierto():
            raise ErrorDominio("ex_temporal", "EX no disponible (circuito abierto)", 503, True)
        path = prefijo + ruta
        cuerpo = peticion.model_dump_json().encode()
        marca = str(int(time.time()))
        cabeceras = {
            "Content-Type": "application/json",
            "X-Renaser-Marca": marca,
            "X-Renaser-Firma": firmar(self._secreto, marca, path, cuerpo),
        }
        try:
            async with asyncio.timeout(self.timeout_s):
                async with self.semaforo:
                    response = await self.http.post(path, content=cuerpo, headers=cabeceras)
        except (TimeoutError, httpx.TransportError):
            self.circuito.fallo()
            raise ErrorDominio("ex_temporal", "EX no respondió a tiempo", 503, True) from None
        # Un 401 puede ser un cambio de secreto a medias: se reintenta como los demás temporales.
        if response.status_code in (401, 429) or response.status_code >= 500:
            self.circuito.fallo()
            raise ErrorDominio("ex_temporal", "EX temporalmente no disponible", 503, True)
        self.circuito.exito()
        if 300 <= response.status_code < 400:
            raise _protocolo()
        if len(response.content) > MAX_RESPUESTA:
            raise _protocolo("Respuesta de EX fuera de límites")
        return response

    @staticmethod
    def _leer(response: httpx.Response, modelo):
        try:
            return modelo.model_validate_json(response.content)
        except ValidationError:
            raise _protocolo() from None

    @staticmethod
    def _rechazo(response: httpx.Response) -> ErrorDominio:
        return ErrorDominio("ex_rechazo", "EX rechazó la petición", response.status_code)

    async def vincular(self, telefono, wamid, texto, recibido_en) -> VinculoEX | RechazoVinculo:
        peticion = PeticionVinculo(telefono=telefono, wamid=wamid, texto=texto, recibidoEn=recibido_en)
        response = await self._post("/vinculos", peticion)
        if response.status_code == 200:
            return self._leer(response, VinculoEX)
        if response.status_code in RECHAZOS_VINCULO:
            error = self._leer(response, ErrorEX)
            # Otro código (p. ej. un 404 de una ruta equivocada) no es la respuesta del contrato: no
            # se borra la espera por él.
            if error.codigo not in RECHAZOS_VINCULO[response.status_code]:
                raise _protocolo()
            return RechazoVinculo(codigo=error.codigo, texto=error.texto)
        if response.status_code < 300:
            raise _protocolo()
        raise self._rechazo(response)

    async def anuncios(self, telefono) -> list[EsperaEX]:
        """Los anuncios vigentes del número que no llegaron al bot; EX los deja confirmados."""
        response = await self._post("/anuncios", PeticionTelefono(telefono=telefono))
        if response.status_code == 200:
            return self._leer(response, AnunciosEX).esperas
        if response.status_code < 300:
            raise _protocolo()
        raise self._rechazo(response)

    async def novedades(self, telefono) -> list[NovedadEX]:
        response = await self._post("/novedades", PeticionTelefono(telefono=telefono))
        if response.status_code == 200:
            return self._leer(response, NovedadesEX).novedades
        if response.status_code < 300:
            raise _protocolo()
        raise self._rechazo(response)

    async def baja(self, telefono) -> None:
        response = await self._post("/bajas", PeticionTelefono(telefono=telefono))
        if response.status_code >= 300:
            raise self._rechazo(response)

    async def resultado_recordatorio(self, peticion: ResultadoRecordatorio) -> None:
        """V97 de EX: cómo terminó en Meta un recordatorio a un invitado. `204` también si EX no lo conoce."""
        response = await self._post("/recordatorios/resultado", peticion)
        if response.status_code >= 300:
            raise self._rechazo(response)

    async def contexto(
        self, telefono, postulacion_ref: str | None = None, cursor: str | None = None
    ) -> ListadoEX | ContextoEX | SinAccesoEX:
        """C-3: el listado (sin referencia) o el detalle de una postulación propia. Solo lectura."""
        if self.version != 2:
            raise ErrorDominio("ex_version_1", "La integración con EX no ofrece el contrato v2", 404)
        peticion = PeticionContexto(telefono=telefono, postulacionRef=postulacion_ref, cursor=cursor)
        response = await self._post("/contexto", peticion, PREFIJO_V2)
        if response.status_code == 200:
            return self._leer(response, ContextoEX if postulacion_ref else ListadoEX)
        if response.status_code == 404:
            if self._leer(response, ErrorEX).codigo != "SIN_ACCESO":
                raise _protocolo()
            return SinAccesoEX()
        if response.status_code < 300:
            raise _protocolo()
        raise self._rechazo(response)


class ExFake:
    """EX simulado para desarrollo, pruebas y QA: responde desde la base del servicio, sin red.

    `/vinculos` devuelve, con una espera vigente, una postulación y una novedad por cada espera
    vigente (y por cada vínculo ya activo, como el EX real); sin espera, `404 SIN_ANUNCIO`.
    `/novedades` devuelve una novedad por vínculo activo. `/bajas` responde `204` y queda registrada, igual
    que `/recordatorios/resultado` (V97 de EX).
    `/contexto` (v2, spec 014): ver `infraestructura/ex_simulado.py`.
    """

    NOMBRE = "Postulante de prueba"
    NOVEDAD = NovedadEX(
        vacante="Vacante de prueba",
        titulo="Estamos calificando tus respuestas",
        texto="Estamos calificando tus respuestas. Suele tardar poco.",
    )
    SIN_ANUNCIO = "No encontramos tu aviso. Vuelve a pulsar «Escribir por WhatsApp» en el portal."

    def __init__(self, almacen, version: int = 1, fixtures: str = ""):
        self.almacen = almacen
        self.bajas: list[str] = []
        self.resultados_recordatorios: list[ResultadoRecordatorio] = []
        self.version = version
        self.fixtures = ex_simulado.cargar_fixtures(fixtures)

    def _postulaciones(self, telefono: str) -> tuple[list[str], list[str]]:
        with self.almacen.conexion() as conn:
            esperas = conn.execute(
                """SELECT postulacion_ref FROM espera_postulante WHERE telefono=%s AND caduca_en>now()
                ORDER BY created_at""",
                (telefono,),
            ).fetchall()
            activos = conn.execute(
                """SELECT postulacion_ref FROM vinculo_postulante WHERE telefono=%s AND estado='ACTIVO'
                ORDER BY created_at""",
                (telefono,),
            ).fetchall()
        return [r["postulacion_ref"] for r in esperas], [r["postulacion_ref"] for r in activos]

    async def vincular(self, telefono, wamid, texto, recibido_en) -> VinculoEX | RechazoVinculo:
        PeticionVinculo(telefono=telefono, wamid=wamid, texto=texto, recibidoEn=recibido_en)
        esperas, activos = await asyncio.to_thread(self._postulaciones, telefono)
        if not esperas:
            return RechazoVinculo(codigo="SIN_ANUNCIO", texto=self.SIN_ANUNCIO)
        refs = list(dict.fromkeys(activos + esperas))
        return VinculoEX(
            postulaciones=[PostulacionEX(postulacionRef=r) for r in refs],
            nombre=self.NOMBRE,
            novedades=[self.NOVEDAD] * min(len(refs), 8),
        )

    async def novedades(self, telefono) -> list[NovedadEX]:
        _, activos = await asyncio.to_thread(
            self._postulaciones, PeticionTelefono(telefono=telefono).telefono
        )
        return [self.NOVEDAD] * min(len(activos), 8)

    async def baja(self, telefono) -> None:
        self.bajas.append(PeticionTelefono(telefono=telefono).telefono)
        logger.info("EX simulado: baja registrada (%s en total)", len(self.bajas))

    async def resultado_recordatorio(self, peticion: ResultadoRecordatorio) -> None:
        self.resultados_recordatorios.append(ResultadoRecordatorio.model_validate(peticion.model_dump()))
        logger.info("EX simulado: resultado de recordatorio %s", peticion.resultado)

    def _contexto(self, peticion: PeticionContexto) -> ListadoEX | ContextoEX | SinAccesoEX:
        momento = ahora()
        with self.almacen.conexion() as conn:
            contextos = ex_simulado.consultables(conn, peticion.telefono, self.fixtures, momento)
        if peticion.postulacionRef is not None:
            return contextos.get(peticion.postulacionRef) or SinAccesoEX()
        return ex_simulado.listado(list(contextos.values()), peticion.cursor, momento) or SinAccesoEX()

    async def contexto(
        self, telefono, postulacion_ref: str | None = None, cursor: str | None = None
    ) -> ListadoEX | ContextoEX | SinAccesoEX:
        if self.version != 2:
            raise ErrorDominio("ex_version_1", "La integración con EX no ofrece el contrato v2", 404)
        peticion = PeticionContexto(telefono=telefono, postulacionRef=postulacion_ref, cursor=cursor)
        return await asyncio.to_thread(self._contexto, peticion)

    async def aclose(self):
        return None


def cliente_ex(settings, almacen) -> ClienteEX | ExFake | None:
    """Apagado no crea cliente ni realiza ninguna llamada."""
    if settings.ex_mode == "disabled":
        return None
    if settings.ex_mode == "fake":
        return ExFake(almacen, settings.ex_version, settings.ex_fake_contexto)
    return ClienteEX(
        settings.ex_base_url,
        settings.ex_secreto_salida,
        timeout_s=settings.ex_timeout_s,
        circuito_fallos=settings.circuito_fallos,
        circuito_abierto_s=settings.circuito_abierto_s,
        version=settings.ex_version,
    )
