"""Evaluación del flyer con el modelo REAL (specs/003, T054 y T068).

    uv run python evals/flyer.py caso    # SC-003: 20 flyers de «El caso», la mitad con un caso en la información
    uv run python evals/flyer.py chat    # SC-012: 20 cambios pedidos por chat sobre versiones escritas por el modelo

Necesita DEEPSEEK_API_KEY (o la del proveedor configurado) y gasta unos céntimos: úsalo solo con el
permiso del dueño. Imprime un resumen y deja cada salida en un JSON, con `--salida`, para leerlas.

Los eventos de abajo son DATOS DE PRUEBA, ficticios: no salen del CRM ni describen a nadie real.
"""

from __future__ import annotations

import argparse
import asyncio
import json
import re
import sys
from pathlib import Path

from pydantic import ValidationError

from event_agent.agents.asistente_equipo.guards import sin_datos_inventados
from event_agent.agents.corregir_flyer import (
    CorregirFlyerDeps,
    build_corregir_flyer_graph,
)
from event_agent.agents.redactar_flyer import (
    RedactarFlyerDeps,
    build_redactar_flyer_graph,
    guards,
)
from event_agent.agents.registry import (
    armar_corrector_flyer,
    armar_redactor_flyer,
    modelo_disponible,
)
from event_agent.schemas import ContenidoFlyer, CorregirFlyerResult, RedactarFlyerResult
from event_agent.settings import get_settings

# --- Datos de prueba (ficticios) ----------------------------------------------------------------

CON_CASO = [
    (
        "Finanzas sin miedo",
        [
            "Dura cuatro horas.",
            "Caso: Rosa, contadora, redujo sus deudas a la mitad en seis meses aplicando el método.",
        ],
    ),
    (
        "Liderazgo cercano",
        [
            "Para jefes de equipo.",
            "Caso: un equipo de ventas de 12 personas bajó la rotación de 5 salidas al año a 1 tras aplicar las reuniones semanales.",
        ],
    ),
    (
        "Hábitos que se quedan",
        [
            "Incluye un cuaderno de trabajo.",
            "Caso: Luis pasó de dormir 5 horas a 7 en dos meses con la rutina de la noche.",
        ],
    ),
    (
        "Hablar en público",
        [
            "Práctica con cámara.",
            "Caso: Carmen dio su primera charla ante 80 personas tres semanas después del taller.",
        ],
    ),
    (
        "Emprender con orden",
        [
            "Para negocios de hasta 10 trabajadores.",
            "Caso: una panadería familiar ordenó su caja y dejó de cerrar el mes en rojo en el cuarto mes.",
        ],
    ),
    (
        "Ventas con calma",
        [
            "Dos bloques de dos horas.",
            "Caso: Jorge cerró 9 ventas en un mes cuando antes cerraba 3, usando el guion de llamadas.",
        ],
    ),
    (
        "Tiempo para ti",
        [
            "Para madres que trabajan.",
            "Caso: Ana recuperó dos tardes libres por semana delegando las compras y la cocina.",
        ],
    ),
    (
        "Negociar sin perder",
        [
            "Con ejercicios en parejas.",
            "Caso: un taller mecánico renegoció su alquiler y ahorró 400 soles al mes.",
        ],
    ),
    (
        "Decidir con claridad",
        [
            "Dura tres horas.",
            "Caso: Pedro dejó un trabajo que no quería después de 8 años y abrió su consultorio en seis meses.",
        ],
    ),
    (
        "Crecer en redes",
        [
            "Para emprendedores.",
            "Caso: una tienda de ropa pasó de 300 a 2.000 seguidores en tres meses publicando tres veces por semana.",
        ],
    ),
]
SIN_CASO = [
    (
        "Finanzas sin miedo",
        ["Dura cuatro horas.", "Incluye una plantilla de presupuesto."],
    ),
    ("Liderazgo cercano", ["Para jefes de equipo.", "Se trabaja en grupos pequeños."]),
    ("Hábitos que se quedan", ["Incluye un cuaderno de trabajo."]),
    ("Hablar en público", ["Práctica con cámara.", "Se graba una presentación corta."]),
    ("Emprender con orden", ["Para negocios pequeños."]),
    ("Ventas con calma", ["Dos bloques de dos horas."]),
    ("Tiempo para ti", ["Para madres que trabajan.", "Hay espacio para niños."]),
    ("Negociar sin perder", ["Con ejercicios en parejas."]),
    ("Decidir con claridad", ["Dura tres horas."]),
    (
        "Crecer en redes",
        ["Para emprendedores.", "Se revisa el perfil de cada participante."],
    ),
]
DIAS = [
    {
        "fecha": "2026-11-14",
        "inicio": "17:00",
        "fin": "21:00",
        "sede": "Auditorio Umacollo",
    }
]

