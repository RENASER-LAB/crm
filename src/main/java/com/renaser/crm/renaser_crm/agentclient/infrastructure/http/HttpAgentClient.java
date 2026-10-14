package com.renaser.crm.renaser_crm.agentclient.infrastructure.http;

import java.time.Duration;
import java.util.Optional;
import java.util.function.Predicate;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.renaser.crm.renaser_crm.agentclient.application.RespuestaAsistente;
import com.renaser.crm.renaser_crm.agentclient.config.AgenteProperties;
import com.renaser.crm.renaser_crm.shared.ports.AsistenteEquipo;
import com.renaser.crm.renaser_crm.shared.ports.AgentClient;
import com.renaser.crm.renaser_crm.shared.ports.MensajeLibre;

/**
 * Cliente HTTP del Agent Service ({@code ${AGENT_BASE_URL}}).
 *
 * <p><b>Nunca lanza.</b> Timeout, conexión rechazada, 4xx/5xx, JSON inválido o una respuesta que no
 * cumple el contrato se traducen todos a {@code Optional.empty()}: quien llama sigue sin la IA.
 *
 * <p>Las ayudas de la consola ({@code /agent/conversacion/resumen}, {@code /agent/bot/redactar})
 * van por {@code consola}, con margen de lectura amplio: ahí espera una persona mirando un
 * «Resumiendo…». Los recordatorios de la agenda como texto libre ({@code /agent/redactar-mensaje})
 * van por {@code libres}, con un presupuesto corto: la agenda no espera.
 */
public class HttpAgentClient implements AgentClient {

    private static final Logger log = LoggerFactory.getLogger(HttpAgentClient.class);

    private final RestClient consola;
    /** {@code /agent/redactar-mensaje}: presupuesto propio y corto (~4 s). */
    private final RestClient libres;
    private final AgenteProperties propiedades;

    public HttpAgentClient(RestClient consola, RestClient libres, AgenteProperties propiedades) {
        this.consola = consola;
        this.libres = libres;
        this.propiedades = propiedades;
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

    /** Nunca lanza; todo fallo es vacío. No se loguea el contenido. */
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
