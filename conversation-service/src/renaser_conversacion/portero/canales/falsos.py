"""Canales falsos (uno por red) para pruebas y para el corredor `ESCR`. Nada de red real.

Permiten: ráfagas de eventos, fallos de envío programados por código de Meta, firma válida o inválida y eco.
La carga que entienden `normalizar` es la propia del falso: `{"object": red, "falso": [eventos...]}`; los
adaptadores reales parsean los formatos de Meta (T017, T021, T0xx).
"""

from __future__ import annotations

import hashlib
import hmac
import json
from collections import deque
from collections.abc import Iterable, Mapping
from dataclasses import dataclass
from datetime import UTC, datetime
from typing import Any

from renaser_conversacion.portero.canales.errores import clasificar_respuesta
from renaser_conversacion.portero.canales.historia import ConversacionHistoria, ErrorHistoria
from renaser_conversacion.portero.canales.puerto import (
    Capacidades,
    Contenido,
    ContextoEnvio,
    Credencial,
    CuentaRed,
    Destino,
    EventoEntrante,
    Persona,
    Resultado,
    Salud,
    TipoEvento,
    evento_id,
)
from renaser_conversacion.portero.canales.serial import evento_a_dict, evento_de_dict

CABECERA_FIRMA = "x-hub-signature-256"


def firmar(secreto: str, cuerpo: bytes) -> str:
    return "sha256=" + hmac.new(secreto.encode(), cuerpo, hashlib.sha256).hexdigest()


@dataclass(frozen=True, slots=True)
class Enviado:
    cuenta_id: str
    destino: Destino
    contenido: Contenido
    contexto: ContextoEnvio
    resultado: Resultado