PEDIDOS = [
    "Haz el titular más corto",
    "Hazlo menos formal",
    "Cambia el botón por algo más directo",
    "La bajada es muy larga, acórtala",
    "Quita la pregunta",
    "Que el titular hable de tiempo, no de dinero",
    "Hazlo más cálido",
    "Cambia las etiquetas por otras palabras",
    "Que el primer punto sea más concreto",
    "Usa un tono más serio",
    "El titular suena a anuncio, hazlo más humano",
    "Quita la nota del margen",
    "Que la bajada diga para quién es",
    "Cambia el antetítulo a algo como TALLER PRESENCIAL",
    "Haz la pregunta más directa",
    "Que el botón invite a reservar",
    "Simplifica el titular",
    "Quita una de las etiquetas",
    "Que suene más optimista",
    "Cambia la segunda parte del titular",
]

_RE_TESTIMONIO = re.compile(
    r"[«“\"][^»”\"]{3,}[»”\"]|\btestimonio\b|\bnos cuenta\b|\bcuenta que\b",
    re.IGNORECASE,
)


class Contador:
    """Envuelve al redactor o al corrector y cuenta las llamadas, para saber cuántas pasaron a la primera."""

    def __init__(self, interno, metodo: str) -> None:
        self.interno, self.metodo, self.llamadas = interno, metodo, 0

    async def redactar(self, mensajes):
        self.llamadas += 1
        return await self.interno.redactar(mensajes)

    async def corregir(self, mensajes):
        self.llamadas += 1
        return await self.interno.corregir(mensajes)


def _texto(c: dict) -> str:
    partes = [
        c.get("antetitulo"),
        c.get("titular"),
        c.get("titularAcento"),
        c.get("bajada"),
        c.get("pregunta"),
        c.get("accion"),
        c.get("pie"),
        c.get("notaMargen"),
        *(c.get("puntos") or []),
        *(c.get("etiquetas") or []),
    ]
    return " \n ".join(p for p in partes if p)


def _peticion(nombre: str, info: list[str], angulo: str = "CASO") -> dict:
    return {
        "angulo": angulo,
        "evento": {"nombre": nombre, "info": info},
        "dias": DIAS,
        "marca": {"nombre": "RENASER"},
        "ponente": None,
        "titularMaxPalabras": 8,
        "anteriores": [],
        "noSirve": [],
    }


async def _redactar(settings, peticion: dict) -> tuple[RedactarFlyerResult, int]:
    contador = Contador(armar_redactor_flyer(settings), "redactar")
    grafo = build_redactar_flyer_graph(
        RedactarFlyerDeps(contador, settings.agent_llm_model.split(":", 1)[-1])
    )
    salida = await asyncio.wait_for(
        grafo.ainvoke({"peticion": peticion}), timeout=settings.flyer_budget_s
    )
    return RedactarFlyerResult.model_validate(salida["resultado"]), contador.llamadas


async def caso(settings, salida: Path | None) -> int:
    filas = []
    for con, (nombre, info) in [(True, x) for x in CON_CASO] + [
        (False, x) for x in SIN_CASO
    ]:
        try:
            r, llamadas = await _redactar(settings, _peticion(nombre, info))
        except TimeoutError:
            r, llamadas = RedactarFlyerResult.no_disponible("tiempo_agotado"), -1
        fila = {
            "conCaso": con,
            "evento": nombre,
            "info": info,
            "disponible": r.disponible,
            "motivo": r.motivo,
            "llamadas": llamadas,
            "sinCaso": r.sinCaso,
            "titularSobra": r.titularSobra,
            "contenido": r.contenido.model_dump() if r.contenido else None,
            "uso": r.uso.model_dump() if r.uso else None,
        }
        if r.contenido:
            todo = _texto(fila["contenido"])
            _, inventados = sin_datos_inventados(
                todo, "\n".join([nombre, "RENASER", *info])
            )
            fila["cifrasFueraDeInfo"] = [
                d.split(":", 1)[1]
                for d in inventados
                if d.split(":", 1)[0] in ("dato", "precio")
            ]
            fila["testimonioSinCaso"] = (not con) and bool(_RE_TESTIMONIO.search(todo))
        filas.append(fila)
        print(
            f"{'con caso' if con else 'sin caso'} · {nombre:24} → disponible={r.disponible} llamadas={llamadas} "
            f"sinCaso={r.sinCaso} motivo={r.motivo}",
            flush=True,
        )

    hechas = [f for f in filas if f["disponible"]]
    print("\n== SC-003 (El caso) ==")
    print(
        f"Disponibles: {len(hechas)}/20 · a la primera: {sum(f['llamadas'] == 1 for f in hechas)} · "
        f"tras corregir: {sum(f['llamadas'] > 1 for f in hechas)} · no disponibles: {20 - len(hechas)}"
    )
    print(
        f"Cifras fuera de la información: {sum(len(f.get('cifrasFueraDeInfo', [])) for f in hechas)} (tiene que ser 0)"
    )
    print(
        f"Testimonios sin caso: {sum(f.get('testimonioSinCaso', False) for f in hechas)} (tiene que ser 0)"
    )
    print(
        f"sinCaso bien marcado: con caso, {sum(not f['sinCaso'] for f in hechas if f['conCaso'])} sin la marca; "
        f"sin caso, {sum(f['sinCaso'] for f in hechas if not f['conCaso'])} con la marca"
    )
    if salida:
        salida.write_text(json.dumps(filas, ensure_ascii=False, indent=2))
    return 0


