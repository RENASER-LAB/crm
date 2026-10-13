from concurrent.futures import ThreadPoolExecutor

import pytest

from renaser_conversacion.dominio.contratos import SobreIntegracion
from renaser_conversacion.dominio.modelos import ErrorDominio, ahora, digest, nuevo_id
from renaser_conversacion.workers.cola import ColaIntegracion


def evento(entidad=None, version=1):
    payload = {"campo": "nombre", "valor": "Rosa"}
    return SobreIntegracion(
        schema_version=1,
        event_id=nuevo_id(),
        type="observacion.captada",
        origin="conversation-service",
        occurred_at=ahora(),
        ambito="renaser-demo",
        entity_type="identidad",
        entity_id=entidad or nuevo_id(),
        entity_version=version,
        correlation_id=nuevo_id(),
        payload=payload,
        payload_hash=digest(payload),
    )


def test_dedup_y_contenido_distinto_conflicto(almacen):
    cola, e = ColaIntegracion(almacen), evento()
    primero = cola.encolar(e)
    assert cola.encolar(e)["id"] == primero["id"]
    cambiado = e.model_copy(update={"payload": {"valor": "Otro"}, "payload_hash": digest({"valor": "Otro"})})
    with pytest.raises(ErrorDominio):
        cola.encolar(cambiado)
    with almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM trabajo_integracion").fetchone()["n"] == 1


def test_orden_y_gap_por_entidad_sin_bloquear_otra(almacen):
    cola = ColaIntegracion(almacen)
    uno = evento()
    tres = evento(uno.entity_id, 3)
    cola.encolar(tres)
    assert cola.tomar() is None  # El hueco no se inventa ni se confirma.
    cola.encolar(uno)
    primero = cola.tomar()
    assert primero["event_id"] == uno.event_id
    assert cola.tomar() is None
    otro = evento()
    cola.encolar(otro)
    independiente = cola.tomar()
    assert independiente["event_id"] == otro.event_id
    assert cola.completar(primero, "APLICADO", {"revision": 1})
    assert cola.tomar() is None
    dos = evento(uno.entity_id, 2)
    cola.encolar(dos)
    segundo = cola.tomar()
    assert segundo["event_id"] == dos.event_id
    cola.completar(segundo, "APLICADO", {"revision": 2})
    assert cola.tomar()["event_id"] == tres.event_id


def test_lease_recuperado_worker_anterior_no_confirma(almacen):
    cola = ColaIntegracion(almacen)
    cola.encolar(evento())
    viejo = cola.tomar()
    with almacen.conexion() as conn:
        conn.execute("UPDATE trabajo_integracion SET lease_until=now()-interval '1 second'")
    nuevo = cola.tomar()
    assert viejo["worker_token"] != nuevo["worker_token"]
    assert not cola.completar(viejo, "APLICADO", {"revision": 1})
    assert cola.completar(nuevo, "CONFLICTO", {"reason": "version_distinta"})
    assert cola.tomar() is None


def test_cien_workers_solo_un_propietario_del_trabajo(almacen):
    cola = ColaIntegracion(almacen)
    cola.encolar(evento())
    with ThreadPoolExecutor(max_workers=8) as executor:
        resultados = list(executor.map(lambda _: cola.tomar(), range(100)))
    assert sum(r is not None for r in resultados) == 1


def test_retry_conserva_evento_y_conflicto_no_reintenta(almacen):
    cola = ColaIntegracion(almacen)
    e = evento()
    cola.encolar(e)
    trabajo = cola.tomar()
    assert cola.reintentar(trabajo, demora_s=0)
    nuevo = cola.tomar()
    assert nuevo["event_id"] == e.event_id and nuevo["intentos"] == 2
    assert cola.completar(nuevo, "INTERVENCION", {"reason": "requiere_revision"})
    assert not cola.reintentar(nuevo, demora_s=0)
    assert cola.tomar() is None


def test_encolar_en_transaccion_del_efecto_revierte_juntos(almacen):
    cola = ColaIntegracion(almacen)
    with pytest.raises(RuntimeError), almacen.conexion() as conn:
        cola.encolar(evento(), conn=conn)
        raise RuntimeError("Interrupción antes del commit")
    with almacen.conexion() as conn:
        assert conn.execute("SELECT count(*) AS n FROM trabajo_integracion").fetchone()["n"] == 0
