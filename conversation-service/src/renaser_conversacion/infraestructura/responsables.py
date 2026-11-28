"""Responsables y tiempos de las alertas, según `facts.escalamiento` de la marca publicada (spec 042).

Adaptador del origen de responsables: si algún día vienen de otro lado, solo cambia este módulo. Aquí se
valida lo que llega (teléfonos, minutos, zona); el plan y el worker confían en lo que sale.
"""

import re
from dataclasses import dataclass
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

from renaser_conversacion.agentes.conocimiento import publicaciones
from renaser_conversacion.dominio.escalamiento import ReglaDeEscalamiento, Responsable
from renaser_conversacion.dominio.numero_catalogo import recortar_a_numero, separar_marca

ZONA_POR_DEFECTO = "America/Lima"
_TELEFONO = re.compile(r"^\d{8,15}$")
_ROLES = ("RESPONSABLE", "JEFE")


@dataclass(frozen=True)
class Escalamiento:
    regla: ReglaDeEscalamiento
    responsables: list[Responsable]
    zona: ZoneInfo


def _zona(texto) -> ZoneInfo:
    try:
        return ZoneInfo(str(texto or ZONA_POR_DEFECTO))
    except (ZoneInfoNotFoundError, ValueError):
        return ZoneInfo(ZONA_POR_DEFECTO)


def _minutos(crudo) -> tuple[int, int] | None:
    datos = crudo if isinstance(crudo, dict) else {}
    siguiente, jefe = datos.get("siguiente"), datos.get("jefe")
    enteros = all(isinstance(m, int) and not isinstance(m, bool) for m in (siguiente, jefe))
    return (siguiente, jefe) if enteros and 1 <= siguiente <= 60 and siguiente < jefe <= 120 else None


def _responsable(crudo) -> Responsable | None:
    if not isinstance(crudo, dict):
        return None
    telefono = re.sub(r"[\s+().-]", "", str(crudo.get("telefono") or ""))
    nombre = " ".join(str(crudo.get("nombre") or "").split())
    if not (_TELEFONO.match(telefono) and nombre):
        return None
    rol = crudo.get("rol") if crudo.get("rol") in _ROLES else "RESPONSABLE"
    return Responsable(
        nombre=nombre,
        telefono=telefono,
        rol=rol,
        silencio_desde=crudo.get("silencio_desde") or None,
        silencio_hasta=crudo.get("silencio_hasta") or None,
        activo=crudo.get("activo") is not False,
    )


def _de_la_lista(crudos: list, cuenta_id: str) -> list[Responsable]:
    """La lista del número si tiene una propia; si no, la de la marca. Sin teléfonos repetidos."""
    crudos = [c for c in crudos if isinstance(c, dict)]
    propios = [c for c in crudos if str(c.get("cuenta_id") or "") == str(cuenta_id)]
    elegidos = propios or [c for c in crudos if not c.get("cuenta_id")]
    vistos, lista = set(), []
    for r in filter(None, map(_responsable, elegidos)):
        if r.telefono not in vistos:
            vistos.add(r.telefono)
            lista.append(r)
    return lista


class ResponsablesPublicados:
    @staticmethod
    def visibles(conn, cuenta: dict) -> list[dict]:
        """Lo publicado que ve este número (lo mismo que ve el bot al contestar)."""
        cuentas = conn.execute(
            "SELECT count(*) AS n FROM cuenta_canal WHERE ambito=%s AND proveedor='whatsapp'",
            (cuenta["ambito"],),
        ).fetchone()["n"]
        return recortar_a_numero(
            publicaciones(conn, cuenta["ambito"]),
            {"id": cuenta["id"], "principal": cuenta["principal"], "cuentas_whatsapp": cuentas},
        )

    @staticmethod
    def marca_de(conn, cuenta: dict) -> dict | None:
        """La marca publicada que ve este número."""
        return separar_marca(ResponsablesPublicados.visibles(conn, cuenta))[1]

    @staticmethod
    def de(marca: dict | None, cuenta_id) -> Escalamiento | None:
        """Las alertas de este número según la marca publicada; `None` si no hay regla válida."""
        crudo = (marca or {}).get("escalamiento")
        minutos = _minutos((crudo or {}).get("minutos")) if isinstance(crudo, dict) else None
        if minutos is None:
            return None
        regla = ReglaDeEscalamiento(
            activo=crudo.get("activo") is True, minutos_siguiente=minutos[0], minutos_jefe=minutos[1]
        )
        lista = crudo.get("responsables")
        return Escalamiento(
            regla, _de_la_lista(lista if isinstance(lista, list) else [], cuenta_id), _zona(crudo.get("zona"))
        )
