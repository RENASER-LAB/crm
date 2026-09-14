package com.renaser.crm.renaser_crm.scheduling;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Lectura de la agenda de una persona. API pública del módulo {@code scheduling}.
 *
 * <p>Existe para que nadie —ni la consola, ni el harness de demo— tenga que alcanzar el
 * repositorio JPA interno para saber qué quedó programado.
 */
public interface AgendaConsulta {

    List<EnvioAgendado> de(UUID asistenteId);

    /** Vista de sólo lectura de una fila de {@code envio_programado}. */
    record EnvioAgendado(
            UUID id,
            String plantilla,
            int offsetMin,
            Instant sendAt,
            String estado,
            boolean tarde,
            String motivo) {
    }
}
