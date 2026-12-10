"""Proveedor determinista y sin red, para pruebas y e2e (AGENTES_AUTH=falso).

Escribe un reporte corto que SOLO cita cifras del pedido. Lee las cifras del bloque JSON que arma
`prompts.py` (entre las marcas CIFRAS_JSON); si no hay bloque, devuelve un texto sin números.
"""
from __future__ import annotations

import json
import re

from event_agent.proveedores.base import Proveedor, RespuestaIA

_RE_BLOQUE = re.compile(r"<<CIFRAS_JSON>>\s*(\{.*?\})\s*<<FIN_CIFRAS_JSON>>", re.DOTALL)
_RE_META = re.compile(r"<<META_JSON>>(\{.*?\})<<FIN_META_JSON>>", re.DOTALL)
_RE_SEG = re.compile(r"<<SEGUIMIENTO_META_JSON>>(\{.*?\})<<FIN_SEGUIMIENTO_META_JSON>>", re.DOTALL)
_DINERO = re.compile(r"ingres|pago|precio|monto|venta|soles|pen", re.IGNORECASE)


_CIFRAS_GENTE = ("registros", "inscritos", "interesados")


def _propuestas(cifras: dict[str, float], maximo: int) -> str:
    """Hasta `maximo` propuestas deterministas, una por tipo, con cifras reales y textos sin dígitos."""
    objetivo = next((k for k in ("registros", "inscritos") if k in cifras), None)
    previstas: list[dict] = []
    gente = next((k for k in _CIFRAS_GENTE if k in cifras), None)
    if gente:
        previstas.append({"tipo": "CUENTA_O_DIA", "cambio": "Anunciar desde la cuenta que mejor convierte y en los días con más registros.",
                          "cifra": gente, "resultadoEsperado": "Más registros con la misma inversión."})
    clave = next((k for k in ("conversionPct", "visitasLanding") if k in cifras), None)
    if clave:
        previstas.append({"tipo": "MENSAJE_O_LANDING", "cambio": "Probar una variante A/B del texto de la landing con el beneficio principal al inicio.",
                          "cifra": clave, "resultadoEsperado": "Que más visitas terminen registrándose."})
    if "interesados" in cifras:
        previstas.append({"tipo": "RECUPERAR_INTERESADOS", "cambio": "Escribirles esta semana a los interesados que no se inscribieron, desde Seguimiento.",
                          "cifra": "interesados", "resultadoEsperado": "Recuperar a una parte de quienes no se inscribieron."})
    lista = [{"tipo": p["tipo"], "cambio": p["cambio"], "dato": {"cifra": p["cifra"], "valor": cifras[p["cifra"]]},
              "cifraObjetivo": objetivo, "resultadoEsperado": p["resultadoEsperado"]} for p in previstas[:maximo]]
    return f"\n\n<<PROPUESTAS_JSON>>{json.dumps(lista, ensure_ascii=False)}<<FIN_PROPUESTAS_JSON>>"

# Frases que el falso reconoce en los mensajes ENTRANTES de Seguimiento (spec 031): determinista, sin IA.
_FRASES_SEG = (
    ("pidio_no_contacto", re.compile(r"no me escriban(?: m[aá]s)?", re.IGNORECASE)),
    ("dice_que_ya_pago", re.compile(r"ya pagu[eé]", re.IGNORECASE)),
    ("duda_precio", re.compile(r"cu[aá]nto cuesta", re.IGNORECASE)),
    ("pide_fecha_o_lugar", re.compile(r"d[oó]nde es", re.IGNORECASE)),
)


def _etiquetas_seguimiento(usuario: str) -> list[dict]:
    """Una etiqueta por frase conocida, con el fragmento literal tal como lo escribió la persona."""
    entrantes = [linea[len("[ENTRANTE] "):] for linea in usuario.splitlines() if linea.startswith("[ENTRANTE] ")]
    etiquetas: list[dict] = []
    for etiqueta, patron in _FRASES_SEG:
        for mensaje in entrantes:
            hallada = patron.search(mensaje)
            if hallada:
                etiquetas.append({"etiqueta": etiqueta, "frase": hallada.group(0)})
                break
    return etiquetas


