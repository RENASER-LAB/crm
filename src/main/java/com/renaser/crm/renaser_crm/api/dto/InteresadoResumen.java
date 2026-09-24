package com.renaser.crm.renaser_crm.api.dto;

import java.time.Instant;
import java.util.UUID;

/**
 * Un interesado en la lista de la consola.
 *
 * @param telefono       enmascarado, como en Conversaciones: la lista se mira en pantallas
 *                       compartidas y el número completo no hace falta para decidir a quién atender
 * @param evento         el nombre del evento, o null si escribió sin elegir uno
 * @param conversacionId para abrir su chat en {@code /conversaciones?id=}; null si no hay
 * @param convertidoEn   cuándo se inscribió; null mientras no
 */
public record InteresadoResumen(UUID id, String telefono, String nombre, UUID eventoId, String evento,
                                String origen, String temperatura, Instant primerContacto,
                                Instant ultimoContacto, Instant convertidoEn, UUID asistenteId,
                                UUID conversacionId) {
}
