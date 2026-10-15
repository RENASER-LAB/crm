"""`MetaInstagram`: Instagram Login (graph.instagram.com): respuesta privada, DM, respuesta pública, salud."""

from __future__ import annotations

from collections import Counter
from collections.abc import Mapping
from datetime import timedelta
from typing import Any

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
    Credencial,
    CuentaRed,
    Destino,
    EventoEntrante,
    Persona,
    TipoEvento,
    evento_id,
)


class MetaInstagram(MetaGraph):
    red = "instagram"
    url_base = "https://graph.instagram.com"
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

    def _ruta_respuesta_publica(self, comentario_id: str) -> str:
        return f"{comentario_id}/replies"

    def publicaciones_recientes(self, cuenta: CuentaRed, n: int = 5) -> list[str]:
        http, datos = self._llamar("GET", cuenta, "me/media", params={"fields": "id", "limit": str(n)})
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

    def _sonda(self, cuenta: CuentaRed):
        return "me", {"fields": "user_id,username"}

    def renovar(self, cuenta: CuentaRed) -> Credencial | None:
        """`ig_refresh_token`: pide un token con 24 h o más y sin vencer; si venció, hay que reconectar."""
        http, datos = self._llamar(
            "GET", cuenta, "refresh_access_token", params={"grant_type": "ig_refresh_token"}
        )
        if http is None or not datos or "error" in datos:
            return None
        token = datos.get("access_token")
        segundos = datos.get("expires_in")
        if not isinstance(token, str) or not token or not isinstance(segundos, int | float):
            return None
        return Credencial(token=token, vence_en=self._reloj() + timedelta(seconds=segundos))
