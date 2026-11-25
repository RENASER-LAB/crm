package com.renaser.crm.renaser_crm.agente.aplicacion;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Los hechos que el CRM ya tiene de una persona en una marca (asistencia, cita, pagos, entrada de un evento). Solo lee: se arma por SQL desde
 * las tablas de otros módulos, que no se importan. Lo implementa {@code infraestructura.HechosDeLaPersonaJdbc}.
 */
public interface HechosDeLaPersona {

    /** Asistió a un evento de la marca (estado ASISTIO o RESPONDIO). */
    boolean asistio(UUID marcaId, String telefono);

    /** Tiene una cita AGENDADA que aún no terminó en una agenda de la marca. */
    boolean tieneCita(UUID marcaId, String telefono, Instant ahora);

    /** Tiene una orden PAGADA en un evento de la marca. */
    boolean pagoValidado(UUID marcaId, String telefono);

    /** Tiene una inscripción vigente (no cancelada ni de baja) en ese evento de la marca, o en cualquiera de la marca si {@code eventoId} es nulo. */
    boolean inscrita(UUID marcaId, String telefono, UUID eventoId);

    boolean eventoEsDeLaMarca(UUID eventoId, UUID marcaId);

    /** Cuándo se creó su cita AGENDADA más reciente en una agenda de la marca ligada a ese evento; vacío si no tiene. */
    Optional<Instant> citaAgendadaEn(UUID marcaId, UUID eventoId, String telefono);

    /** Las campañas activas del evento; vacío si no hay ninguna. */
    Optional<EntradaDelEvento> entrada(UUID eventoId, String telefono);

    /** @param cupos los que quedan; nulo si no hay límite */
    record EntradaDelEvento(boolean gratis, BigDecimal monto, Integer cupos, boolean yaOfrecida) {
    }
}
