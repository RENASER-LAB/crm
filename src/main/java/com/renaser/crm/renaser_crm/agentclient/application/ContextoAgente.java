package com.renaser.crm.renaser_crm.agentclient.application;

import java.util.List;
import java.util.UUID;

import com.renaser.crm.renaser_crm.shared.ports.AgentRequest;
import com.renaser.crm.renaser_crm.shared.ports.EventoInfoSource;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContext;

/**
 * Arma el {@code AgentRequest} del contrato. <b>Spring precarga; el agente no consulta nada.</b>
 *
 * <p>Context engineering: va exactamente lo que enumera {@code contracts/openapi-agent.yaml}
 * —esta persona, este evento, sus días, su inscripción— y nada más. Ni otras personas, ni
 * historial global, ni el vault entero, ni el teléfono.
 */
public final class ContextoAgente {

    private ContextoAgente() {
    }

    /** {@code evento-<id>-asistente-<id>}, como fija el contrato. Estable entre mensajes. */
    public static String threadId(UUID eventoId, UUID asistenteId) {
        return "evento-%s-asistente-%s".formatted(eventoId, asistenteId);
    }

    public static AgentRequest construir(MessagingContext contexto, String mensaje) {
        return construir(contexto, mensaje, null);
    }

    /**
     * @param info lo que el equipo cargó en el CRM sobre el evento; {@code null} si no hay nada, y
     *             entonces el agente cae a las notas del vault
     */
    public static AgentRequest construir(MessagingContext contexto, String mensaje,
                                         EventoInfoSource.InfoEvento info) {
        List<AgentRequest.DiaCtx> dias = contexto.dias() == null ? List.of()
                : contexto.dias().stream()
                        .map(d -> new AgentRequest.DiaCtx(d.id(), d.fecha(), d.inicio(), d.fin(),
                                d.lugar() == null ? null : d.lugar().sede(),
                                d.lugar() == null ? null : d.lugar().direccion(),
                                d.lugar() == null ? null : d.lugar().mapsUrl()))
                        .toList();

        AgentRequest.InscripcionCtx inscripcion = contexto.inscripcion() == null
                ? new AgentRequest.InscripcionCtx(null, List.of())
                : new AgentRequest.InscripcionCtx(
                        contexto.inscripcion().estado() == null
                                ? null : contexto.inscripcion().estado().name(),
                        contexto.inscripcion().dias());

        AgentRequest.Contexto payload = new AgentRequest.Contexto(
                // Sin teléfono: el agente no lo necesita y no debe verlo.
                new AgentRequest.AsistenteCtx(contexto.asistenteId(), contexto.nombre()),
                new AgentRequest.EventoCtx(
                        contexto.evento().id(),
                        contexto.evento().slug(),
                        contexto.evento().nombre(),
                        contexto.evento().sede(),
                        info == null ? null : info.direccion(),
                        info == null ? null : info.mapsUrl(),
                        info == null ? null : info.descripcion()),
                dias,
                inscripcion,
                info == null ? List.of() : info.notas().stream()
                        .map(n -> new AgentRequest.InfoCtx(n.tipo(), n.texto()))
                        .toList());

        return new AgentRequest(
                threadId(contexto.evento().id(), contexto.asistenteId()),
                mensaje,
                payload);
    }
}
