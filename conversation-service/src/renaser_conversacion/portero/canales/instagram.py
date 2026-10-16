"""`MetaInstagram`: «Instagram API with Facebook Login» (graph.facebook.com).

Una cuenta de Instagram profesional vinculada a una Página de Facebook. Todo se hace con el token de la
**Página** (derivado del token permanente de System User; no vence, no se renueva):

- DM y respuesta privada: `POST /{page-id}/messages` (`recipient.id` = IGSID, o `recipient.comment_id`);
- respuesta pública: `POST /{ig-comment-id}/replies`;
- sondeo: `GET /{ig-user-id}/media` y `GET /{media-id}/comments`;
- salud: `GET /{ig-user-id}?fields=username`.

`CuentaRed.id_externo` es el id del usuario de Instagram (el `entry.id` del webhook) y `CuentaRed.id_pagina`
el de la Página. La firma del webhook usa la clave de la app principal: `META_APP_SECRET_IG` es solo
configuración y vale lo mismo que `META_APP_SECRET_FB`.
Documentación: developers.facebook.com/docs/messenger-platform/instagram y .../docs/instagram-platform.
"""

from __future__ import annotations

from collections import Counter
from collections.abc import Mapping
from typing import Any

from renaser_conversacion.portero.canales.historia import nombre_publico
from renaser_conversacion.portero.canales.meta import (
    MAX_TEXTO_CON_BOTONES,
    MAX_TEXTO_DM,
    MetaGraph,
    _botones_web,
    _fecha,
    secretos_de_entorno,
    texto_con_enlaces,
)
from renaser_conversacion.portero.canales.parser_instagram import normalizar_instagram
from renaser_conversacion.portero.canales.puerto import (
    Capacidades,
    Contenido,
    CuentaRed,
    Destino,
    EventoEntrante,
    Persona,
    TipoEvento,
    evento_id,
)


class MetaInstagram(MetaGraph):
    red = "instagram"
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
        verifica_seguidor=True,
        sondeo=True,
        historias=True,
    )

    def __init__(self, **kw: Any) -> None:
        super().__init__(**kw)
        self.descartados: Counter[str] = Counter()

    @classmethod
    def desde_entorno(cls, **kw: Any) -> MetaInstagram:
        """Secretos: `INSTAGRAM_APP_SECRET` y/o `FACEBOOK_APP_SECRET` (se acepta cualquiera)."""
        return cls(secretos=secretos_de_entorno("INSTAGRAM_APP_SECRET", "FACEBOOK_APP_SECRET"), **kw)

    def normalizar(self, carga: Mapping[str, Any]) -> list[EventoEntrante]:
        p = normalizar_instagram(carga)
        self.descartados.update(p.descartados)
        return p.eventos

    def _cuerpo_mensaje(self, destino: Destino, contenido: Contenido, como_texto: bool) -> dict[str, Any]:
        receptor = (
            {"comment_id": destino.comentario_id} if destino.comentario_id else {"id": destino.persona_id}
        )
        botones = (
            [] if como_texto else _botones_web(contenido.botones, self.capacidades_defecto.titulo_boton_max)
        )
        if como_texto or not botones:
            texto = texto_con_enlaces(contenido) if contenido.botones else contenido.texto[:MAX_TEXTO_DM]
            return {"recipient": receptor, "message": {"text": texto}}
        plantilla = {
            "template_type": "button",
            "text": contenido.texto[:MAX_TEXTO_CON_BOTONES],
            "buttons": botones,
        }
        return {
            "recipient": receptor,
            "message": {"attachment": {"type": "template", "payload": plantilla}},
        }

    def _ruta_mensajes(self, cuenta: CuentaRed) -> str:
        # `me` = la Página dueña del token; se usa solo si el catálogo aún no trae el id de la Página.
        return f"{cuenta.id_pagina or 'me'}/messages"

    def _webhook_suscrito(self, cuenta: CuentaRed) -> bool | None:
        http, datos = self._llamar("GET", cuenta, f"{cuenta.id_pagina or 'me'}/subscribed_apps")
        if http is None or not datos or "error" in datos:
            return None
        return bool(datos.get("data"))

    def _ruta_respuesta_publica(self, comentario_id: str) -> str:
        return f"{comentario_id}/replies"

    def publicaciones_recientes(self, cuenta: CuentaRed, n: int = 5) -> list[str]:
        http, datos = self._llamar(
            "GET", cuenta, f"{cuenta.id_externo}/media", params={"fields": "id", "limit": str(n)}
        )
        if http is None or not datos or "error" in datos:
            return []
        return [str(m["id"]) for m in datos.get("data") or () if isinstance(m, Mapping) and m.get("id")]

    def _ruta_comentarios(self, publicacion: str):
        return f"{publicacion}/comments", {
            "fields": "id,text,timestamp,from{id,username},parent_id",
            "limit": "50",
        }

    def _comentario_de_sondeo(self, cuenta, publicacion, crudo, desde) -> EventoEntrante | None:
        if not isinstance(crudo, Mapping) or not crudo.get("id"):
            return None
        origen = crudo.get("from") if isinstance(crudo.get("from"), Mapping) else {}
        persona = origen.get("id") or None
        if not persona or str(persona) == cuenta.id_externo:
            return None  # sin autor conocido o es la propia cuenta
        cuando = _fecha(crudo.get("timestamp"))
        if cuando is None or cuando < desde:
            return None
        return EventoEntrante(
            evento_id=evento_id(self.red, cuenta.id_externo, str(crudo["id"])),
            red=self.red,
            cuenta_externa=cuenta.id_externo,
            tipo=TipoEvento.COMENTARIO,
            ocurrio_en=cuando,
            persona=Persona(str(persona), origen.get("username")),
            texto=crudo.get("text") if isinstance(crudo.get("text"), str) else None,
            comentario_id=str(crudo["id"]),
            publicacion=publicacion,
            comentario_padre_id=str(crudo["parent_id"]) if crudo.get("parent_id") else None,
        )

    plataforma_historia = "instagram"
    # User Profile API de Instagram: `name` puede venir vacío; el `username` ya llega en el webhook.
    campos_perfil = "username,name"

    def _nombre_de_perfil(self, datos):
        return nombre_publico(datos.get("name"))

    def _ruta_conversaciones(self, cuenta: CuentaRed) -> str:
        # Con el token de la Página; `me` solo mientras el catálogo no traiga el id de la Página.
        return f"{cuenta.id_pagina or 'me'}/conversations"

    def _sonda(self, cuenta: CuentaRed):
        return cuenta.id_externo, {"fields": "username"}