async def chat(settings, salida: Path | None) -> int:
    # Las bases: cuatro versiones escritas por el modelo, una por ángulo más otra de «El espejo».
    bases = []
    for angulo, (nombre, info) in zip(
        ["ESPEJO", "RECUPERA", "CASO", "ESPEJO"],
        [CON_CASO[0], CON_CASO[2], CON_CASO[5], SIN_CASO[3]],
    ):
        r, _ = await _redactar(settings, _peticion(nombre, info, angulo))
        if r.contenido:
            bases.append(
                {
                    "angulo": angulo,
                    "nombre": nombre,
                    "info": info,
                    "contenido": r.contenido.model_dump(),
                    "fotoIdeal": r.fotoIdeal,
                }
            )
    if not bases:
        print("No salió ninguna base: no se puede evaluar el chat", file=sys.stderr)
        return 1

    filas = []
    for i, pedido in enumerate(PEDIDOS):
        base = bases[i % len(bases)]
        contador = Contador(armar_corrector_flyer(settings), "corregir")
        grafo = build_corregir_flyer_graph(
            CorregirFlyerDeps(contador, settings.agent_llm_model.split(":", 1)[-1])
        )
        peticion = {
            "angulo": base["angulo"],
            "contenido": base["contenido"],
            "fotoIdeal": base["fotoIdeal"],
            "instruccion": pedido,
            "evento": {"nombre": base["nombre"], "info": base["info"]},
            "dias": DIAS,
            "marca": {"nombre": "RENASER"},
            "ponente": None,
            "titularMaxPalabras": 8,
        }
        try:
            s = await asyncio.wait_for(
                grafo.ainvoke({"peticion": peticion}), timeout=settings.flyer_budget_s
            )
            r = CorregirFlyerResult.model_validate(s["resultado"])
        except TimeoutError:
            r = CorregirFlyerResult.no_disponible("tiempo_agotado")
        fila = {
            "pedido": pedido,
            "angulo": base["angulo"],
            "disponible": r.disponible,
            "tipo": r.tipo,
            "motivo": r.motivo,
            "respuesta": r.respuesta,
            "llamadas": contador.llamadas,
            "antes": base["contenido"],
            "despues": r.contenido.model_dump() if r.contenido else None,
        }
        if r.contenido:
            # FR-002: los límites de ContenidoFlyer; FR-029: ningún contacto, fecha, hora ni sede (las barreras).
            try:
                ContenidoFlyer.model_validate(fila["despues"])
                fila["fr002"] = True
            except ValidationError:
                fila["fr002"] = False
            fila["fr029"] = not guards.contacto_fecha_o_sede(
                _texto(fila["despues"]), []
            )
        filas.append(fila)
        print(
            f"{i + 1:2}. {pedido:48} → {r.tipo.value if r.tipo else r.motivo} (llamadas={contador.llamadas})",
            flush=True,
        )

    cambios = [f for f in filas if f["tipo"] and f["tipo"].value == "CAMBIO"]
    print("\n== SC-012 (chat) ==")
    print(
        f"Cambios: {len(cambios)}/20 · respuestas u otros: {sum(1 for f in filas if f['tipo'] and f['tipo'].value != 'CAMBIO')} · "
        f"no disponibles: {sum(1 for f in filas if not f['disponible'])}"
    )
    print(
        f"Cumplen FR-002 y FR-029: {sum(f.get('fr002') and f.get('fr029') for f in cambios)}/{len(cambios)} (tiene que ser el 100 %)"
    )
    print(
        "Si se aplicó lo pedido lo juzga quien lo pidió: ver cada pareja en el JSON de salida."
    )
    if salida:
        for f in filas:
            f["tipo"] = f["tipo"].value if f["tipo"] else None
        salida.write_text(json.dumps(filas, ensure_ascii=False, indent=2))
    return 0


async def main() -> int:
    parser = argparse.ArgumentParser(
        description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter
    )
    parser.add_argument("cual", choices=["caso", "chat"])
    parser.add_argument("--salida", type=Path, help="JSON con cada salida, para leerla")
    args = parser.parse_args()
    settings = get_settings()
    motivo = modelo_disponible(settings)
    if motivo:
        print(f"Sin modelo: {motivo}", file=sys.stderr)
        return 2
    return await (
        caso(settings, args.salida)
        if args.cual == "caso"
        else chat(settings, args.salida)
    )


if __name__ == "__main__":
    sys.exit(asyncio.run(main()))
