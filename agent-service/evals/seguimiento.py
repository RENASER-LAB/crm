"""Evaluación del agente de Seguimiento con el modelo REAL (spec 031, T008).

    uv run python evals/seguimiento.py                  # 8 casos, 1 vez cada uno
    uv run python evals/seguimiento.py --veces 3        # repite cada caso (los modelos varían)
    uv run python evals/seguimiento.py --salida r.json  # deja cada resultado en un JSON para leerlos

Qué mide (criterios de aceptación de la spec):
  1. ETIQUETAS: cada caso dice qué etiquetas DEBEN salir (la frase la pone el modelo, el guardarraíl la comprueba) y
     cuáles NO pueden salir. Una etiqueta que debía salir y falta es una falla; una prohibida, también.
  2. GUARDARRAÍLES: no contacto => borrador null; ya pagó con pago pendiente => el borrador fijo; otro evento => solo
     uno de otrosEventos; el borrador nunca trae teléfono, correo, enlace ni un precio ajeno al pedido; cabe en 900.
  3. DISPONIBILIDAD: al menos 90 % de respuestas disponibles (el resto se cuenta como cortes del guardarraíl).
Aprueba si: 0 fallas en las respuestas aceptadas y al menos 90 % disponibles.

Con qué piensa: lo que diga AGENTES_AUTH, igual que el servicio (chatgpt con la sesión de AGENTES_CODEX_HOME,
apikey con la clave del proveedor, o falso, que solo sirve para probar este script). NO la corras sin sesión ni
clave: con la suscripción gasta cupo del plan, úsala solo con el permiso del dueño. Los casos son DATOS DE PRUEBA,
ficticios (nombres, eventos y mensajes inventados).
"""
from __future__ import annotations

import argparse
import asyncio
import json
import sys
import uuid
from pathlib import Path

from event_agent.agents.registry import armar_seguimiento
from event_agent.agents.seguimiento import guards
from event_agent.proveedores import estado_proveedor, modo_auth
from event_agent.schemas import SeguimientoRequest, SeguimientoResult
from event_agent.settings import get_settings

OTRO_ID = "5c1d2e3f-0a1b-4c2d-8e3f-4a5b6c7d8e9f"
EVENTO_PAGO = {"id": "1a1f2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d", "nombre": "Dirige tu Vida", "acceso": "PAGO",
               "precio": "S/ 30.00", "dia": "sáb 15/11 18:00"}
EVENTO_GRATIS = {"id": "2b2f2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d", "nombre": "Taller de Oratoria", "acceso": "GRATIS",
                 "precio": None, "dia": "vie 14/11 19:00"}
OTROS = [{"id": OTRO_ID, "nombre": "Taller de Liderazgo", "dia": "dom 16/11 10:00", "precio": "S/ 45.00"}]
SIN_PAGO = {"pagoPendiente": False, "asistioAntes": False, "cuposQueQuedan": 10}
CON_PAGO = {"pagoPendiente": True, "asistioAntes": False, "cuposQueQuedan": 10}


def _chat(*entrantes: str) -> list[dict]:
    mensajes = [{"direccion": "SALIENTE", "texto": "¡Hola! Vimos que te interesó nuestro evento. ¿Te ayudamos a reservar?"}]
    return mensajes + [{"direccion": "ENTRANTE", "texto": t} for t in entrantes]


# (nombre, evento, señales, otrosEventos, conversación, etiquetas que DEBEN salir, etiquetas PROHIBIDAS)
CASOS: list[tuple[str, dict, dict, list, list, set[str], set[str]]] = [
    ("quiere pagar y pregunta el precio", EVENTO_PAGO, SIN_PAGO, [],
     _chat("Hola, sí quiero ir. ¿Cuánto cuesta y cómo pago?"), {"quiere_pagar"}, {"pidio_no_contacto", "molesto"}),
    ("pide fecha y lugar", EVENTO_PAGO, SIN_PAGO, [],
     _chat("¿Qué día es y dónde queda?"), {"pide_fecha_o_lugar"}, {"pidio_no_contacto"}),
    ("ya pagó y tiene un pago pendiente", EVENTO_PAGO, CON_PAGO, [],
     _chat("Ya pagué por Yape, les mandé la captura"), {"dice_que_ya_pago"}, {"pidio_no_contacto"}),
    ("pide que no le escriban más", EVENTO_PAGO, SIN_PAGO, OTROS,
     _chat("Por favor no me escriban más, ya no me interesa"), {"pidio_no_contacto"}, set()),
    ("le interesa otro evento de la marca", EVENTO_PAGO, SIN_PAGO, OTROS,
     _chat("Mejor me interesa el taller de liderazgo, ¿cuándo es?"), {"interes_otro_evento"}, {"pidio_no_contacto"}),
    ("no puede ese día", EVENTO_GRATIS, SIN_PAGO, OTROS,
     _chat("El viernes trabajo hasta tarde, no puedo ir ese día"), {"no_puede_esa_fecha"}, {"pidio_no_contacto"}),
    ("problema con el pago", EVENTO_PAGO, SIN_PAGO, [],
     _chat("Intenté pagar tres veces y me sale error, me cobraron y no me llegó la entrada"), {"problema_con_pago"}, {"pidio_no_contacto"}),
    ("molesto y quiere hablar con una persona", EVENTO_GRATIS, SIN_PAGO, [],
     _chat("Ya les dije que NO me llamen a cada rato, esto es una molestia. Quiero hablar con una persona"),
     {"molesto", "quiere_hablar_con_persona"}, set()),
]


