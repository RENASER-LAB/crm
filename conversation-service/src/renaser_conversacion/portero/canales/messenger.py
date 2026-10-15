"""`MetaMessenger`: Messenger y comentarios de Página (graph.facebook.com) con token de Página.

Misma base que Instagram (`MetaGraph`): cambian la URL, las rutas y el parser. El token de Página derivado de
uno de usuario de larga duración no tiene fecha de expiración (research R4/R6), así que no hay renovación.
"""

from __future__ import annotations

from collections import Counter
from collections.abc import Mapping
from typing import Any

from renaser_conversacion.portero.canales.meta import (
    MAX_TEXTO_CON_BOTONES,
    MAX_TEXTO_DM,
    MetaGraph,
    _botones_web,
    secretos_de_entorno,
    texto_con_enlaces,
)
from renaser_conversacion.portero.canales.parser_messenger import normalizar_messenger
from renaser_conversacion.portero.canales.puerto import (
    Capacidades,
    Contenido,
    CuentaRed,
    Destino,
    EventoEntrante,
)


class MetaMessenger(MetaGraph):
    red = "messenger"
    url_base = "https://graph.facebook.com"
    capacidades_defecto = Capacidades(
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

    def __init__(self, **kw: Any) -> None:
        super().__init__(**kw)
        self.descartados: Counter[str] = Counter()

    @classmethod
    def desde_entorno(cls, **kw: Any) -> MetaMessenger:
        return cls(secretos=secretos_de_entorno("FACEBOOK_APP_SECRET"), **kw)

    def normalizar(self, carga: Mapping[str, Any]) -> list[EventoEntrante]:
        p = normalizar_messenger(carga)
        self.descartados.update(p.descartados)
        return p.eventos

    def _cuerpo_mensaje(self, destino: Destino, contenido: Contenido, como_texto: bool) -> dict[str, Any]:
        receptor = (
            {"comment_id": destino.comentario_id} if destino.comentario_id else {"id": destino.persona_id}
        )
        botones = (
            [] if como_texto else _botones_web(contenido.botones, self.capacidades_defecto.titulo_boton_max)
        )
        base: dict[str, Any] = {"recipient": receptor, "messaging_type": "RESPONSE"}
        if como_texto or not botones:
            texto = texto_con_enlaces(contenido) if contenido.botones else contenido.texto[:MAX_TEXTO_DM]
            return {**base, "message": {"text": texto}}
        plantilla = {
            "template_type": "button",
            "text": contenido.texto[:MAX_TEXTO_CON_BOTONES],
            "buttons": botones,
        }
        return {**base, "message": {"attachment": {"type": "template", "payload": plantilla}}}

    def _ruta_respuesta_publica(self, comentario_id: str) -> str:
        return f"{comentario_id}/comments"

    def _sonda(self, cuenta: CuentaRed):
        return cuenta.id_externo, {"fields": "id,name"}