def _fmt(v: float) -> str:
    return str(int(v)) if float(v).is_integer() else f"{v:.2f}"


# El chat de ventas (spec 041) tiene su propio doble: `falso_chat.ProveedorFalsoChat`, que `seleccion.crear_proveedor_chat`
# registra para el mismo modo AGENTES_AUTH=falso.


class ProveedorFalso:
    async def generar(self, sistema: str, usuario: str, *, timeout_s: float) -> RespuestaIA:
        seg = _RE_SEG.search(usuario)
        if seg:  # agente de Seguimiento (spec 031): etiquetas deterministas con frase literal de los mensajes de la persona, sin ajuste
            meta_seg = json.loads(seg.group(1))
            borrador = (f"Hola {meta_seg['nombre']}, gracias por tu interés en {meta_seg['evento']}. "
                        "¿Te ayudamos a reservar tu lugar? Quedamos atentos a tu respuesta.")
            if not meta_seg.get("ventanaAbierta", True):
                borrador = f"Hola {meta_seg['nombre']}, ¿te animas a {meta_seg['evento']}?"
            etiquetas = _etiquetas_seguimiento(usuario)
            if any(e["etiqueta"] == "pidio_no_contacto" for e in etiquetas):
                borrador = None
            elif meta_seg.get("pagoPendiente") and any(e["etiqueta"] == "dice_que_ya_pago" for e in etiquetas):
                borrador = f"¡Gracias, {meta_seg['nombre']}! Estamos validando tu pago y te confirmamos apenas se refleje."
            texto_seg = json.dumps({"etiquetas": etiquetas, "ajuste": None, "borrador": borrador, "eventoOfrecidoId": None},
                                   ensure_ascii=False)
            return RespuestaIA(texto=texto_seg, proveedor=Proveedor.FALSO, modelo="falso", costo_usd=0.0)
        m = _RE_BLOQUE.search(usuario)
        cifras: dict[str, float] = json.loads(m.group(1)) if m else {}
        mm = _RE_META.search(usuario)
        meta: dict = json.loads(mm.group(1)) if mm else {}
        gratis = meta.get("acceso") == "GRATIS"
        # Imita lo que piden las reglas: nombra el alcance y la semana; en pago habla de ingresos; en gratis, nada de dinero.
        encabezado = (f"Semana del {meta['desde']} al {meta['hasta']} de {meta['nombre']}.\n\n"
                      if {"desde", "hasta", "nombre"} <= meta.keys() else "")
        sin_dinero = {k: v for k, v in cifras.items() if not _DINERO.search(k)}
        base = sin_dinero if (gratis or sin_dinero) else cifras
        if base:
            nombre, valor = next(iter(base.items()))
            pasado = f"**Lo que pasó:** {nombre} fue {_fmt(valor)} en el período."
        else:
            pasado = "**Lo que pasó:** hubo movimiento en el período."
        if not gratis and meta:
            ingresos = next(((k, v) for k, v in cifras.items() if re.search("ingres", k, re.IGNORECASE)), None)
            pasado += (f" Los ingresos ({ingresos[0]}) fueron {_fmt(ingresos[1])}." if ingresos
                       else " No hay cifra de ingresos en el período.")
        texto = (
            f"{encabezado}{pasado}\n\n"
            "**Lo que preocupa:** conviene vigilar que el ritmo no baje.\n\n"
            "**Acción sugerida:** revisar con el equipo qué canal trajo más gente y repetirlo."
        )
        maximo = meta.get("maxPropuestas", 0)
        if isinstance(maximo, int) and maximo > 0:
            texto += _propuestas(cifras, maximo)
        return RespuestaIA(texto=texto, proveedor=Proveedor.FALSO, modelo="falso", costo_usd=0.0)
