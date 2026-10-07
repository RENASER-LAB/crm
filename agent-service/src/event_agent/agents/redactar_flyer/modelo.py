"""Lo que se le pide al modelo: el contenido del flyer, la dirección de foto y si hay caso.

Las descripciones vienen del esquema del flyer de UHGO (`RenaserUHGO/src/lib/flyer/servidor.ts`),
sin los datos operativos: las fechas, horas y sedes las pinta el CRM.
"""
from __future__ import annotations

from pydantic import BaseModel, Field


def _opcional(descripcion: str) -> str:
    return descripcion + " Si no suma, devuelve null."


class FlyerModelo(BaseModel):
    antetitulo: str = Field(description="Dos o tres palabras que sitúan: qué tipo de cosa es. Ej: SESIÓN PRIVADA, TALLER PRESENCIAL.")
    titular: str = Field(description=(
        "PRIMERA mitad del titular, la idea que detiene el dedo. Máximo 45 caracteres. Habla del problema o "
        "del deseo de la persona, nunca del formato del evento."))
    titular_acento: str = Field(description=(
        "SEGUNDA mitad del titular, que se pinta en otro color y remata el giro. Máximo 45 caracteres. Juntas "
        "se leen como una sola frase: 'Quieres abundancia,' + 'pero vives en deuda.'"))
    bajada: str = Field(description="Copy secundario: qué es y para quién, en UNA línea. Máximo 100 caracteres; nunca compite con el titular.")
    pregunta: str | None = Field(default=None, description=_opcional(
        "Micro-hook: una pregunta corta en segunda persona que se descubre después del titular. Máximo 70 caracteres."))
    etiquetas: list[str] | None = Field(default=None, description=(
        "Hasta 4 palabras sueltas del riel lateral que resumen el recorrido (ej: MENTE, EMOCIÓN, RUMBO). Si son "
        "relleno, devuelve null."))
    puntos: list[str] = Field(description=(
        "1 o 2 frases de hasta 46 caracteres: qué se lleva quien va. La primera es la que se ve, bajo la marca. "
        "Concretas, sin adjetivos."))
    accion: str = Field(description="El texto del botón: corto, en imperativo o como acceso. Máximo 30 caracteres. Ej: RESERVA TU LUGAR.")
    pie: str | None = Field(default=None, description=_opcional(
        "Una condición práctica al pie, máximo 60 caracteres. Puede decir por qué canal escribir («Escríbenos por "
        "WhatsApp»), nunca el número, el enlace ni el correo."))
    nota_margen: str | None = Field(default=None, description=_opcional(
        "Frase de 3 a 5 palabras para el margen inferior. Casi siempre sobra: devuélvela solo si dice algo que el "
        "titular no dice."))
    foto_ideal: str = Field(description=(
        "La DIRECCIÓN de la foto para este ángulo: qué se ve, dónde, qué hace la persona, qué expresión. Concreta "
        "y grabable con un celular. Nunca una foto imposible, un montaje ni un cliché (billetes, cerebros, "
        "cadenas, autos de lujo)."))
    sin_caso: bool = Field(default=False, description=(
        "Solo para el ángulo «El caso»: true si en la información del evento NO hay un caso verificable. Entonces "
        "el flyer va por el mecanismo y no lleva ningún testimonio."))
