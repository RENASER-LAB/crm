package com.renaser.crm.renaser_crm.agentclient.infrastructure.http;

import com.renaser.crm.renaser_crm.agentclient.config.AgenteProperties;
import com.renaser.crm.renaser_crm.shared.ports.RedactorDelInforme;
import java.io.InterruptedIOException;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Cliente HTTP del redactor del informe ({@code POST /agent/coach/informe}, spec 043). <b>Nunca lanza</b>: un timeout, un rechazo o una respuesta
 * fuera del contrato son {@code noDisponible} con el motivo. Ni usa ni lee ninguna clave de pago: ese interruptor vive en el agent-service. No se
 * loguea el contenido (lleva las cifras del negocio).
 */
public class HttpRedactorDelInforme implements RedactorDelInforme {

    private static final Logger log = LoggerFactory.getLogger(HttpRedactorDelInforme.class);
    private final RestClient cliente;
    private final AgenteProperties propiedades;

    public HttpRedactorDelInforme(RestClient cliente, AgenteProperties propiedades) {
        this.cliente = cliente;
        this.propiedades = propiedades;
    }

    record DatoRespuesta(String cifra, BigDecimal valor) {
    }

    record CambioRespuesta(String tipo, String objetivo, String titulo, String antes, String despues, DatoRespuesta dato, String resultadoEsperado) {
    }

    record Respuesta(boolean disponible, String resumen, List<CambioRespuesta> cambios, String proveedor, String modelo, Integer tokensEntrada,
                     Integer tokensSalida, BigDecimal costoUsd, String motivo) {
    }

    @Override
    public Resultado redactar(Peticion p) {
        try {
            Respuesta r = cliente.post().uri(propiedades.url("agent/coach/informe")).contentType(MediaType.APPLICATION_JSON).body(cuerpo(p)).retrieve()
                    .body(Respuesta.class);
            if (r == null) return Resultado.noDisponible("salida_invalida");
            String motivo = r.motivo() == null || r.motivo().isBlank() ? null : r.motivo();
            if (!r.disponible()) return Resultado.noDisponible(motivo != null ? motivo : "error");
            List<CambioIA> cambios = r.cambios() == null ? List.of() : r.cambios().stream().filter(Objects::nonNull)
                    .map(c -> new CambioIA(c.tipo(), c.objetivo(), c.titulo(), c.antes(), c.despues(), c.dato() == null ? null : c.dato().cifra(),
                            c.dato() == null ? null : c.dato().valor(), c.resultadoEsperado())).toList();
            return new Resultado(true, r.resumen(), cambios, r.proveedor(), r.modelo(), r.tokensEntrada(), r.tokensSalida(), r.costoUsd(), motivo);
        } catch (RestClientException e) {
            log.warn("agent.coach_informe.error tipo={} timeout={}", e.getClass().getSimpleName(), esTimeout(e));
            return Resultado.noDisponible(esTimeout(e) ? "timeout" : "error");
        } catch (RuntimeException e) {
            log.warn("agent.coach_informe.error inesperado tipo={}", e.getClass().getSimpleName());
            return Resultado.noDisponible("error");
        }
    }

    private static Map<String, Object> cuerpo(Peticion p) {
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("informeId", p.informeId());
        cuerpo.put("marca", Map.of("id", p.marcaId(), "nombre", p.marcaNombre()));
        cuerpo.put("periodo", Map.of("desde", p.desde().toString(), "hasta", p.hasta().toString()));
        cuerpo.put("cifras", p.cifras());
        cuerpo.put("objeciones", p.objeciones());
        cuerpo.put("motivosDePase", p.motivosDePase());
        Map<String, Object> instrucciones = new LinkedHashMap<>();
        instrucciones.put("texto", p.instrucciones());
        instrucciones.put("version", p.instruccionesVersion());
        cuerpo.put("instrucciones", instrucciones);
        cuerpo.put("experimentos", p.experimentos().stream().map(e -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", e.id());
            m.put("flujo", e.flujo());
            m.put("paso", e.paso());
            m.put("varianteA", e.varianteA());
            m.put("varianteB", e.varianteB());
            m.put("veredicto", e.veredicto());
            return m;
        }).toList());
        cuerpo.put("resultadosPrevios", p.resultadosPrevios());
        cuerpo.put("maxCambios", p.maxCambios());
        return cuerpo;
    }

    private static boolean esTimeout(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) if (t instanceof InterruptedIOException) return true;
        return false;
    }
}
