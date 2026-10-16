package com.renaser.crm.renaser_crm.redes.automatizacion.infraestructura;

import tools.jackson.databind.JsonNode;

/**
 * Lo que el CRM le pide al portero por su puerto interno (specs/014): la salud de una cuenta (lectura por
 * contrato) y el simulador de reglas con canal falso. Nada de esto envía a una persona.
 */
public interface PorteroApi {

    /** @param cuenta {@code cuenta:<red>:<id_externo>} */
    JsonNode salud(String cuenta);

    /** {@code {regla, evento}} → {@code {decisiones[{paso, resultado, motivo}]}}, sin enviar. */
    JsonNode simular(JsonNode cuerpo);

    /** El portero no respondió o no está configurado. Nunca lleva su credencial. */
    final class NoDisponible extends RuntimeException {
        public NoDisponible(String motivo) {
            super(motivo);
        }
    }
}
