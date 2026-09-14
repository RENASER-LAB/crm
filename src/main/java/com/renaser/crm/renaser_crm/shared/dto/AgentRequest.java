package com.renaser.crm.renaser_crm.shared.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Espejo de {@code AgentRequest} en {@code contracts/openapi-agent.yaml}.
 *
 * <p>Spring precarga el contexto; <b>el agente no consulta la base</b>. Solo va lo que el
 * contrato enumera: esta persona, este evento, sus días, su inscripción. Nada de historial
 * global, otras personas ni el vault entero.
 */
public record AgentRequest(
        @JsonProperty("thread_id") String threadId,
        String mensaje,
        Contexto contexto) {

    public record Contexto(
            Asistente asistente,
            Evento evento,
            List<Dia> dias,
            Inscripcion inscripcion) {
    }

    public record Asistente(String id, String nombre) {
    }

    public record Evento(String id, String slug, String nombre, String sede) {
    }

    /** {@code fecha} en ISO-8601; {@code inicio}/{@code fin} como {@code "HH:mm"}. */
    public record Dia(String id, String fecha, String inicio, String fin) {
    }

    public record Inscripcion(String estado, List<String> dias) {
    }
}
