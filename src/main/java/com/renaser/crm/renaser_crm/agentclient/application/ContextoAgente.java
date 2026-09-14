package com.renaser.crm.renaser_crm.agentclient.application;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

import com.renaser.crm.renaser_crm.shared.dto.AgentRequest;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContext;

/**
 * Arma el {@code AgentRequest} del contrato. <b>Spring precarga; el agente no consulta nada.</b>
 *
 * <p>Context engineering: va exactamente lo que enumera
 * {@code contracts/openapi-agent.yaml} —esta persona, este evento, sus días, su inscripción—
 * y nada más. Ni otras personas, ni historial global, ni el vault entero, ni el teléfono.
 * Mandar «todo por si acaso» es filtrar PII y empeorar la clasificación al mismo tiempo.
 */
public final class ContextoAgente {

    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");

    private ContextoAgente() {
    }

    /** {@code evento-<id>-asistente-<id>}, como fija el contrato. Estable entre mensajes. */
    public static String threadId(UUID eventoId, UUID asistenteId) {
        return "evento-%s-asistente-%s".formatted(eventoId, asistenteId);
    }

    public static AgentRequest construir(MessagingContext contexto, String mensaje) {
        List<AgentRequest.Dia> dias = contexto.dias().stream()
                .map(d -> new AgentRequest.Dia(
                        d.id().toString(),
                        d.fecha().toString(),
                        d.inicio().format(HORA),
                        d.fin().format(HORA)))
                .toList();

        AgentRequest.Inscripcion inscripcion = contexto.inscripcion() == null
                ? new AgentRequest.Inscripcion(null, List.of())
                : new AgentRequest.Inscripcion(
                        contexto.inscripcion().estado() == null ? null : contexto.inscripcion().estado().name(),
                        contexto.inscripcion().dias().stream().map(UUID::toString).toList());

        AgentRequest.Contexto payload = new AgentRequest.Contexto(
                // Sin teléfono: el agente no lo necesita y no debe verlo.
                new AgentRequest.Asistente(contexto.asistenteId().toString(), contexto.nombre()),
                new AgentRequest.Evento(
                        contexto.evento().id().toString(),
                        contexto.evento().slug(),
                        contexto.evento().nombre(),
                        contexto.evento().sede()),
                dias,
                inscripcion);

        return new AgentRequest(
                threadId(contexto.evento().id(), contexto.asistenteId()),
                mensaje,
                payload);
    }
}
