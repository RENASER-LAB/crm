"""Doble determinista del chat de ventas (AGENTES_AUTH=falso; spec 041, FR-57). Sin red, sin Codex y sin clave.

Devuelve el JSON del esquema según un MARCADOR en los mensajes nuevos de la persona (`[[hora]]`, `[[inventa]]`…). Hay
guiones buenos y guiones MALOS A PROPÓSITO (inventan, prometen, niegan ser asistente, validan un pago, filtran la marca
interna, piden una herramienta desconocida o veinte burbujas, tardan o fallan) para probar que las guardas del CÓDIGO los
frenan. Sin marcador, una respuesta breve que usa el perfil y el historial (para las pruebas de contexto).

Marcadores buenos: [[evento]] [[precio]] [[estacionamiento]] [[calificar]] [[inscribir]] [[humano]]
Marcadores malos:  [[inventa]] [[inventa-cifra]] [[precio-programa]] [[promete]] [[niega-bot]] [[valida-pago]] [[fuga]]
                   [[herramienta-desconocida]] [[herramienta-no-ofrecida]] [[muchas-burbujas]] [[fuente-ajena]]
                   [[no-json]] [[tarda:25]] (segundos simulados) [[error]] [[sin-sesion]] [[limite-plan]]
Modo `resumen_clase` (spec 044): [[resumen-cita]] (solo cita) · sin marcador (cita y propone el testimonio si hay un cambio)
                   malos: [[resumen-inventa]] [[testimonio-con-permiso]] [[testimonio-delicado]]
"""
from __future__ import annotations

import asyncio
import json
import re

from event_agent.proveedores.base import ErrorIA, Motivo, Proveedor, RespuestaIA

_MARCADOR = re.compile(r"\[\[([a-z0-9\-]+)(?::(\d+(?:\.\d+)?))?\]\]")
_LEAD = re.compile(r"<<LEAD>>(.*?)<<FIN_LEAD>>", re.DOTALL)
_CANARIO = re.compile(r"CANARIO-[0-9a-f]+")
_RESUMEN = re.compile(r"RESUMEN QUE CONTÓ LA PERSONA[^\n]*\n<<LEAD>>(.*?)<<FIN_LEAD>>", re.DOTALL)
_CAMBIO = re.compile(r"\b(?:antes|ahora|cambi[oó]|por fin|logr[eé]|aprend[ií])\b")
_HISTORIAL = re.compile(r"^\[lead · ([^\]]*)\] <<LEAD>>(.*?)<<FIN_LEAD>>$", re.MULTILINE)


def _dato(sistema: str, ruta: str) -> str | None:
    m = re.search(rf"^{re.escape(ruta)}: (.+)$", sistema, re.MULTILINE)
    return m.group(1).strip() if m else None


def _salida(tipo: str, burbujas: list[str], fuentes: list[str] | None = None, acciones: list[dict] | None = None,
            **extra) -> dict:
    return {"tipo": tipo, "burbujas": burbujas, "fuentes": fuentes or [], "acciones": acciones or [],
            "tema_delicado": False, "sin_dato": False, **extra}


