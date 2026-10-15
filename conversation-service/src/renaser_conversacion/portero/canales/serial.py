"""Serialización de eventos normalizados (JSON plano) para guardarlos y reconstruirlos. Puro."""

from __future__ import annotations

from collections.abc import Mapping
from datetime import datetime
from typing import Any

from renaser_conversacion.portero.canales.puerto import EventoEntrante, Persona, TipoEvento


def evento_a_dict(e: EventoEntrante) -> dict[str, Any]:
    return {
        "evento_id": e.evento_id,
        "red": e.red,
        "cuenta_externa": e.cuenta_externa,
        "tipo": e.tipo.value,
        "ocurrio_en": e.ocurrio_en.isoformat(),
        "persona": {"id_externo": e.persona.id_externo, "usuario": e.persona.usuario} if e.persona else None,
        "texto": e.texto,
        "comentario_id": e.comentario_id,
        "publicacion": e.publicacion,
        "publicacion_origen": e.publicacion_origen,
        "comentario_padre_id": e.comentario_padre_id,
        "mensaje_id": e.mensaje_id,
        "adjuntos": [dict(a) for a in e.adjuntos],
        "payload": e.payload,
        "respuesta_a_historia": e.respuesta_a_historia,
        "mencion_historia": e.mencion_historia,
        "ref": e.ref,
        "marca": e.marca,
    }


def evento_de_dict(d: Mapping[str, Any]) -> EventoEntrante:
    p = d.get("persona")
    return EventoEntrante(
        evento_id=d["evento_id"],
        red=d["red"],
        cuenta_externa=d["cuenta_externa"],
        tipo=TipoEvento(d["tipo"]),
        ocurrio_en=datetime.fromisoformat(d["ocurrio_en"]),
        persona=Persona(p["id_externo"], p.get("usuario")) if p else None,
        texto=d.get("texto"),
        comentario_id=d.get("comentario_id"),
        publicacion=d.get("publicacion"),
        publicacion_origen=d.get("publicacion_origen"),
        comentario_padre_id=d.get("comentario_padre_id"),
        mensaje_id=d.get("mensaje_id"),
        adjuntos=tuple(d.get("adjuntos") or ()),
        payload=d.get("payload"),
        respuesta_a_historia=d.get("respuesta_a_historia"),
        mencion_historia=d.get("mencion_historia"),
        ref=d.get("ref"),
        marca=d.get("marca"),
    )
