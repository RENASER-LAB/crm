"""Parsers puros de los webhooks de Meta (Instagram Login y Messenger).

Sin red ni base. Devuelven eventos normalizados y cuentan lo descartado (para `eventos_ignorados`).
Se descartan: ecos, eliminados, no soportados, propios y formas desconocidas. Un eco con la palabra
clave dispararía su propia respuesta (bucle clásico, OpenReply `webhook.ts:202-206`).
"""

from __future__ import annotations

from collections import Counter
from collections.abc import Mapping
from dataclasses import dataclass, field
from datetime import UTC, datetime
from typing import Any

from renaser_conversacion.portero.canales.puerto import EventoEntrante, Persona, TipoEvento, evento_id

MAX_TEXTO = 2000

# Motivos de descarte (claves estables del contador)
ECO = "eco"
PROPIO = "propio"
ELIMINADO = "eliminado"
NO_SOPORTADO = "no_soportado"
FORMA_DESCONOCIDA = "forma_desconocida"
CAMPO_IGNORADO = "campo_ignorado"


@dataclass(slots=True)
class Parseo:
    eventos: list[EventoEntrante] = field(default_factory=list)
    descartados: Counter[str] = field(default_factory=Counter)

    def descartar(self, motivo: str) -> None:
        self.descartados[motivo] += 1


def _texto(valor: Any) -> str | None:
    return valor[:MAX_TEXTO] if isinstance(valor, str) and valor else None


def _id(valor: Any) -> str | None:
    if isinstance(valor, bool):
        return None
    if isinstance(valor, int | str) and str(valor):
        return str(valor)
    return None


def _en_segundos(ts: Any, ahora: datetime) -> datetime:
    if isinstance(ts, int | float) and ts > 0:
        return datetime.fromtimestamp(ts, UTC)
    return ahora


def _en_ms(ts: Any, ahora: datetime) -> datetime:
    if isinstance(ts, int | float) and ts > 0:
        return datetime.fromtimestamp(ts / 1000, UTC)
    return ahora


def _persona(d: Any) -> Persona | None:
    if not isinstance(d, Mapping):
        return None
    pid = _id(d.get("id"))
    if not pid:
        return None
    usuario = d.get("username")
    return Persona(pid, usuario if isinstance(usuario, str) else None)


def parsear_mensajeria(red: str, entry: Mapping[str, Any], ahora: datetime, out: Parseo) -> None:
    """`entry.messaging[]`: mensajes, postbacks, lecturas y referidos (igual en Instagram y Messenger)."""
    cuenta = _id(entry.get("id"))
    if not cuenta:
        out.descartar(FORMA_DESCONOCIDA)
        return
    for m in entry.get("messaging", ()) or ():
        if not isinstance(m, Mapping):
            out.descartar(FORMA_DESCONOCIDA)
            continue
        persona = _persona(m.get("sender"))
        if persona is None:
            out.descartar(FORMA_DESCONOCIDA)
            continue
        if persona.id_externo == cuenta:
            out.descartar(PROPIO)
            continue
        cuando = _en_ms(m.get("timestamp"), ahora)
        base = {"red": red, "cuenta_externa": cuenta, "persona": persona, "ocurrio_en": cuando}
        msg, post, lec, ref = m.get("message"), m.get("postback"), m.get("read"), m.get("referral")
        if isinstance(msg, Mapping):
            _mensaje(red, cuenta, base, msg, out)
        elif isinstance(post, Mapping):
            payload = _texto(post.get("payload"))
            pid = _id(post.get("mid")) or f"pb-{persona.id_externo}-{m.get('timestamp')}-{payload}"
            if payload is None:
                out.descartar(FORMA_DESCONOCIDA)
                continue
            out.eventos.append(
                EventoEntrante(
                    evento_id=evento_id(red, cuenta, pid),
                    tipo=TipoEvento.BOTON,
                    payload=payload,
                    texto=_texto(post.get("title")),
                    mensaje_id=_id(post.get("mid")),
                    **base,
                )
            )
        elif isinstance(lec, Mapping):
            mid = _id(lec.get("mid"))
            out.eventos.append(
                EventoEntrante(
                    evento_id=evento_id(
                        red, cuenta, f"read-{persona.id_externo}-{m.get('timestamp') or mid}"
                    ),
                    tipo=TipoEvento.LEIDO,
                    marca=mid,
                    **base,
                )
            )
        elif isinstance(ref, Mapping):
            codigo = _texto(ref.get("ref"))
            if codigo is None:
                out.descartar(FORMA_DESCONOCIDA)
                continue
            out.eventos.append(
                EventoEntrante(
                    evento_id=evento_id(
                        red, cuenta, f"ref-{persona.id_externo}-{m.get('timestamp') or codigo}"
                    ),
                    tipo=TipoEvento.MENSAJE,
                    ref=codigo,
                    **base,
                )
            )
        else:
            out.descartar(FORMA_DESCONOCIDA)


def _mensaje(red: str, cuenta: str, base: dict, msg: Mapping[str, Any], out: Parseo) -> None:
    if msg.get("is_echo"):
        out.descartar(ECO)
        return
    if msg.get("is_deleted"):
        out.descartar(ELIMINADO)
        return
    if msg.get("is_unsupported"):
        out.descartar(NO_SOPORTADO)
        return
    mid = _id(msg.get("mid"))
    if not mid:
        out.descartar(FORMA_DESCONOCIDA)
        return
    rapida = msg.get("quick_reply")
    if isinstance(rapida, Mapping) and _texto(rapida.get("payload")):
        out.eventos.append(
            EventoEntrante(
                evento_id=evento_id(red, cuenta, mid),
                tipo=TipoEvento.BOTON,
                payload=_texto(rapida.get("payload")),
                texto=_texto(msg.get("text")),
                mensaje_id=mid,
                **base,
            )
        )
        return
    historia = None
    respuesta = msg.get("reply_to")
    if isinstance(respuesta, Mapping) and isinstance(respuesta.get("story"), Mapping):
        historia = _id(respuesta["story"].get("id")) or "historia"
    mencion = None
    adjuntos = []
    for a in msg.get("attachments", ()) or ():
        if not isinstance(a, Mapping):
            continue
        tipo = a.get("type")
        carga = a.get("payload") if isinstance(a.get("payload"), Mapping) else {}
        if tipo == "story_mention":
            mencion = _id(carga.get("id")) or "historia"
            continue
        adjuntos.append({"tipo": tipo if isinstance(tipo, str) else "desconocido"})
    ref = None
    r = msg.get("referral")
    if isinstance(r, Mapping):
        ref = _texto(r.get("ref"))
    texto = _texto(msg.get("text"))
    if texto is None and not adjuntos and mencion is None and historia is None:
        out.descartar(NO_SOPORTADO)
        return
    out.eventos.append(
        EventoEntrante(
            evento_id=evento_id(red, cuenta, mid),
            tipo=TipoEvento.MENSAJE,
            mensaje_id=mid,
            texto=texto,
            adjuntos=tuple(adjuntos),
            respuesta_a_historia=historia,
            mencion_historia=mencion,
            ref=ref,
            **base,
        )
    )