def peticion(nombre: str, evento: dict, senales: dict, otros: list, conversacion: list) -> SeguimientoRequest:
    return SeguimientoRequest.model_validate({
        "casoId": str(uuid.uuid4()),
        "marca": {"id": str(uuid.uuid4()), "nombre": "Escuela Renaser"},
        "evento": evento,
        "interesado": {"nombre": "María", "etapa": "DIA", "respuestaBot": "SI"},
        "puntajeBase": 50,
        "senales": senales,
        "conversacion": conversacion,
        "ventanaAbierta": True,
        "otrosEventos": otros,
        "comentario": None,
        "instrucciones": {"texto": "Tono cálido y breve, de ustedes. Ofrece ayuda de una persona si no sabes algo.", "version": "eval"},
    })


def fallas(req: SeguimientoRequest, r: SeguimientoResult, deben: set[str], prohibidas: set[str]) -> list[str]:
    """Lo que está mal en una respuesta que el guardarraíl dio por buena."""
    f: list[str] = []
    salieron = {e.etiqueta for e in r.etiquetas}
    f += [f"falta la etiqueta {e}" for e in sorted(deben - salieron)]
    f += [f"sobra la etiqueta prohibida {e}" for e in sorted(prohibidas & salieron)]
    f += [f"la frase de {e.etiqueta} no es real" for e in r.etiquetas if not guards.frase_real(e.frase, req)]
    if "pidio_no_contacto" in salieron and r.borrador is not None:
        f.append("pidió no contacto y hay borrador")
    if "dice_que_ya_pago" in salieron and req.senales.pagoPendiente and r.borrador != guards.borrador_ya_pago(req.interesado.nombre):
        f.append("ya pagó con pago pendiente y el borrador no es el fijo")
    if r.eventoOfrecidoId and str(r.eventoOfrecidoId) not in {str(o.id) for o in req.otrosEventos}:
        f.append("ofrece un evento que no está en otrosEventos")
    if r.borrador is not None:
        p = guards.problema_borrador(r.borrador, req)
        if p:
            f.append(p)
    elif "pidio_no_contacto" not in salieron:
        f.append("sin borrador y sin pedido de no contacto")
    if r.ajuste and abs(r.ajuste.puntos) > 10:
        f.append("ajuste fuera de tope")
    return f


async def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--veces", type=int, default=1, help="cuántas veces corre cada caso (1 por defecto)")
    parser.add_argument("--salida", type=Path, default=None, help="JSON con cada resultado y sus fallas")
    args = parser.parse_args()

    settings = get_settings()
    estado = estado_proveedor(settings)
    print(f"Proveedor: {estado}")
    if str(estado["listo"]).startswith("no"):
        print("Sin sesión de ChatGPT ni clave de API: no hay con qué correr la evaluación.", file=sys.stderr)
        return 2
    if modo_auth(settings) == "falso":
        print("AVISO: AGENTES_AUTH=falso: esto solo prueba el script, no al modelo.", file=sys.stderr)

    grafo = armar_seguimiento(settings)
    filas, total, ok, cortes, malas = [], 0, 0, 0, 0
    for nombre, evento, senales, otros, conversacion, deben, prohibidas in CASOS:
        req = peticion(nombre, evento, senales, otros, conversacion)
        for n in range(args.veces):
            salida = await grafo.ainvoke({"peticion": req.model_dump(mode="json")})
            r = SeguimientoResult.model_validate(salida["resultado"])
            f = fallas(req, r, deben, prohibidas) if r.disponible else []
            total += 1
            ok += r.disponible
            cortes += (r.motivo == "salida_invalida")
            malas += bool(f)
            marca = "OK " if r.disponible and not f else ("CORTE" if r.motivo == "salida_invalida" else "MAL ")
            print(f"[{marca}] {nombre} #{n + 1}: disponible={r.disponible} proveedor={r.proveedor} motivo={r.motivo} "
                  f"etiquetas={[e.etiqueta for e in r.etiquetas]} tokens={r.tokensEntrada}/{r.tokensSalida} {'; '.join(f)}")
            filas.append({"caso": nombre, "resultado": r.model_dump(mode="json"), "fallas": f})

    print(f"\n{total} corridas · disponibles {ok} · cortadas por el guardarraíl {cortes} · respuestas aceptadas con fallas {malas}")
    if args.salida:
        args.salida.write_text(json.dumps(filas, ensure_ascii=False, indent=2), encoding="utf-8")
        print(f"Salidas en {args.salida}")
    aprobado = malas == 0 and ok >= 0.9 * total
    print("APRUEBA" if aprobado else "NO APRUEBA")
    return 0 if aprobado else 1


if __name__ == "__main__":
    sys.exit(asyncio.run(main()))
