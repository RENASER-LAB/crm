"""`MetaMessenger`: Messenger y comentarios de Página (graph.facebook.com) con token de Página.

Misma base que Instagram (`MetaGraph`): cambian la URL, las rutas y el parser. El token de Página derivado de
uno de usuario de larga duración no tiene fecha de expiración (research R4/R6), así que no hay renovación.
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
from renaser_conversacion.portero.canales.parser_messenger import normalizar_messenger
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

    def publicaciones_recientes(self, cuenta: CuentaRed, n: int = 5) -> list[str]:
        http, datos = self._llamar(
            "GET", cuenta, f"{cuenta.id_externo}/posts", params={"fields": "id", "limit": str(n)}
        )
        if http is None or not datos or "error" in datos:
            return []
        return [str(m["id"]) for m in datos.get("data") or () if isinstance(m, Mapping) and m.get("id")]

    def _ruta_comentarios(self, publicacion: str):
        return f"{publicacion}/comments", {
            "fields": "id,message,created_time,from{id},parent{id}",
            "order": "reverse_chronological",
            "limit": "50",
        }

    def _comentario_de_sondeo(self, cuenta, publicacion, crudo, desde) -> EventoEntrante | None:
        if not isinstance(crudo, Mapping) or not crudo.get("id"):
            return None
        origen = crudo.get("from") if isinstance(crudo.get("from"), Mapping) else {}
        persona = origen.get("id") or None
        if not persona or str(persona) == cuenta.id_externo:
            return None
        cuando = _fecha(crudo.get("created_time"))
        if cuando is None or cuando < desde:
            return None
        padre = crudo.get("parent") if isinstance(crudo.get("parent"), Mapping) else {}
        return EventoEntrante(
            evento_id=evento_id(self.red, cuenta.id_externo, str(crudo["id"])),
            red=self.red,
            cuenta_externa=cuenta.id_externo,
            tipo=TipoEvento.COMENTARIO,
            ocurrio_en=cuando,
            persona=Persona(str(persona)),
            texto=crudo.get("message") if isinstance(crudo.get("message"), str) else None,
            comentario_id=str(crudo["id"]),
            publicacion=publicacion,
            comentario_padre_id=str(padre["id"]) if padre.get("id") else None,
        )

    plataforma_historia = "messenger"
    # User Profile API de Messenger (necesita «Business Asset User Profile Access»).
    campos_perfil = "first_name,last_name"

    def _nombre_de_perfil(self, datos):
        partes = (nombre_publico(datos.get("first_name")), nombre_publico(datos.get("last_name")))
        return nombre_publico(" ".join(p for p in partes if p))

    def _ruta_conversaciones(self, cuenta: CuentaRed) -> str:
        return f"{cuenta.id_externo}/conversations"

    def _sonda(self, cuenta: CuentaRed):
        return cuenta.id_externo, {"fields": "id,name"}
