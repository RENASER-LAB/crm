package com.renaser.crm.renaser_crm.agentclient.infrastructure.http;

import java.time.Duration;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.renaser.crm.renaser_crm.agentclient.application.RespuestaAgente;
import com.renaser.crm.renaser_crm.agentclient.config.AgenteProperties;
import com.renaser.crm.renaser_crm.shared.ports.AgentRequest;
import com.renaser.crm.renaser_crm.shared.ports.AgentResult;
import com.renaser.crm.renaser_crm.shared.ports.AgentClient;
import com.renaser.crm.renaser_crm.observabilidad.CanalMetricas;

/**
 * Cliente HTTP del Agent Service, contra {@code POST ${AGENT_BASE_URL}/agent/invoke}.
 *
 * <p><b>Nunca lanza.</b> Timeout, conexión rechazada, 5xx, JSON inválido o una respuesta que
 * no cumple el contrato se traducen todos a {@code Optional.empty()}, que significa «usa el
 * fallback». El sistema tiene que responder aunque LangGraph esté apagado.
 *
 * <p>El presupuesto de 5 s es total: se reparte entre conexión y lectura para que la suma no
 * pueda excederlo.
 */
public class HttpAgentClient implements AgentClient {

    private static final Logger log = LoggerFactory.getLogger(HttpAgentClient.class);

    private final RestClient restClient;
    private final AgenteProperties propiedades;
    private final CanalMetricas metricas;

    public HttpAgentClient(RestClient restClient, AgenteProperties propiedades, CanalMetricas metricas) {
        this.restClient = restClient;
        this.propiedades = propiedades;
        this.metricas = metricas;
    }

    @Override
    public Optional<AgentResult> invoke(AgentRequest request) {
        long inicio = System.nanoTime();
        log.info("agent.invoke.started threadId={}", request.threadId());
        try {
            AgentResult resultado = restClient.post()
                    .uri(propiedades.urlInvoke())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(AgentResult.class);

            metricas.agenteRespondio(Duration.ofNanos(System.nanoTime() - inicio));

            if (resultado == null || !RespuestaAgente.cumpleContrato(resultado)) {
                log.warn("agent.invoke.contrato_invalido threadId={}", request.threadId());
                return Optional.empty();
            }
            log.info("agent.invoke.ok threadId={} intencion={} handoff={} confianza={}",
                    request.threadId(), resultado.intencion(), resultado.handoff(), resultado.confianza());
            return Optional.of(resultado);

        } catch (ResourceAccessException e) {
            // Incluye el timeout de lectura y la conexión rechazada: el agente está caído.
            log.warn("agent.invoke.timeout threadId={} detalle={}", request.threadId(), e.getMessage());
            return Optional.empty();
        } catch (RestClientException e) {
            // 4xx, 5xx y JSON que no se puede mapear a AgentResult.
            log.warn("agent.invoke.error threadId={} tipo={} detalle={}",
                    request.threadId(), e.getClass().getSimpleName(), e.getMessage());
            return Optional.empty();
        }
    }
}
