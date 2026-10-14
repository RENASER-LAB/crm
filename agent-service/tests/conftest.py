"""Dobles de prueba compartidos: sin red, sin clave y sin disco.

Los del grafo `chatbot` (ClasificadorFalso, el contexto de demo, las notas FAQ del vault) se fueron
con él: era el bot de Spring, que se quitó (docs/limpieza-bot-antiguo.md).
"""
from __future__ import annotations


class VaultEnMemoria:
    """`AlmacenResumenes` en memoria: guarda lo que el grafo de feedback escribiría en el vault."""

    def __init__(self):
        self.escritos: dict[str, str] = {}

    def escribir_resumen(self, slug: str, nombre_archivo: str, contenido: str) -> str:
        ruta = f"vault/resumenes/{slug}/{nombre_archivo}"
        self.escritos[ruta] = contenido
        return ruta
