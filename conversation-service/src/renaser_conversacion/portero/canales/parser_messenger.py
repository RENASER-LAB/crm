"""Parser puro del webhook de Página de Facebook (Messenger): comentarios del `feed` y mensajería.

Forma de Meta: `{"object":"page","entry":[{"id":<página>,"time":<s>,"changes":[{"field":"feed","value":{}}],
"messaging":[...]}]}`. Del comentario solo guardamos el id de la persona: el nombre real no se copia.
"""

from __future__ import annotations

from collections.abc import Mapping
from datetime import UTC, datetime
from typing import Any

from renaser_conversacion.portero.canales.parser_meta import (
    CAMPO_IGNORADO,
    ELIMINADO,
    FORMA_DESCONOCIDA,
    PROPIO,
    Parseo,
    _en_segundos,
    _id,
    _texto,
    parsear_mensajeria,
)
from renaser_conversacion.portero.canales.puerto import EventoEntrante, Persona, TipoEvento, evento_id

RED = "messenger"


def normalizar_messenger(carga: Mapping[str, Any], ahora: datetime | None = None) -> Parseo:
    ahora = ahora or datetime.now(UTC)
    out = Parseo()
    if (
        not isinstance(carga, Mapping)
        or carga.get("object") != "page"
        or not isinstance(carga.get("entry"), list)
    ):
        out.descartar(FORMA_DESCONOCIDA)
        return out
    for entry in carga["entry"]:
        pagina = _id(entry.get("id")) if isinstance(entry, Mapping) else None
        if not pagina:
            out.descartar(FORMA_DESCONOCIDA)
            continue
        cuando = _en_segundos(entry.get("time"), ahora)
        for cambio in entry.get("changes", ()) or ():
            valor = cambio.get("value") if isinstance(cambio, Mapping) else None
            if not isinstance(valor, Mapping):
                out.descartar(FORMA_DESCONOCIDA)
            elif cambio.get("field") == "feed":
                _comentario(pagina, cuando, valor, out)
            else:
                out.descartar(CAMPO_IGNORADO)
        parsear_mensajeria(RED, entry, ahora, out)
    return out


def _comentario(pagina: str, cuando: datetime, v: Mapping[str, Any], out: Parseo) -> None:
    if v.get("item") != "comment":
        out.descartar(CAMPO_IGNORADO)  # reacciones, publicaciones, compartidos...
        return
    if v.get("verb") != "add":
        out.descartar(ELIMINADO if v.get("verb") == "remove" else CAMPO_IGNORADO)
        return
    cid = _id(v.get("comment_id"))
    origen = v.get("from") if isinstance(v.get("from"), Mapping) else {}
    pid = _id(origen.get("id"))
    if not cid or not pid:
        out.descartar(FORMA_DESCONOCIDA)
        return
    if pid == pagina:
        out.descartar(PROPIO)
        return
    creado = v.get("created_time")
    out.eventos.append(
        EventoEntrante(
            evento_id=evento_id(RED, pagina, cid),
            red=RED,
            cuenta_externa=pagina,
            tipo=TipoEvento.COMENTARIO,
            ocurrio_en=_en_segundos(creado, cuando),
            persona=Persona(pid),
            texto=_texto(v.get("message")),
            comentario_id=cid,
            publicacion=_id(v.get("post_id")),
            comentario_padre_id=_id(v.get("parent_id"))
            if _id(v.get("parent_id")) != _id(v.get("post_id"))
            else None,
        )
    )
