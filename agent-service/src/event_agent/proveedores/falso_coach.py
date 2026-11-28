"""Doble determinista del coach (spec 043): puntajes y cambios fijos. Sin red, sin Codex y sin clave.

Califica todo con 2 y propone un solo cambio de instrucciones que cita la primera cifra del contexto. Lo usa
`crear_proveedor_coach` cuando el servicio corre con el proveedor falso, y las pruebas.
"""
from __future__ import annotations

import json
import re

from event_agent.proveedores.base import Proveedor, RespuestaIA

_CIFRA = re.compile(r"^cifra (\S+) = (\S+)$", re.MULTILINE)
CRITERIOS = ("intencion", "respuesta_directa", "memoria", "voz", "veracidad", "encaje", "siguiente_paso", "cuidado")


class ProveedorFalsoCoach:
    async def generar(self, sistema: str, usuario: str, *, timeout_s: float) -> RespuestaIA:
        salida = self._informe(usuario) if "coach semanal" in sistema else self._calificar()
        return RespuestaIA(texto=json.dumps(salida, ensure_ascii=False), proveedor=Proveedor.FALSO, modelo="falso",
                           esfuerzo="falso", tokens_entrada=0, tokens_salida=0, costo_usd=0.0)

    @staticmethod
    def _calificar() -> dict:
        return {"criterios": dict.fromkeys(CRITERIOS, 2), "momento_clave": "Cuando ofreció el siguiente paso",
                "mejoras": ["Ofrece un botón para inscribirse."]}

    @staticmethod
    def _informe(usuario: str) -> dict:
        cifra = _CIFRA.search(usuario)
        if cifra is None:
            return {"resumen": "Sin cifras que justifiquen un cambio.", "cambios": []}
        nombre, valor = cifra.group(1), float(cifra.group(2))
        return {"resumen": f"Con {nombre} = {valor:g} se propone un cambio.", "cambios": [{
            "tipo": "INSTRUCCIONES", "objetivo": None, "titulo": "Cierra con una pregunta",
            "antes": None, "despues": "Termina cada respuesta con una pregunta que lleve al siguiente paso.",
            "datoCifra": nombre, "datoValor": valor, "resultadoEsperado": "Más conversaciones con siguiente paso."}]}
