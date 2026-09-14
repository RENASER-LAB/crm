package com.renaser.crm.renaser_crm.shared.ports;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/**
 * Entrada de {@code POST /agent/invoke} (espejo de {@code contracts/openapi-agent.yaml}).
 * Spring precarga todo el contexto: <b>el agente no consulta la base</b>.
 */
public record AgentRequest(String threadId, String mensaje, Contexto contexto) {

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

    public record DiaCtx(UUID id, LocalDate fecha, LocalTime inicio, LocalTime fin) {
    }

    public record InscripcionCtx(String estado, List<UUID> dias) {
        public InscripcionCtx {
            dias = dias == null ? List.of() : List.copyOf(dias);
        }
    }
}
