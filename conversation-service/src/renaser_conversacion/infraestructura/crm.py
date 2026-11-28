"""Cliente aislado del CRM. Ningún 202/PENDIENTE se interpreta como éxito comercial."""

import asyncio
from typing import TypeVar
from uuid import UUID

import httpx
from pydantic import BaseModel, SecretStr, ValidationError

from renaser_conversacion.dominio.contratos import (
    AsistenciaCRM,
    AtribucionCRM,
    CapturaCRM,
    CobroCRM,
    EntradasQR,
    FlujoCRM,
    IdentidadResuelta,
    InteresRespuestaCRM,
    PagoMetodoCRM,
    RegistroCRM,
    ResolverIdentidad,
    ResultadoAplicacion,
    ResultadoOperacion,
    SobreIntegracion,
    SolicitudOperacion,
    SujetoCanal,
)
from renaser_conversacion.dominio.modelos import ErrorDominio, ahora, digest

T = TypeVar("T", bound=BaseModel)
PREFIJO = "/api/integraciones/conversacion/v1"


class ClienteCRM:
    @classmethod
    def configurado(cls, settings):
        """Sin origen configurado no se crea cliente ni se realiza ninguna llamada remota."""
        if not settings.crm_base_url:
            return None
        return cls(
            settings.crm_base_url,
            settings.crm_token,
            settings.crm_cuentas,
            timeout_s=settings.crm_timeout_s,
            permitir_http_local=settings.crm_permitir_http_local and settings.environment != "production",
        )

    def __init__(
        self,
        base_url: str,
        token: SecretStr,
        cuentas: frozenset[UUID],
        timeout_s: float = 2,
        transport=None,
        permitir_http_local: bool = False,
    ):
        url = httpx.URL(base_url)
        local = url.host in ("localhost", "127.0.0.1", "::1")
        if url.scheme != "https" and not (permitir_http_local and local and url.scheme == "http"):
            raise ValueError("CRM requiere HTTPS; HTTP solo se permite explícitamente en loopback de pruebas")
        if url.username or url.password or url.query or url.fragment or url.path not in ("", "/"):
            raise ValueError("Configure únicamente el origen del CRM, sin credenciales ni rutas en la URL")
        if not token.get_secret_value() or not cuentas or not 0 < timeout_s <= 10:
            raise ValueError("Credencial, cuentas y timeout del CRM requeridos")
        self.cuentas, self.timeout_s = cuentas, timeout_s
        self.semaforo = asyncio.BoundedSemaphore(4)
        self.http = httpx.AsyncClient(
            base_url=base_url,
            follow_redirects=False,
            headers={"Authorization": "Bearer " + token.get_secret_value(), "Accept": "application/json"},
            timeout=httpx.Timeout(timeout_s),
            limits=httpx.Limits(max_connections=4, max_keepalive_connections=2),
            transport=transport,
        )

    async def __aenter__(self):
        return self

    async def __aexit__(self, *args):
        await self.http.aclose()

    def exigir_sujeto(self, sujeto: SujetoCanal):
        self.exigir_cuenta(sujeto.account_id)

    def exigir_cuenta(self, cuenta_id: UUID):
        if cuenta_id not in self.cuentas:
            raise ErrorDominio("fuera_de_ambito", "Cuenta no autorizada para este cliente CRM", 403)

    async def _request(
        self, method: str, path: str, espera_s: float | None = None, aceptar: tuple[int, ...] = (), **kwargs
    ) -> httpx.Response:
        """`espera_s` alarga el plazo de una llamada que sabemos lenta (cobrar con Yape son dos llamadas del
        CRM a la
        pasarela); el resto usa el plazo corto de siempre. `aceptar`: respuestas de rechazo que la llamada
        sabe leer (el 409 de una agenda trae el motivo en el cuerpo) y no deben convertirse en error."""
        if espera_s is not None:
            kwargs["timeout"] = httpx.Timeout(espera_s)
        try:
            async with asyncio.timeout(espera_s or self.timeout_s):
                async with self.semaforo:
                    response = await self.http.request(method, PREFIJO + path, **kwargs)
        except (TimeoutError, httpx.TransportError):
            raise ErrorDominio("crm_temporal", "CRM temporalmente no disponible", 503, True) from None
        if response.status_code in (429, 500, 502, 503, 504):
            raise ErrorDominio("crm_temporal", "CRM temporalmente no disponible", 503, True)
        if response.status_code in aceptar:
            return response
        if response.status_code in (401, 403, 409, 422):
            raise ErrorDominio(
                "crm_rechazo", "CRM rechazó la autorización o la petición", response.status_code
            )
        if 300 <= response.status_code < 400 or response.status_code not in (200, 201, 202, 404):
            raise ErrorDominio("crm_protocolo_invalido", "Respuesta del CRM fuera de contrato", 502)
        return response

    @staticmethod
    def _json(response):
        if len(response.content) > 1024 * 1024:
            raise ErrorDominio("crm_protocolo_invalido", "Respuesta del CRM fuera de límites", 502)
        try:
            return response.json()
        except ValueError:
            raise ErrorDominio("crm_protocolo_invalido", "Respuesta del CRM fuera de contrato", 502) from None

    def _modelo(self, response, modelo: type[T]) -> T:
        try:
            resultado = modelo.model_validate(self._json(response))
        except ValidationError:
            raise ErrorDominio("crm_protocolo_invalido", "Respuesta del CRM fuera de contrato", 502) from None
        if response.status_code == 202 and (
            not isinstance(resultado, ResultadoOperacion) or resultado.estado != "PENDIENTE"
        ):
            raise ErrorDominio("crm_protocolo_invalido", "Un 202 solo admite una operación pendiente", 502)
        return resultado

    async def consultar_operacion(self, solicitud: SolicitudOperacion) -> ResultadoOperacion | None:
        self.exigir_sujeto(solicitud.subject_ref)
        response = await self._request(
            "GET",
            f"/operaciones/{solicitud.operation_id}",
            params={"account_id": str(solicitud.subject_ref.account_id)},
        )
        if response.status_code == 404:
            return None
        resultado = self._modelo(response, ResultadoOperacion)
        self._validar_resultado(resultado, solicitud)
        return resultado

    def _observacion(self, sobre: SobreIntegracion) -> CapturaCRM:
        try:
            sobre = SobreIntegracion.model_validate(sobre.model_dump(mode="json"))
            captura = CapturaCRM.model_validate(sobre.payload)
        except ValidationError:
            raise ErrorDominio("observacion_invalida", "Observación fuera de contrato", 422) from None
        self.exigir_sujeto(captura.subject_ref)
        if (
            sobre.type != "observacion.captada"
            or sobre.origin != "conversation-service"
            or sobre.entity_type != "observacion"
            or sobre.entity_id != captura.observacion_id
        ):
            raise ErrorDominio("observacion_invalida", "Origen o entidad de observación inválidos", 422)
        return captura

    def _resultado_observacion(self, response, sobre):
        resultado = self._modelo(response, ResultadoAplicacion)
        if resultado.event_id != sobre.event_id:
            raise ErrorDominio("crm_protocolo_invalido", "El resultado no corresponde al evento", 502)
        return resultado

    async def consultar_observacion(self, sobre: SobreIntegracion) -> ResultadoAplicacion | None:
        captura = self._observacion(sobre)
        response = await self._request(
            "GET",
            f"/observaciones/{sobre.event_id}",
            params={"account_id": str(captura.subject_ref.account_id)},
        )
        if response.status_code == 404:
            return None
        return self._resultado_observacion(response, sobre)

    async def registrar_observacion(self, sobre: SobreIntegracion) -> ResultadoAplicacion:
        self._observacion(sobre)
        conocido = await self.consultar_observacion(sobre)
        if conocido:
            return conocido
        try:
            response = await self._request(
                "POST",
                "/observaciones",
                json=sobre.model_dump(mode="json"),
                headers={"Idempotency-Key": str(sobre.event_id)},
            )
            if response.status_code == 404:
                raise ErrorDominio("crm_adaptador_ausente", "Adaptador CRM todavía no disponible", 503, True)
            return self._resultado_observacion(response, sobre)
        except ErrorDominio as error:
            if not error.retryable:
                raise
        # Si el POST pudo aplicar el efecto, solo el resultado persistido confirma su éxito.
        conocido = await self.consultar_observacion(sobre)
        if conocido:
            return conocido
        raise ErrorDominio("crm_temporal", "Resultado de la observación aún no disponible", 503, True)

    # Eventos del servicio que el CRM aplica con el protocolo de las observaciones: tipo del sobre,
    # entidad, modelo del payload, campo con el id de la entidad y ruta.
    EVENTOS = {
        "atribucion.campana": ("atribucion", AtribucionCRM, "atribucion_id", "/atribuciones"),
        "flujo.respondido": ("flujo", FlujoCRM, "flujo_id", "/flujos"),
        "interes.respuesta": (
            "interes_mensaje",
            InteresRespuestaCRM,
            "interes_mensaje_id",
            "/interes-respuestas",
        ),
    }

    def _evento(self, sobre: SobreIntegracion):
        entidad, modelo, campo, ruta = self.EVENTOS.get(sobre.type, (None, None, None, None))
        try:
            sobre = SobreIntegracion.model_validate(sobre.model_dump(mode="json"))
            payload = modelo.model_validate(sobre.payload) if modelo else None
        except ValidationError:
            payload = None
        if payload is None:
            raise ErrorDominio("evento_invalido", "Evento fuera de contrato", 422)
        self.exigir_sujeto(payload.subject_ref)
        if (
            sobre.origin != "conversation-service"
            or sobre.entity_type != entidad
            or sobre.entity_id != getattr(payload, campo)
        ):
            raise ErrorDominio("evento_invalido", "Origen o entidad del evento inválidos", 422)
        return payload, ruta

    async def consultar_evento(self, sobre: SobreIntegracion) -> ResultadoAplicacion | None:
        payload, ruta = self._evento(sobre)
        response = await self._request(
            "GET", f"{ruta}/{sobre.event_id}", params={"account_id": str(payload.subject_ref.account_id)}
        )
        if response.status_code == 404:
            return None
        return self._resultado_observacion(response, sobre)

    async def registrar_evento(self, sobre: SobreIntegracion) -> ResultadoAplicacion:
        """Mismo protocolo que las observaciones: reconciliar, POST idempotente, reconciliar."""
        _, ruta = self._evento(sobre)
        conocido = await self.consultar_evento(sobre)
        if conocido:
            return conocido
        try:
            response = await self._request(
                "POST",
                ruta,
                json=sobre.model_dump(mode="json"),
                headers={"Idempotency-Key": str(sobre.event_id)},
            )
            if response.status_code == 404:
                raise ErrorDominio("crm_adaptador_ausente", "Adaptador CRM todavía no disponible", 503, True)
            return self._resultado_observacion(response, sobre)
        except ErrorDominio as error:
            if not error.retryable:
                raise
        conocido = await self.consultar_evento(sobre)
        if conocido:
            return conocido
        raise ErrorDominio("crm_temporal", "Resultado del evento aún no disponible", 503, True)

    async def registrar_experimento_envio(self, cuerpo: dict, clave: str) -> None:
        """Un envío de un paso A/B (spec 043). El CRM guarda la etapa de la persona en ese momento; repetirlo
        con la misma clave es inocuo. Un rechazo definitivo es un `ErrorDominio` que no se reintenta."""
        self.exigir_cuenta(UUID(cuerpo["account_id"]))
        response = await self._request(
            "POST", "/experimentos/envios", json=cuerpo, headers={"Idempotency-Key": clave}
        )
        if response.status_code == 404:
            raise ErrorDominio("crm_adaptador_ausente", "Adaptador CRM todavía no disponible", 503, True)

    @staticmethod
    def _validar_resultado(resultado: ResultadoOperacion, solicitud: SolicitudOperacion):
        if resultado.operation_id != solicitud.operation_id:
            raise ErrorDominio("crm_protocolo_invalido", "El resultado no corresponde a la operación", 502)
        if resultado.request_hash != digest(solicitud.model_dump(mode="json", exclude_none=True)):
            raise ErrorDominio("idempotencia_conflicto", "Mismo identificador con contenido distinto", 409)

    @staticmethod
    def _pendiente(solicitud: SolicitudOperacion) -> ResultadoOperacion:
        return ResultadoOperacion(
            operation_id=solicitud.operation_id,
            estado="PENDIENTE",
            request_hash=digest(solicitud.model_dump(mode="json", exclude_none=True)),
            reason="resultado_desconocido",
            as_of=ahora(),
        )

    async def aplicar(self, solicitud: SolicitudOperacion) -> ResultadoOperacion:
        self.exigir_sujeto(solicitud.subject_ref)
        # Reconciliar primero evita repetir tras perder un ACK; el hash verifica el contenido.
        try:
            conocido = await self.consultar_operacion(solicitud)
        except ErrorDominio as error:
            if not error.retryable:
                raise
            return self._pendiente(solicitud)
        if conocido:
            return conocido
        if solicitud.expires_at <= ahora():
            return self._pendiente(solicitud).model_copy(
                update={"estado": "EXPIRADA", "reason": "peticion_caducada"}
            )
        try:
            response = await self._request(
                "POST",
                "/operaciones",
                json=solicitud.model_dump(mode="json", exclude_none=True),
                headers={"Idempotency-Key": str(solicitud.operation_id)},
            )
            if response.status_code == 404:
                raise ErrorDominio("crm_adaptador_ausente", "Adaptador CRM todavía no disponible", 503, True)
            resultado = self._modelo(response, ResultadoOperacion)
            self._validar_resultado(resultado, solicitud)
            return resultado
        except ErrorDominio as error:
            if not error.retryable:
                raise
        try:
            return await self.consultar_operacion(solicitud) or self._pendiente(solicitud)
        except ErrorDominio as error:
            if not error.retryable:
                raise
            return self._pendiente(solicitud)

    async def entradas_qr(self, solicitud: SolicitudOperacion) -> EntradasQR:
        """QR vigentes de una operación ya aplicada; nunca una URL, solo bytes autorizados.

        Ruta Java requerida (scope crm:tickets:read):
        GET /operaciones/{operation_id}/entradas?account_id=... -> EntradasQR, Cache-Control no-store.
        """
        self.exigir_sujeto(solicitud.subject_ref)
        if solicitud.operation.type not in ("REENVIAR_QR", "CONFIRMAR_PARTICIPACION", "INSCRIBIR"):
            raise ErrorDominio("qr_no_aplicable", "La operación no entrega entradas", 422)
        response = await self._request(
            "GET",
            f"/operaciones/{solicitud.operation_id}/entradas",
            params={"account_id": str(solicitud.subject_ref.account_id)},
        )
        if response.status_code == 404:
            # Sin la ruta desplegada no se distingue de un recurso inexistente: reintentar con límite.
            raise ErrorDominio("crm_adaptador_ausente", "Entradas del CRM todavía no disponibles", 503, True)
        if response.status_code != 200:
            raise ErrorDominio("crm_protocolo_invalido", "Entradas del CRM fuera de contrato", 502)
        entradas = self._modelo(response, EntradasQR)
        # Una inscripción no trae registro: lo dice el resultado y lo comprueba quien entrega.
        if entradas.operation_id != solicitud.operation_id or (
            solicitud.operation.type != "INSCRIBIR"
            and entradas.registro_id != solicitud.operation.registro_id
        ):
            raise ErrorDominio("crm_protocolo_invalido", "Las entradas no corresponden a la operación", 502)
        try:
            for item in entradas.items:
                item.png()
        except ValueError:
            raise ErrorDominio("crm_protocolo_invalido", "Imagen QR fuera de contrato", 502) from None
        return entradas

    async def feed_publicaciones(self, cuenta: UUID, cursor: str | None, limit: int = 50) -> dict:
        """Catálogo vigente que publica el CRM (eventos, campañas y sus retiradas), por cursor."""
        params: dict = {"account_id": str(cuenta), "limit": limit}
        if cursor:
            params["cursor"] = cursor
        response = await self._request("GET", "/publicaciones", params=params)
        data = response.json() if response.status_code == 200 else None
        if (
            not isinstance(data, dict)
            or set(data) != {"items", "next_cursor"}
            or not isinstance(data["items"], list)
        ):
            raise ErrorDominio("crm_protocolo_invalido", "Feed de publicaciones fuera de contrato", 502)
        return data

    async def resolver_identidad(self, solicitud: ResolverIdentidad) -> IdentidadResuelta:
        self.exigir_sujeto(solicitud.subject_ref)
        data = solicitud.model_dump(mode="json", exclude_none=True)
        response = await self._request(
            "POST",
            "/identidades/resolver",
            json=data,
            headers={"Idempotency-Key": "identidad:" + digest(data)},
        )
        if response.status_code == 404:
            raise ErrorDominio("crm_adaptador_ausente", "Adaptador CRM todavía no disponible", 503, True)
        resultado = self._modelo(response, IdentidadResuelta)
        if resultado.subject_ref != solicitud.subject_ref:
            raise ErrorDominio(
                "crm_protocolo_invalido", "La identidad no corresponde al sujeto acreditado", 502
            )
        return resultado

    async def _lectura(
        self,
        ruta: str,
        identidad: IdentidadResuelta,
        modelo: type[T],
        evento_id: UUID | None,
        limit: int,
        cursor: str | None,
    ) -> dict:
        self.exigir_sujeto(identidad.subject_ref)
        if identidad.estado != "VINCULADA" or not 1 <= limit <= 100 or (cursor and len(cursor) > 2048):
            raise ErrorDominio(
                "lectura_no_autorizada", "Vínculo verificado y paginación válida requeridos", 422
            )
        params = {
            "account_id": str(identidad.subject_ref.account_id),
            "vinculo_id": str(identidad.vinculo_id),
            "conversation_id": str(identidad.subject_ref.conversation_id),
            "limit": limit,
        }
        if evento_id:
            params["evento_id"] = str(evento_id)
        if cursor:
            params["cursor"] = cursor
        response = await self._request("GET", ruta, params=params)
        if response.status_code == 404:
            raise ErrorDominio("crm_recurso_no_visible", "Recurso no visible", 404)
        if response.status_code != 200:
            raise ErrorDominio("crm_protocolo_invalido", "Listado del CRM fuera de contrato", 502)
        data = self._json(response)
        if (
            not isinstance(data, dict)
            or set(data) != {"items", "next_cursor"}
            or not isinstance(data["items"], list)
            or len(data["items"]) > limit
            or not (
                data["next_cursor"] is None
                or isinstance(data["next_cursor"], str)
                and len(data["next_cursor"]) <= 2048
            )
        ):
            raise ErrorDominio("crm_protocolo_invalido", "Listado del CRM fuera de contrato", 502)
        try:
            return {
                "items": [modelo.model_validate(item) for item in data["items"]],
                "next_cursor": data["next_cursor"],
            }
        except ValidationError:
            raise ErrorDominio("crm_protocolo_invalido", "Listado del CRM fuera de contrato", 502) from None

    async def cobro(
        self, identidad: IdentidadResuelta, registro_id: UUID, campana_id: UUID | None = None
    ) -> CobroCRM:
        """La instrucción de pago de un registro (spec 018). Crea la orden en el CRM si hace falta.

        `campana_id` (spec 021): la oferta que la persona eligió cuando el evento tiene varias distintas."""
        self.exigir_sujeto(identidad.subject_ref)
        if identidad.estado != "VINCULADA":
            raise ErrorDominio("cobro_no_autorizado", "Vínculo verificado requerido", 422)
        response = await self._request(
            "POST",
            "/cobros",
            json={
                "subject_ref": identidad.subject_ref.model_dump(mode="json", exclude_none=True),
                "vinculo_id": str(identidad.vinculo_id),
                "registro_id": str(registro_id),
            }
            | ({"campana_id": str(campana_id)} if campana_id else {}),
        )
        return self._modelo(response, CobroCRM)

    async def cobro_metodo(
        self,
        identidad: IdentidadResuelta,
        registro_id: UUID,
        metodo: str,
        campana_id: UUID | None = None,
        yape: tuple[str, str] | None = None,
        espera_s: float = 25,
    ) -> PagoMetodoCRM:
        """La persona eligió cómo pagar (spec 022): tarjeta, CIP o Yape.

        `yape` = (celular, código de aprobación). El código es sensible: viaja solo en este cuerpo, no se
        guarda ni se
        escribe en un log aquí, y el CRM tampoco lo guarda."""
        self.exigir_sujeto(identidad.subject_ref)
        if identidad.estado != "VINCULADA":
            raise ErrorDominio("cobro_no_autorizado", "Vínculo verificado requerido", 422)
        cuerpo: dict = {
            "subject_ref": identidad.subject_ref.model_dump(mode="json", exclude_none=True),
            "vinculo_id": str(identidad.vinculo_id),
            "registro_id": str(registro_id),
            "metodo": metodo,
        }
        if campana_id:
            cuerpo["campana_id"] = str(campana_id)
        if yape:
            cuerpo["yape"] = {"celular": yape[0], "codigo": yape[1]}
        response = await self._request(
            "POST", "/cobros/metodo", espera_s=espera_s if yape else None, json=cuerpo
        )
        return self._modelo(response, PagoMetodoCRM)

    async def registros(
        self,
        identidad: IdentidadResuelta,
        evento_id: UUID | None = None,
        limit: int = 50,
        cursor: str | None = None,
    ) -> dict:
        return await self._lectura("/registros", identidad, RegistroCRM, evento_id, limit, cursor)

    async def asistencias(
        self,
        identidad: IdentidadResuelta,
        evento_id: UUID | None = None,
        limit: int = 50,
        cursor: str | None = None,
    ) -> dict:
        return await self._lectura("/asistencias", identidad, AsistenciaCRM, evento_id, limit, cursor)
