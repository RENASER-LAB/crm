package com.renaser.crm.renaser_crm.shared.events;

import java.time.Instant;
import java.util.UUID;

/**
 * Publica P2 {@code attendee} · Escuchan P1 {@code scheduling} (mueve lo pendiente de ese día) y
 * P2 {@code ticketing} (las entradas valen hasta el nuevo fin).
 *
 * <p>Solo cambia la hora, nunca la fecha: un día con inscritos no se mueve de fecha.
 *
 * @param eventoSlug para leer la configuración del evento (qué plantilla es la encuesta)
 */
public record HorarioDeDiaCambiado(UUID eventoId, String eventoSlug, UUID diaEventoId,
                                   Instant inicioAntes, Instant finAntes,
                                   Instant inicio, Instant fin) {
}
