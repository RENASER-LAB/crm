package com.renaser.crm.renaser_crm.agentclient.infrastructure.http;

import java.io.InterruptedIOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.renaser.crm.renaser_crm.agentclient.config.AgenteProperties;
import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeProyecto;

/**
 * Cliente HTTP del Analista de Proyecto ({@code POST /agent/analisis-proyecto}, spec 028).
 *
 * <p><b>Nunca lanza.</b> Timeout, conexión rechazada, 4xx/5xx o una respuesta fuera del contrato se vuelven
 * {@link AnalistaDeProyecto.Resultado#noDisponible(String)} con el motivo del contrato ({@code timeout},
 * {@code error}, {@code salida_invalida}). No se loguea el contenido: lleva las cifras del negocio.
 *
 * <p>Su {@code RestClient} tiene un margen de lectura de minutos (esfuerzo alto del modelo): lo llama un trabajo en
 * segundo plano, no una persona esperando.
 */
public class HttpAnalistaDeProyecto implements AnalistaDeProyecto {

    private static final Logger log = LoggerFactory.getLogger(HttpAnalistaDeProyecto.class);

    private final RestClient cliente;
    private final AgenteProperties propiedades;

    public HttpAnalistaDeProyecto(RestClient cliente, AgenteProperties propiedades) {
        this.cliente = cliente;
        this.propiedades = propiedades;
    }

    /** Lo que contesta el agente (espejo de {@code AnalisisProyectoResult}). */
    record Respuesta(boolean disponible, String texto, List<String> cifrasCitadas, String proveedor, String modelo,
                     String esfuerzo, Integer tokensEntrada, Integer tokensSalida, BigDecimal costoUsd,
                     String motivo, List<PropuestaRespuesta> propuestas) {
    }

    record DatoRespuesta(String cifra, BigDecimal valor) {
    }

    /** Espejo de {@code PropuestaDeMejoraIA}. */
    record PropuestaRespuesta(String tipo, String cambio, DatoRespuesta dato, String cifraObjetivo,
                              String resultadoEsperado) {
    }

    @Override
    public Resultado analizar(Peticion peticion) {
        long inicio = System.nanoTime();
        try {
            Respuesta r = cliente.post()
                    .uri(propiedades.url("agent/analisis-proyecto"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(cuerpo(peticion))
                    .retrieve()
                    .body(Respuesta.class);
            long ms = Duration.ofNanos(System.nanoTime() - inicio).toMillis();
            if (r == null) {
                log.warn("agent.analisis.sin_cuerpo ms={}", ms);
                return Resultado.noDisponible("salida_invalida");
            }
            // El motivo y el proveedor se guardan como texto: un valor nuevo del contrato (FALSO, modelo_no_disponible) no rompe nada.
            String motivo = r.motivo() == null || r.motivo().isBlank() ? null : r.motivo();
            if (!r.disponible()) {
                log.warn("agent.analisis.no_disponible motivo={} ms={}", motivo, ms);
                return Resultado.noDisponible(motivo != null ? motivo : "error");
            }
            if (r.texto() == null || r.texto().isBlank()) {
                log.warn("agent.analisis.texto_vacio ms={}", ms);
                return Resultado.noDisponible("salida_invalida");
            }
            log.info("agent.analisis.ok proveedor={} modelo={} ms={}", r.proveedor(), r.modelo(), ms);
            List<PropuestaIA> propuestas = r.propuestas() == null ? List.of() : r.propuestas().stream()
                    .filter(java.util.Objects::nonNull)
                    .map(x -> new PropuestaIA(x.tipo(), x.cambio(), x.dato() == null ? null : x.dato().cifra(),
                            x.dato() == null ? null : x.dato().valor(), x.cifraObjetivo(), x.resultadoEsperado()))
                    .toList();
            return new Resultado(true, r.texto(), r.cifrasCitadas(), r.proveedor(), r.modelo(), r.esfuerzo(),
                    r.tokensEntrada(), r.tokensSalida(), r.costoUsd(), motivo, propuestas);
        } catch (RestClientException e) {
            boolean agotado = esTimeout(e);
            log.warn("agent.analisis.error tipo={} timeout={}", e.getClass().getSimpleName(), agotado);
            return Resultado.noDisponible(agotado ? "timeout" : "error");
        } catch (RuntimeException e) {
            log.warn("agent.analisis.error inesperado tipo={}", e.getClass().getSimpleName());
            return Resultado.noDisponible("error");
        }
    }

    private static Map<String, Object> cuerpo(Peticion p) {
        Map<String, Object> alcance = new LinkedHashMap<>();
        alcance.put("tipo", p.alcanceTipo());
        alcance.put("id", p.alcanceId());
        alcance.put("nombre", p.alcanceNombre());
        Map<String, Object> periodo = new LinkedHashMap<>();
        periodo.put("desde", p.desde().toString());
        periodo.put("hasta", p.hasta().toString());
        Map<String, Object> instrucciones = new LinkedHashMap<>();
        instrucciones.put("texto", p.instruccionesTexto());
        instrucciones.put("version", p.instruccionesVersion());
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("tareaId", p.tareaId());
        cuerpo.put("alcance", alcance);
        cuerpo.put("periodo", periodo);
        cuerpo.put("acceso", p.acceso());
        cuerpo.put("cifras", p.cifras());
        cuerpo.put("desglose", p.desglose().stream()
                .map(f -> Map.of("etiqueta", f.etiqueta(), "cifras", f.cifras())).toList());
        cuerpo.put("instrucciones", instrucciones);
        if (p.maxPropuestas() > 0) {
            cuerpo.put("maxPropuestas", p.maxPropuestas());
        }
        if (!p.resultadosPrevios().isEmpty()) {
            cuerpo.put("resultadosPrevios", p.resultadosPrevios().stream()
                    .map(x -> Map.of("tipo", x.tipo(), "cambio", x.cambio(), "veredicto", x.veredicto())).toList());
        }
        return cuerpo;
    }

    private static boolean esTimeout(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof InterruptedIOException) {
                return true;
            }
        }
        return false;
    }
}
