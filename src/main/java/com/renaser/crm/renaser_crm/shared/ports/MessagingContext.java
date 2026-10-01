package com.renaser.crm.renaser_crm.shared.ports;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import com.renaser.crm.renaser_crm.shared.dto.Estado;

/**
 * <b>PROPUESTA P1</b> — el mínimo que P1 necesita de P2 para poder mandar un mensaje.
 *
 * <p>Deliberadamente pequeño: nada de historial, ni de otras personas, ni de PII que el canal
 * no use. Se mapea 1:1 contra {@code AgentRequest.contexto} del contrato del agente.
 */
public record MessagingContext(
        UUID asistenteId,
        String nombre,
        String telefonoE164,
        Evento evento,
        List<Dia> dias,
        Inscripcion inscripcion) {

    public record Evento(UUID id, String slug, String nombre, String sede) {
    }

    /**
     * @param lugar dónde es ese día, ya resuelto (el del día o, si no tiene, el del evento);
     *              {@code null} si quien arma el contexto no lo sabe
     */
    public record Dia(UUID id, LocalDate fecha, LocalTime inicio, LocalTime fin, Lugar lugar) {

        /** Sin lugar: la forma de antes de V18. */
        public Dia(UUID id, LocalDate fecha, LocalTime inicio, LocalTime fin) {
            this(id, fecha, inicio, fin, null);
        }
    }

    public record Inscripcion(Estado estado, List<UUID> dias) {
    }
}