class CanalFalso:
    red = "falso"
    _caps = Capacidades()

    def __init__(self, secretos: Iterable[str] = ("secreto-falso",), reloj=None) -> None:
        self.secretos = tuple(secretos)
        self.enviados: list[Enviado] = []
        self.respuestas_publicas: list[tuple[str, str, Resultado]] = []
        self.sondeo_cola: list[EventoEntrante] = []  # comentarios que el webhook "perdió"
        self.sondeos = 0
        self.historia: list[ConversacionHistoria] = []  # lo que Meta devolvería al leer el historial
        self.error_historia: ErrorHistoria | None = None
        self.lecturas_historia = 0
        self.token_vence_en: datetime | None = None
        self.webhook_suscrito: bool | None = True
        self._plan: deque[Resultado] = deque()
        self._contador = 0
        self._reloj = reloj or (lambda: datetime.now(UTC))

    # --- firma ---
    def firmar(self, cuerpo: bytes, secreto: str | None = None) -> dict[str, str]:
        return {CABECERA_FIRMA: firmar(secreto or self.secretos[0], cuerpo)}

    def firma_invalida(self, cuerpo: bytes) -> dict[str, str]:
        return {CABECERA_FIRMA: firmar("otro-secreto-que-no-es-el-nuestro", cuerpo)}

    def verificar(self, cabeceras: Mapping[str, str], cuerpo: bytes) -> bool:
        recibida = {k.lower(): v for k, v in cabeceras.items()}.get(CABECERA_FIRMA, "")
        return any(hmac.compare_digest(recibida, firmar(s, cuerpo)) for s in self.secretos)

    # --- entrada ---
    def evento(
        self,
        cuenta_externa: str,
        tipo: TipoEvento,
        *,
        id_proveedor: str | None = None,
        persona: str = "u1",
        **campos: Any,
    ) -> EventoEntrante:
        self._contador += 1
        id_prov = id_proveedor or f"{tipo.value.lower()}-{self._contador}"
        return EventoEntrante(
            evento_id=evento_id(self.red, cuenta_externa, id_prov),
            red=self.red,
            cuenta_externa=cuenta_externa,
            tipo=tipo,
            ocurrio_en=campos.pop("ocurrio_en", self._reloj()),
            persona=Persona(persona, f"@{persona}"),
            **campos,
        )

    def rafaga(
        self, cuenta_externa: str, n: int, texto: str = "CATALOGO", publicacion: str = "pub1"
    ) -> list[EventoEntrante]:
        """`n` comentarios de `n` personas distintas."""
        return [
            self.evento(
                cuenta_externa,
                TipoEvento.COMENTARIO,
                persona=f"u{i}",
                texto=texto,
                comentario_id=f"c{self._contador + 1}",
                publicacion=publicacion,
            )
            for i in range(n)
        ]

    def carga(self, eventos: Iterable[EventoEntrante], eco: Iterable[str] = ()) -> dict[str, Any]:
        """Carga cruda del falso. `eco` = ids de proveedor que Meta devolvería como eco propio."""
        return {
            "object": self.red,
            "falso": [evento_a_dict(e) for e in eventos],
            "eco": list(eco),
        }

    def cuerpo(self, carga: Mapping[str, Any]) -> bytes:
        return json.dumps(carga, sort_keys=True, separators=(",", ":")).encode()

    def normalizar(self, carga: Mapping[str, Any]) -> list[EventoEntrante]:
        if carga.get("object") != self.red:
            return []
        ecos = set(carga.get("eco", ()))
        salida = []
        for d in carga.get("falso", ()):
            e = evento_de_dict(d)
            if e.id_proveedor in ecos:
                continue  # eco o propio: se descarta aquí, nunca llega al motor
            salida.append(e)
        return salida

    # --- salida ---
    def programar_fallo(self, codigo: int | None, subcodigo: int | None = None, veces: int = 1) -> None:
        """El/los próximos envíos fallan como si Meta contestara con ese código (None = red caída)."""
        for _ in range(veces):
            if codigo is None:
                self._plan.append(Resultado.incierto("red caída (falso)"))
            else:
                cuerpo = {"error": {"code": codigo, "error_subcode": subcodigo, "message": "falso"}}
                self._plan.append(clasificar_respuesta(400, cuerpo))

    def programar_resultado(self, resultado: Resultado) -> None:
        self._plan.append(resultado)

    def _siguiente(self) -> Resultado:
        if self._plan:
            return self._plan.popleft()
        self._contador += 1
        return Resultado.entregado(f"{self.red}-msg-{self._contador}")

    def enviar(
        self, cuenta: CuentaRed, destino: Destino, contenido: Contenido, contexto: ContextoEnvio
    ) -> Resultado:
        r = self._siguiente()
        self.enviados.append(Enviado(cuenta.id, destino, contenido, contexto, r))
        return r

    def responder_comentario(self, cuenta: CuentaRed, comentario_id: str, texto: str) -> Resultado:
        r = self._siguiente()
        self.respuestas_publicas.append((cuenta.id, comentario_id, r))
        return r

    def publicaciones_recientes(self, cuenta: CuentaRed, n: int = 5) -> list[str]:
        return sorted({e.publicacion for e in self.sondeo_cola if e.publicacion})[:n]

    def sondear_comentarios(
        self, cuenta: CuentaRed, publicaciones: list[str], desde: datetime, tope: int = 30
    ) -> list[EventoEntrante]:
        self.sondeos += 1
        return [
            e
            for e in self.sondeo_cola
            if e.cuenta_externa == cuenta.id_externo
            and e.publicacion in publicaciones
            and e.ocurrio_en >= desde
        ][:tope]

    perfiles: dict[str, str | None] = {}  # persona_id -> nombre (None = Meta no lo da)
    consultas_perfil = 0

    def perfil_persona(self, cuenta: CuentaRed, persona_id: str) -> str | None:
        self.consultas_perfil += 1
        return self.perfiles.get(persona_id)

    def conversaciones_recientes(self, cuenta: CuentaRed, **_: Any) -> list[ConversacionHistoria]:
        self.lecturas_historia += 1
        if self.error_historia:
            raise self.error_historia
        return list(self.historia)

    def capacidades(self, cuenta: CuentaRed) -> Capacidades:
        return self._caps

    def salud(self, cuenta: CuentaRed) -> Salud:
        return Salud(
            ok=cuenta.activa,
            token_vence_en=self.token_vence_en,
            webhook_suscrito=self.webhook_suscrito,
        )

    def renovar(self, cuenta: CuentaRed) -> Credencial | None:
        return None


class InstagramFalso(CanalFalso):
    red = "instagram"
    _caps = Capacidades(
        comentarios_webhook=True,
        respuesta_publica=True,
        respuesta_privada=True,
        dm_a_quien_escribio=True,
        dm_entrante=True,
        botones_max=3,
        titulo_boton_max=20,
        ventana_mensaje_h=24,
        ventana_privada_dias=7,
        verifica_seguidor=True,
        sondeo=True,
        historias=True,
    )


class MessengerFalso(CanalFalso):
    red = "messenger"
    _caps = Capacidades(
        comentarios_webhook=True,
        respuesta_publica=True,
        respuesta_privada=True,
        dm_a_quien_escribio=True,
        dm_entrante=True,
        botones_max=3,
        titulo_boton_max=20,
        ventana_mensaje_h=24,
        ventana_privada_dias=7,
        sondeo=True,
    )


class TikTokFalso(CanalFalso):
    """Esqueleto: todas las capacidades en `false` hasta que TikTok apruebe el acceso (R9)."""

    red = "tiktok"
    _caps = Capacidades()

    def renovar(self, cuenta: CuentaRed) -> Credencial | None:
        return None


FALSOS = {"instagram": InstagramFalso, "messenger": MessengerFalso, "tiktok": TikTokFalso}
