package com.renaser.crm.renaser_crm.agentclient.infrastructure.http;

import java.time.Duration;
import java.util.Optional;
import java.util.function.Predicate;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.renaser.crm.renaser_crm.agentclient.application.RespuestaAgente;
import com.renaser.crm.renaser_crm.agentclient.application.RespuestaAsistente;
import com.renaser.crm.renaser_crm.agentclient.config.AgenteProperties;
import com.renaser.crm.renaser_crm.shared.ports.AgentRequest;
import com.renaser.crm.renaser_crm.shared.ports.AgentResult;
import com.renaser.crm.renaser_crm.shared.ports.AsistenteEquipo;
import com.renaser.crm.renaser_crm.shared.ports.AgentClient;
import com.renaser.crm.renaser_crm.shared.ports.MensajeLibre;
import com.renaser.crm.renaser_crm.shared.ports.RespuestaConContexto;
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
 *
 * <p>Las ayudas de la consola ({@code /agent/conversacion/resumen}, {@code /agent/bot/redactar})
 * van por {@code consola}, otro {@link RestClient} con más margen de lectura: ahí espera una
 * persona mirando un «Resumiendo…», no el canal de WhatsApp.
 */
public class HttpAgentClient implements AgentClient {

    private static final Logger log = LoggerFactory.getLogger(HttpAgentClient.class);

    private final RestClient restClient;
    private final RestClient consola;
    /** {@code /agent/redactar-mensaje}: presupuesto propio y corto (~4 s). */
    private final RestClient libres;
    private final AgenteProperties propiedades;
    private final CanalMetricas metricas;

    public HttpAgentClient(RestClient restClient, AgenteProperties propiedades, CanalMetricas metricas) {
        this(restClient, restClient, propiedades, metricas);
    }

    public HttpAgentClient(RestClient restClient, RestClient consola, AgenteProperties propiedades,
                           CanalMetricas metricas) {
        this(restClient, consola, restClient, propiedades, metricas);
    }

    public HttpAgentClient(RestClient restClient, RestClient consola, RestClient libres,
                           AgenteProperties propiedades, CanalMetricas metricas) {
        this.restClient = restClient;
        this.consola = consola;
        this.libres = libres;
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

    @Override
    public Optional<AsistenteEquipo.ResumenConversacion> resumirConversacion(AsistenteEquipo.PeticionResumen peticion) {
        return consola("agent/conversacion/resumen", peticion, AsistenteEquipo.ResumenConversacion.class,
                RespuestaAsistente::cumpleContrato);
    }

    @Override
    public Optional<AsistenteEquipo.RespuestaRedactada> redactarRespuestaBot(AsistenteEquipo.PeticionRedaccion peticion) {
        return consola("agent/bot/redactar", peticion, AsistenteEquipo.RespuestaRedactada.class,
                RespuestaAsistente::cumpleContrato);
    }

    @Override
    public Optional<AsistenteEquipo.FlujosRedactados> redactarFlujos(AsistenteEquipo.PeticionFlujos peticion) {
        return consola("agent/bot/flujos", peticion, AsistenteEquipo.FlujosRedactados.class,
                RespuestaAsistente::cumpleContrato);
    }

    /**
     * Por el cliente de WhatsApp (5 s), no el de la consola: una persona espera la respuesta en su
     * chat. Nunca lanza; no se loguea el contenido.
     */
    @Override
    public Optional<RespuestaConContexto.Resultado> responderConContexto(RespuestaConContexto.Peticion peticion) {
        long inicio = System.nanoTime();
        try {
            RespuestaConContexto.Resultado resultado = restClient.post()
                    .uri(propiedades.url("agent/responder-con-contexto"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(peticion)
                    .retrieve()
                    .body(RespuestaConContexto.Resultado.class);
            long ms = Duration.ofNanos(System.nanoTime() - inicio).toMillis();
            if (resultado == null || (!resultado.handoff() && !resultado.enviable())) {
                log.warn("agent.con_contexto.contrato_invalido ms={}", ms);
                return Optional.empty();
            }
            log.info("agent.con_contexto.ok handoff={} ms={}", resultado.handoff(), ms);
            return Optional.of(resultado);
        } catch (RestClientException e) {
            log.warn("agent.con_contexto.error tipo={} detalle={}", e.getClass().getSimpleName(), e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Un recordatorio o una encuesta como texto libre. Nunca lanza; no se loguea el contenido (lleva
     * el nombre de la persona). Lo que no cumple el contrato es vacío: quien llama usa su respaldo.
     */
    @Override
    public Optional<MensajeLibre.Resultado> redactarMensaje(MensajeLibre.Peticion peticion) {
        long inicio = System.nanoTime();
        try {
            MensajeLibre.Resultado resultado = libres.post()
                    .uri(propiedades.url("agent/redactar-mensaje"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(peticion)
                    .retrieve()
                    .body(MensajeLibre.Resultado.class);
            long ms = Duration.ofNanos(System.nanoTime() - inicio).toMillis();
            if (resultado == null || !resultado.enviable(peticion)) {
                log.warn("agent.mensaje_libre.no_enviable tipo={} motivo={} ms={}", peticion.tipo(),
                        resultado == null ? null : resultado.motivo(), ms);
                return Optional.empty();
            }
            log.info("agent.mensaje_libre.ok tipo={} ms={}", peticion.tipo(), ms);
            return Optional.of(resultado);
        } catch (RestClientException e) {
            log.warn("agent.mensaje_libre.error excepcion={} detalle={}", e.getClass().getSimpleName(), e.getMessage());
            return Optional.empty();
        }
    }

    /** Misma regla que {@link #invoke}: nunca lanza; todo fallo es vacío. No se loguea el contenido. */
    private <T> Optional<T> consola(String ruta, Object peticion, Class<T> tipo, Predicate<T> cumple) {
        long inicio = System.nanoTime();
        try {
            T resultado = consola.post()
                    .uri(propiedades.url(ruta))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(peticion)
                    .retrieve()
                    .body(tipo);
            long ms = Duration.ofNanos(System.nanoTime() - inicio).toMillis();
            if (resultado == null || !cumple.test(resultado)) {
                log.warn("agent.consola.contrato_invalido ruta={} ms={}", ruta, ms);
                return Optional.empty();
            }
            log.info("agent.consola.ok ruta={} ms={}", ruta, ms);
            return Optional.of(resultado);
        } catch (RestClientException e) {
            // Timeout, conexión rechazada, 422 (entrada bloqueada), 503 (sin modelo), JSON inválido.
            log.warn("agent.consola.error ruta={} tipo={} detalle={}", ruta, e.getClass().getSimpleName(),
                    e.getMessage());
            return Optional.empty();
        }
    }
}
