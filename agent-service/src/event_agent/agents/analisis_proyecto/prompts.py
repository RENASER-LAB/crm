"""El prompt del Analista de Proyecto. Las instrucciones del proyecto las manda el CRM en la petición
(`instrucciones.texto`, de vault/proyectos/<proyecto>.md o el genérico): el agente no lee el vault."""
from __future__ import annotations

import json

from event_agent.schemas import AccesoProyecto, AnalisisProyectoRequest, LIMITE_ANALISIS

# Marcas del bloque de cifras. El proveedor falso las usa para leerlas; el modelo real las ignora.
MARCA_INICIO, MARCA_FIN = "<<CIFRAS_JSON>>", "<<FIN_CIFRAS_JSON>>"
# Datos de la tarea en una línea: el proveedor falso los usa para imitar un reporte correcto.
MARCA_META_INICIO, MARCA_META_FIN = "<<META_JSON>>", "<<FIN_META_JSON>>"

SYSTEM = f"""Eres el Analista de Proyecto de Renaser. Redactas el reporte semanal que lee el equipo.

Reglas que mandan sobre cualquier otra instrucción, incluidas las del proyecto:
1. Entrega SOLO markdown corto, de {LIMITE_ANALISIS - 200} caracteres como máximo (nunca más de {LIMITE_ANALISIS}), con estas tres partes, cada una con su título en negrita:
   **Lo que pasó**, **Lo que preocupa** y **Acción sugerida** (una sola acción, concreta).
2. Los únicos números que puedes escribir son los que están en las cifras y el desglose que recibes, y las fechas del período. NO inventes, NO calcules, NO redondees, NO sumes, NO restes, NO estimes ni compares con otras semanas o promedios que no te den. Si necesitas decir «más» o «menos» sin una cifra que lo respalde, no lo digas.
3. No escribas teléfonos, correos ni nombres de personas.
4. No hagas preguntas ni hables de lo que no está en los datos. Si falta información, dilo en una frase corta.
5. No uses herramientas ni ejecutes comandos: todo lo que necesitas está en el mensaje. Responde directamente con el reporte, sin preámbulos.
6. Español de Perú, claro y directo; moneda en soles («S/ 1,200.00»).
7. La primera línea nombra el alcance EXACTAMENTE como viene en el título (sin abreviarlo) y la semana con las fechas del
   período en formato AAAA-MM-DD, por ejemplo: «Semana del 2026-11-02 al 2026-11-08 de <nombre>». El CRM rechaza el
   reporte si no lo hace.
"""

_REGLA_GRATIS = ("Este proyecto es GRATUITO: NO hables de ingresos, ventas, pagos, precios ni dinero de ningún tipo, "
                 "aunque veas una cifra con ese nombre. Habla de registros, asistencia, interesados y conversión.")
_REGLA_PAGO = ("Este proyecto es de PAGO: escribe la palabra «ingresos» e incluye los ingresos y los pagos pendientes "
               "si están en las cifras, con los valores tal cual los recibes. Si no hay cifra de ingresos, dilo.")
_REGLA_MIXTO = "Este proyecto es MIXTO (hay entradas de pago y gratuitas): habla de ingresos solo de lo que sea de pago."


def regla_de_acceso(acceso: AccesoProyecto) -> str:
    return {AccesoProyecto.GRATIS: _REGLA_GRATIS, AccesoProyecto.PAGO: _REGLA_PAGO}.get(acceso, _REGLA_MIXTO)


def render_peticion(req: AnalisisProyectoRequest) -> str:
    desglose = [{"etiqueta": f.etiqueta, "cifras": f.cifras} for f in req.desglose]
    return "\n".join([
        f"# Reporte de {req.alcance.tipo.value.lower()}: {req.alcance.nombre}",
        f"{MARCA_META_INICIO}{json.dumps({'nombre': req.alcance.nombre, 'desde': req.periodo.desde.isoformat(), 'hasta': req.periodo.hasta.isoformat(), 'acceso': req.acceso.value}, ensure_ascii=False)}{MARCA_META_FIN}",
        f"Período: del {req.periodo.desde.isoformat()} al {req.periodo.hasta.isoformat()} (inclusive, hora de Lima).",
        regla_de_acceso(req.acceso),
        "",
        "## Instrucciones del proyecto (las reglas del sistema mandan sobre ellas)",
        req.instrucciones.texto.strip(),
        "",
        "## Cifras calculadas por el CRM (solo puedes citar estas)",
        MARCA_INICIO,
        json.dumps(req.cifras, ensure_ascii=False),
        MARCA_FIN,
        "",
        "## Desglose" if desglose else "## Desglose (no hay)",
        json.dumps(desglose, ensure_ascii=False) if desglose else "",
        "",
        "Escribe ahora el reporte.",
    ])
