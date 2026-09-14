package com.renaser.crm.renaser_crm.agentclient.fake;

import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.renaser.crm.renaser_crm.shared.dto.AgentRequest;
import com.renaser.crm.renaser_crm.shared.dto.AgentResult;
import com.renaser.crm.renaser_crm.shared.dto.Intencion;
import com.renaser.crm.renaser_crm.shared.ports.AgentClient;

/**
 * Agente falso de la hora 0. Devuelve exactamente lo que fija
 * {@code docs/P4-agente-langgraph.md} para el primer día:
 *
 * <pre>
 *   {intencion: FUERA_DE_ALCANCE, respuesta: "", acciones: [], handoff: true, confianza: 1.0}
 * </pre>
 *
 * <p>Con esto P1 puede construir y probar todo el camino —contexto, invocación, handoff y
 * fallback— sin que el servicio Python exista todavía.
 */
public class FakeAgentClient implements AgentClient {

    private static final Logger log = LoggerFactory.getLogger(FakeAgentClient.class);

    @Override
    public Optional<AgentResult> invoke(AgentRequest request) {
        log.info("[FAKE AGENT] threadId={} -> FUERA_DE_ALCANCE handoff=true", request.threadId());
        return Optional.of(new AgentResult(Intencion.FUERA_DE_ALCANCE, "", List.of(), true, 1.0d));
    }
}
