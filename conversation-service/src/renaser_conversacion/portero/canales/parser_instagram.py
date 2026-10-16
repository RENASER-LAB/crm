"""Parser puro del webhook de Instagram (Facebook Login; Instagram Login usa el mismo formato):
comentarios, mensajes, postbacks, menciones.

Forma de Meta: `{"object":"instagram","entry":[{"id":<cuenta>,"time":<s>,"changes":[...],"messaging":[...]}]}`
Anuncios: `media.original_media_id` identifica la publicación orgánica de origen.
"""

from __future__ import annotations

from collections.abc import Mapping
from datetime import UTC, datetime
from typing import Any

from renaser_conversacion.portero.canales.parser_meta import (
    CAMPO_IGNORADO,
    FORMA_DESCONOCIDA,
    PROPIO,
    Parseo,
    _en_segundos,
    _id,
    _persona,
    _texto,
    parsear_mensajeria,
)
from renaser_conversacion.portero.canales.puerto import EventoEntrante, TipoEvento, evento_id

RED = "instagram"
CAMPOS_COMENTARIO = ("comments", "live_comments")


def normalizar_instagram(carga: Mapping[str, Any], ahora: datetime | None = None) -> Parseo:
    ahora = ahora or datetime.now(UTC)
    out = Parseo()
    if (
        not isinstance(carga, Mapping)
        or carga.get("object") != RED
        or not isinstance(carga.get("entry"), list)
    ):
        out.descartar(FORMA_DESCONOCIDA)
        return out
    for entry in carga["entry"]:
        if not isinstance(entry, Mapping):
            out.descartar(FORMA_DESCONOCIDA)
            continue
        cuenta = _id(entry.get("id"))
        if not cuenta:
            out.descartar(FORMA_DESCONOCIDA)
            continue
        cuando = _en_segundos(entry.get("time"), ahora)
        for cambio in entry.get("changes", ()) or ():
            if not isinstance(cambio, Mapping) or not isinstance(cambio.get("value"), Mapping):
                out.descartar(FORMA_DESCONOCIDA)
                continue
            campo, valor = cambio.get("field"), cambio["value"]
            if campo in CAMPOS_COMENTARIO:
                _comentario(cuenta, cuando, valor, out)
            elif campo == "mentions":
                _mencion(cuenta, cuando, valor, out)
            else:
                out.descartar(CAMPO_IGNORADO)
        parsear_mensajeria(RED, entry, ahora, out)
    return out


def _comentario(cuenta: str, cuando: datetime, v: Mapping[str, Any], out: Parseo) -> None:
    # Facebook Login documenta la clave `comment_id`; Instagram Login, `id`. Se aceptan las dos.
    cid = _id(v.get("id")) or _id(v.get("comment_id"))
    persona = _persona(v.get("from"))
    media = v.get("media") if isinstance(v.get("media"), Mapping) else {}
    if not cid or persona is None:
        out.descartar(FORMA_DESCONOCIDA)
        return
    if persona.id_externo == cuenta:
        out.descartar(PROPIO)  # el comentario es de la propia cuenta (incluida su respuesta pública)
        return
    publicacion = _id(media.get("id"))
    out.eventos.append(
        EventoEntrante(
            evento_id=evento_id(RED, cuenta, cid),
            red=RED,
            cuenta_externa=cuenta,
            tipo=TipoEvento.COMENTARIO,
            ocurrio_en=cuando,
            persona=persona,
            texto=_texto(v.get("text")),
            comentario_id=cid,
            publicacion=publicacion,
            publicacion_origen=_id(media.get("original_media_id")),
            comentario_padre_id=_id(v.get("parent_id")),
        )
    )


def _mencion(cuenta: str, cuando: datetime, v: Mapping[str, Any], out: Parseo) -> None:
    cid = _id(v.get("comment_id")) or _id(v.get("media_id"))
    if not cid:
        out.descartar(FORMA_DESCONOCIDA)
        return
    out.eventos.append(
        EventoEntrante(
            evento_id=evento_id(RED, cuenta, f"mencion-{cid}"),
            red=RED,
            cuenta_externa=cuenta,
            tipo=TipoEvento.MENCION,
            ocurrio_en=cuando,
            comentario_id=_id(v.get("comment_id")),
            publicacion=_id(v.get("media_id")),
        )
    )
