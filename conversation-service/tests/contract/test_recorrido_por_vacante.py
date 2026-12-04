"""Contrato EX v2 con el recorrido de etapas de cada vacante (V95 de EX, spec «Cada vacante con sus
etapas», Flujo 4c, AC-23): `procedimiento` trae solo las etapas de esa vacante y `orden` es la posición en
su recorrido (1, 2, 3…), no la del catálogo. El bot lee el contexto firmado de `/contexto` y lista las
etapas y «¿Qué sigue?» según ese `orden`. Sin red ni base."""

from datetime import UTC, datetime

import httpx
import pytest
from postulantes_util import TELEFONO, EXHttp, contexto_json

from renaser_conversacion.dominio import postulantes_chat as chat
from renaser_conversacion.dominio.contrato_ex import ContextoEX

REF = "pw_" + "e" * 32
AHORA = datetime.now(UTC)
CATALOGO = ("PERFIL_INTEGRAL", "PRUEBA_PUESTO", "SIMULACION", "VALIDACION", "DECISION")
NOMBRES = {
    "PERFIL_INTEGRAL": "Perfil Integral",
    "PRUEBA_PUESTO": "Prueba del puesto",
    "SIMULACION": "Simulación",
    "VALIDACION": "Periodo de validación",
    "DECISION": "Decisión final",
}


def recorrido(*codigos: str, actual: str) -> list[dict]:
    """Las etapas de una vacante como las manda EX desde la V95: `orden` 1, 2, 3… según el recorrido;
    antes de la actual HECHA y después PREVISTA. Van en el orden del catálogo, no en el del recorrido,
    para que un bot que no mire `orden` se delate."""
    posicion = codigos.index(actual)
    etapas = [
        {
            "codigo": codigo,
            "nombre": NOMBRES[codigo],
            "explicacion": f"Explicación de {NOMBRES[codigo]}.",
            "orden": i + 1,
            "estado": "HECHA" if i < posicion else "ACTUAL" if i == posicion else "PREVISTA",
        }
        for i, codigo in enumerate(codigos)
    ]
    return sorted(etapas, key=lambda e: CATALOGO.index(e["codigo"]))


async def contexto_por_ex(etapas: list[dict], actual: str, accion: bool) -> ContextoEX:
    """El contexto tal como lo recibe el bot: respuesta de EX, consulta firmada y lectura estricta."""
    cambios = {"procedimiento": etapas, "situacion__etapaCodigo": actual}
    if not accion:
        # La simulación no da fecha ni enlace: sin acción del candidato.
        cambios |= {"accion": None, "situacion__momento": "POR_HABILITAR"}
    ex = EXHttp().responder("/contexto", httpx.Response(200, json=contexto_json(REF, **cambios)))
    c = await ex.cliente(version=2).contexto(TELEFONO, postulacion_ref=REF)
    assert isinstance(c, ContextoEX) and ex.rutas() == ["/contexto"]
    return c


def etapas_listadas(c: ContextoEX) -> list[str]:
    cuerpo = chat.componer(c, ["procedimiento"], AHORA).cuerpo
    return [linea.split(" ", 1)[1] for linea in cuerpo.split("\n") if linea[:2] in ("✅ ", "▶️", "◻️")]


@pytest.mark.asyncio
async def test_ac23_perfil_simulacion_decision_en_la_simulacion():
    etapas = recorrido("PERFIL_INTEGRAL", "SIMULACION", "DECISION", actual="SIMULACION")
    c = await contexto_por_ex(etapas, "SIMULACION", accion=False)

    assert [(e.codigo, e.orden, e.estado) for e in sorted(c.procedimiento, key=lambda e: e.orden)] == [
        ("PERFIL_INTEGRAL", 1, "HECHA"),
        ("SIMULACION", 2, "ACTUAL"),
        ("DECISION", 3, "PREVISTA"),
    ]
    assert etapas_listadas(c) == ["Perfil Integral", "*Simulación* (estás aquí)", "Decisión final"]
    sigue = chat.componer(c, ["siguiente"], AHORA).cuerpo
    assert "*¿Qué sigue?*\nLa siguiente etapa prevista es *Decisión final*." in sigue
    # Solo las etapas de su vacante: nada del catálogo que no está en su recorrido.
    assert "Prueba del puesto" not in sigue and "validación" not in sigue


@pytest.mark.asyncio
async def test_recorrido_reordenado_respeta_el_orden_recibido():
    # La Simulación va antes que la Prueba del puesto, al revés que en el catálogo.
    codigos = ("PERFIL_INTEGRAL", "SIMULACION", "PRUEBA_PUESTO", "DECISION")
    c = await contexto_por_ex(recorrido(*codigos, actual="SIMULACION"), "SIMULACION", accion=False)

    assert etapas_listadas(c) == [
        "Perfil Integral",
        "*Simulación* (estás aquí)",
        "Prueba del puesto",
        "Decisión final",
    ]
    sigue = chat.componer(c, ["siguiente"], AHORA).cuerpo
    assert "La siguiente etapa prevista es *Prueba del puesto*." in sigue
    assert "Decisión final" not in sigue


@pytest.mark.asyncio
async def test_ultima_etapa_sin_decision_dice_que_es_la_ultima():
    c = await contexto_por_ex(
        recorrido("PERFIL_INTEGRAL", "PRUEBA_PUESTO", actual="PRUEBA_PUESTO"), "PRUEBA_PUESTO", accion=True
    )

    assert etapas_listadas(c) == ["Perfil Integral", "*Prueba del puesto* (estás aquí)"]
    sigue = chat.componer(c, ["siguiente"], AHORA).cuerpo
    # Sin etapas previstas, «¿Qué sigue?» dice que es la última, sin nombrar una Decisión que su
    # vacante no tiene.
    assert (
        "*¿Qué sigue?*\nEsta es la última etapa del proceso. Cuando la termines, el equipo revisará tus "
        "resultados y te avisaremos." in sigue
    )
    assert "siguiente etapa" not in sigue
    assert "*¿Qué te toca hacer?*\nResolver la prueba del puesto." in sigue
    assert "Decisión" not in sigue


@pytest.mark.asyncio
async def test_en_la_decision_final_dice_que_es_la_ultima():
    c = await contexto_por_ex(
        recorrido("PERFIL_INTEGRAL", "DECISION", actual="DECISION"), "DECISION", accion=False
    )

    sigue = chat.componer(c, ["siguiente"], AHORA).cuerpo
    assert (
        "*¿Qué sigue?*\nEsta es la última etapa del proceso: el equipo está revisando tus resultados y "
        "te avisaremos." in sigue
    )
