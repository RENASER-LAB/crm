package com.renaser.crm.renaser_crm.shared.ports;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Lo que el bot hace con las agendas (spec 040, C7): pedir horarios libres, agendar y reagendar. Todo se resuelve contra la <b>marca del número</b>
 * ({@code cuentaId}): una agenda o cita de otra marca es como si no existiera. Lo implementa {@code citas}; lo consume {@code conversationclient}.
 */
public interface AgendasParaElBot {

    /** @param inicioLocal el mismo instante con la hora de la zona de la agenda, en ISO con su desfase */
    record Horario(Instant inicio, Instant fin, String inicioLocal) {
    }

    /** @param siguiente el inicio del último horario entregado si hay más después; el bot lo devuelve como {@code despues} */
    record Horarios(UUID agendaId, String nombre, String zona, List<Horario> items, Instant siguiente) {
    }

    /** @param textoConfirmacion el texto libre de la agenda con las variables resueltas, para enviarlo por chat */
    record CitaAgendada(UUID id, UUID agendaId, Instant inicio, Instant fin, String inicioLocal, String horaLocal, String responsable,
                        String enlaceVideollamada, String textoConfirmacion, String estado) {
    }

    /** Una cita ya existente de la persona (en {@code ya_tiene_cita}). */
    record CitaRef(UUID id, Instant inicio, String inicioLocal) {
    }

    /** Un rechazo de negocio con su estado y código estables; {@code existente} es la cita que ya tiene la persona en {@code ya_tiene_cita}. */
    class Rechazo extends RuntimeException {
        public final int estado;
        public final String codigo;
        public final CitaRef existente;

        public Rechazo(int estado, String codigo, CitaRef existente) {
            super(codigo);
            this.estado = estado;
            this.codigo = codigo;
            this.existente = existente;
        }
    }

    /** Vacío = la agenda no existe, no está activa o es de otra marca (404). */
    Optional<Horarios> horarios(UUID agendaId, UUID cuentaId, int limite, Instant despues);

    /** Los horarios de la agenda de una cita (el botón «Reagendar» solo trae la cita). Vacío si la cita no es de la marca del número. */
    Optional<Horarios> horariosDeCita(UUID citaId, UUID cuentaId, int limite, Instant despues);

    CitaAgendada agendar(UUID agendaId, UUID cuentaId, String interlocutor, String nombre, Instant inicio, String clave);

    CitaAgendada reagendar(UUID citaId, UUID cuentaId, String interlocutor, Instant inicio, String clave);
}
