package com.renaser.crm.renaser_crm.shared.ports;

import java.util.Optional;

/**
 * Cliente del Agent Service (LangGraph, P4).
 *
 * <p>Implementa <b>P1</b> ({@code agentclient/}: {@code FakeAgentClient} en {@code dev}).
 * Consume <b>P1</b> {@code whatsapp/}. Timeout 5 s.
 *
 * <p>P2 no lo llama: solo valida y ejecuta las {@code acciones[]} que P1 le entrega como eventos
 * de dominio.
 *
 * @return {@code Optional.empty()} significa <b>usar el fallback</b> (agente caído, timeout o
 *         respuesta inválida). Nunca lanza.
 */
public interface AgentClient {

    Optional<AgentResult> invoke(AgentRequest request);
}
