package com.renaser.crm.renaser_crm.api.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Una fila de {@code /contactos}: una persona (un teléfono), con sus eventos juntos.
 *
 * @param id              id estable de la ficha: UUID v3 del teléfono (no lo revela)
 * @param telefono        enmascarado, como en las demás listas
 * @param etapa           una sola etapa para la fila: la del evento filtrado o, sin filtro, la más
 *                        avanzada que siga viva
 * @param temperatura     la más alta de su interés, o {@code null}
 * @param eventos         cada evento en el que está, con su etapa
 * @param conversacionId  para abrir su chat; {@code null} si nunca escribió
 * @param baja            pidió no recibir más mensajes
 */
public record ContactoResumen(UUID id, String telefono, String nombre, String etapa, String temperatura,
                              List<EventoEtapa> eventos, List<String> etiquetas, Instant ultimaActividad,
                              UUID conversacionId, boolean baja) {

    /**
     * @param motivo por qué está en «Perdido» ({@code BAJA}, {@code CANCELADO}, {@code NO_SHOW},
     *               {@code A_MANO}); {@code null} en otra etapa
     */
    public record EventoEtapa(UUID eventoId, String evento, String etapa, String motivo) {
    }
}