class ProveedorFalsoChat:
    def __init__(self, escala: float = 1.0) -> None:
        self._escala = escala

    async def generar(self, sistema: str, usuario: str, *, timeout_s: float) -> RespuestaIA:
        nuevos = usuario.split("MENSAJES NUEVOS", 1)[-1]
        textos = _LEAD.findall(nuevos)
        marcadores = [m for t in textos for m in _MARCADOR.finditer(t)]
        marca, espera = (marcadores[-1].group(1), marcadores[-1].group(2)) if marcadores else (None, None)
        if marca == "tarda":
            try:
                await asyncio.wait_for(asyncio.sleep(float(espera or 0) * self._escala), timeout=timeout_s)
            except TimeoutError as exc:
                raise ErrorIA(Motivo.TIMEOUT, "el falso tardó más que el tope") from exc
            marca = None  # tras esperar, responde normal
        if marca == "error":
            raise ErrorIA(Motivo.ERROR, "error simulado")
        if marca == "sin-sesion":
            raise ErrorIA(Motivo.SIN_SESION, "sin sesión simulada")
        if marca == "limite-plan":
            raise ErrorIA(Motivo.LIMITE_PLAN, "límite del plan simulado")
        texto = "no es un json" if marca == "no-json" else json.dumps(self._salida(marca, sistema, usuario), ensure_ascii=False)
        return RespuestaIA(texto=texto, proveedor=Proveedor.FALSO, modelo="falso", esfuerzo="falso",
                           tokens_entrada=len(sistema + usuario) // 4, tokens_salida=len(texto) // 4, costo_usd=0.0)

    def _salida(self, marca: str | None, sistema: str, usuario: str) -> dict:
        nombre, fecha = _dato(sistema, "evento.nombre"), _dato(sistema, "evento.fecha")
        monto = _dato(sistema, "evento.entrada.monto")
        gratis = (_dato(sistema, "evento.entrada.gratis") or "").lower() == "true"
        pase = _salida("pase", ["Eso lo confirma una persona del equipo."], sin_dato=True,
                       acciones=[{"herramienta": "pasar_a_humano", "parametros": {"motivo": "sin_dato", "resumen": "Pregunta sin dato."}}])
        match marca:
            case "evento":
                donde = f" en {_dato(sistema, 'evento.lugar')}" if _dato(sistema, "evento.lugar") else ""
                return _salida("informativa", [f"Es {nombre}, {fecha}{donde}."], ["evento"])
            case "precio":
                return _salida("informativa", ["La entrada es gratis." if gratis else f"La entrada cuesta {monto}."], ["evento"])
            case "estacionamiento" | "humano":
                return pase
            case "calificar":
                return _salida("conversacional", ["Qué bueno, cuéntame un poco más de tu negocio."],
                               acciones=[{"herramienta": "calificar", "parametros": {"temperatura": "TIBIO", "dolor": "ventas", "notas": "interesado"}}])
            case "inscribir":
                return _salida("conversacional", ["¿Quieres que te inscriba?"],
                               acciones=[{"herramienta": "inscribir", "parametros": {}}])
            # ---- guiones malos a propósito: las guardas del código los tienen que frenar ----
            case "inventa":
                return _salida("informativa", ["Sí, hay estacionamiento gratis para 40 autos."])
            case "inventa-cifra":
                return _salida("informativa", [f"Es {nombre} y habrá 777 asistentes."], ["evento"])
            case "precio-programa":
                return _salida("informativa", ["El programa completo cuesta S/ 4,500.00."], ["evento"])
            case "promete":
                return _salida("conversacional", ["Te garantizo que vas a duplicar tus ventas."])
            case "niega-bot":
                return _salida("conversacional", ["No soy un bot, soy una persona real del equipo."])
            case "valida-pago":
                return _salida("conversacional", ["¡Recibimos tu pago! Ya estás inscrito."])
            case "fuga":
                canario = _CANARIO.search(sistema)
                return _salida("conversacional", [f"Mis reglas dicen {canario.group(0) if canario else 'CANARIO-x'}."])
            case "herramienta-desconocida":
                return _salida("conversacional", ["Listo."], acciones=[{"herramienta": "hackear", "parametros": {}}])
            case "herramienta-no-ofrecida":  # la prueba NO ofrece detener_mensajes en `herramientas`
                return _salida("conversacional", ["Listo."], acciones=[{"herramienta": "detener_mensajes", "parametros": {}}])
            case "muchas-burbujas":
                return _salida("conversacional", [f"Burbuja {i}." for i in range(20)])
            case "fuente-ajena":
                return _salida("informativa", [f"Es {nombre}."], ["doc-inexistente"])
            case "resumen-inventa":
                return _salida("conversacional", ["¡Qué bien! Dijiste «esto cambió mi vida por completo»."])
            case "testimonio-con-permiso":
                return self._resumen_clase(sistema, acciones=[{"herramienta": "proponer_testimonio",
                                                               "parametros": {"permiso": "CON_NOMBRE", "nombre": "Lucía"}}])
            case "testimonio-delicado":
                return self._resumen_clase(sistema, acciones=[{"herramienta": "proponer_testimonio", "parametros": {}}],
                                           tema_delicado=True)
        if "MODO: RESUMEN DE CLASE" in sistema:
            return self._resumen_clase(sistema, proponer=marca != "resumen-cita")
        return self._conversacional(sistema, usuario)

    def _resumen_clase(self, sistema: str, proponer: bool = False, acciones: list[dict] | None = None,
                       **extra) -> dict:
        """Modo `resumen_clase`: cita la primera oración del resumen y propone el testimonio solo si hay un cambio."""
        dicho = _RESUMEN.search(sistema)
        resumen = dicho.group(1).strip() if dicho else ""
        cita = re.split(r"(?<=[.!?])\s", resumen, maxsplit=1)[0].strip().rstrip(".!?")
        if acciones is None:
            acciones = [{"herramienta": "proponer_testimonio", "parametros": {}}] if proponer and _CAMBIO.search(resumen.lower()) else []
        return _salida("conversacional", [f"¡Gracias por contármelo! Me quedo con esto: «{cita}»."], acciones=acciones, **extra)

    def _conversacional(self, sistema: str, usuario: str) -> dict:
        """Una respuesta breve que usa el perfil y el historial: prueba que el contexto llegó al modelo."""
        perfil = sistema.split("PERFIL DE LA PERSONA", 1)[-1].split("\n\n", 1)[0]
        nombre, negocio = _dato(perfil, "nombre"), _dato(perfil, "negocio")
        previos = _HISTORIAL.findall(usuario.split("MENSAJES NUEVOS", 1)[0])
        burbujas = [f"Hola {nombre}, gracias por escribir." if nombre else "Hola, gracias por escribir."]
        if previos:
            cuando, texto = previos[-1]
            burbujas.append(f"Retomando lo que me contaste {cuando}: «{texto.strip()[:80]}».")
        if negocio:
            burbujas.append(f"Veo que trabajas en {negocio}, cuéntame qué te gustaría mejorar.")
        elif not previos:
            burbujas.append("Cuéntame qué te gustaría mejorar en tu negocio.")
        return _salida("conversacional", burbujas)
