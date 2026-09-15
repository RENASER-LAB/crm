package com.renaser.crm.renaser_crm.shared.ports;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/**
 * Entrada de {@code POST /agent/invoke} (espejo de {@code contracts/openapi-agent.yaml}).
 * Spring precarga todo el contexto: <b>el agente no consulta la base</b>.
 */
public record AgentRequest(
        /** Serializa como {@code thread_id}: es el nombre que exige el Pydantic de P4. */
        @com.fasterxml.jackson.annotation.JsonProperty("thread_id") String threadId, String mensaje, Contexto contexto) {

    public record Contexto(AsistenteCtx asistente, EventoCtx evento, List<DiaCtx> dias,
                           InscripcionCtx inscripcion) {
        public Contexto {
            dias = dias == null ? List.of() : List.copyOf(dias);
        }
    }

    public record AsistenteCtx(UUID id, String nombre) {
    }

    public record EventoCtx(UUID id, String slug, String nombre, String sede) {
    }

    /**
     * {@code inicio} y {@code fin} viajan como {@code "HH:mm"}, no como {@code "HH:mm:ss"}:
     * es lo que fija el ejemplo de {@code contracts/openapi-agent.yaml} y lo que el agente
     * repite literalmente al responder un horario.
     */
    public record DiaCtx(UUID id, LocalDate fecha, 
            @com.fasterxml.jackson.annotation.JsonFormat(pattern = "HH:mm") LocalTime inicio,
            @com.fasterxml.jackson.annotation.JsonFormat(pattern = "HH:mm") LocalTime fin) {
    }

    public record InscripcionCtx(String estado, List<UUID> dias) {
        public InscripcionCtx {
            dias = dias == null ? List.of() : List.copyOf(dias);
        }
    }
}
