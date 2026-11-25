package com.renaser.crm.renaser_crm.citas.dominio;

import java.time.Instant;
import java.util.UUID;

/**
 * Una cita de una persona (su teléfono E.164) en una agenda. {@code horarioClave} existe solo mientras la cita está {@code AGENDADA}: es lo
 * que impide dos citas en el mismo horario (restricción única) y la que deja de estar agendada suelta su horario.
 */
public record Cita(UUID id, UUID agendaId, String telefono, String nombre, Instant inicio, Instant fin, EstadoDeCita estado,
                   OrigenDeCita origen, UUID reagendadaDe, String claveIdempotencia, String googleEventoId, String creadaPor,
                   Instant creadaEn, Instant actualizadaEn, boolean pagoPendiente) {

    public static String horarioClave(UUID agendaId, Instant inicio) {
        return agendaId + "|" + inicio.getEpochSecond();
    }
}
