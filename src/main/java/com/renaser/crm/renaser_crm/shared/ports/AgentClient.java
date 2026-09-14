package com.renaser.crm.renaser_crm.shared.ports;

import java.util.Optional;

import com.renaser.crm.renaser_crm.shared.dto.AgentRequest;
import com.renaser.crm.renaser_crm.shared.dto.AgentResult;

/**
 * Cliente del Agent Service. Implementa P1 · consume P1 {@code whatsapp}/{@code agentclient}.
 *
 * <p>Contrato §2.4: {@code Optional<AgentResult> invoke(AgentRequest)} — <b>{@code empty}
 * significa «usa el fallback»</b>. Timeout, conexión rechazada, 5xx, JSON inválido o respuesta
 * que no cumple el contrato se traducen todos a {@code empty}: quien llama nunca ve una
 * excepción del transporte.
 */
public interface AgentClient {

    Optional<AgentResult> invoke(AgentRequest request);
}
