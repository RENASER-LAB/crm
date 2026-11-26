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
    private final String token;

    /** {@code token}: el secreto compartido con el agent-service (AGENTE_TOKEN), que va en {@code X-Agente-Token}; vacío = no se manda y el agente cierra la ruta. */
    public HttpRedactorDelInforme(RestClient cliente, AgenteProperties propiedades, String token) {
        this.cliente = cliente;
        this.propiedades = propiedades;
        this.token = token == null ? "" : token;
    }

    /** Espejo de {@code CoachInformeResult.cambios[]} del agent-service: la cifra viaja plana ({@code datoCifra}, {@code datoValor}). */
    record CambioRespuesta(String tipo, String objetivo, String titulo, String antes, String despues, String datoCifra, BigDecimal datoValor,
                           String resultadoEsperado) {
    }

    record Respuesta(boolean disponible, String resumen, List<CambioRespuesta> cambios, String proveedor, String modelo, Integer tokensEntrada,
                     Integer tokensSalida, BigDecimal costoUsd, String motivo) {
    }

    /** Los tipos del agente ({@code INSTRUCCIONES}, {@code DOCUMENTO}, {@code ADOPTAR_GANADORA}) son los del CRM; cualquier otro pasa tal cual y se bloquea. */
    static String tipoDelCrm(String tipo) {
        if (tipo == null) return null;
        return switch (tipo.strip()) {
            case "INSTRUCCIONES" -> "INSTRUCCIONES_DEL_AGENTE";
            case "DOCUMENTO" -> "DOCUMENTO_DEL_CEREBRO";
            case "ADOPTAR_GANADORA" -> "VARIANTE_GANADORA";
            default -> tipo;
        };
    }

    @Override
    public Resultado redactar(Peticion p) {
        try {
            var llamada = cliente.post().uri(propiedades.url("agent/coach/informe")).contentType(MediaType.APPLICATION_JSON);
            if (!token.isBlank()) llamada = llamada.header("X-Agente-Token", token);
            Respuesta r = llamada.body(cuerpo(p)).retrieve().body(Respuesta.class);
            if (r == null) return Resultado.noDisponible("salida_invalida");
            String motivo = r.motivo() == null || r.motivo().isBlank() ? null : r.motivo();
            if (!r.disponible()) return Resultado.noDisponible(motivo != null ? motivo : "error");
            List<CambioIA> cambios = r.cambios() == null ? List.of() : r.cambios().stream().filter(Objects::nonNull)
                    .map(c -> new CambioIA(tipoDelCrm(c.tipo()), c.objetivo(), c.titulo(), c.antes(), c.despues(), c.datoCifra(), c.datoValor(),
                            c.resultadoEsperado())).toList();
            return new Resultado(true, r.resumen(), cambios, r.proveedor(), r.modelo(), r.tokensEntrada(), r.tokensSalida(), r.costoUsd(), motivo);
        } catch (RestClientException e) {
            log.warn("agent.coach_informe.error tipo={} timeout={}", e.getClass().getSimpleName(), esTimeout(e));
            return Resultado.noDisponible(esTimeout(e) ? "timeout" : "error");
        } catch (RuntimeException e) {
            log.warn("agent.coach_informe.error inesperado tipo={}", e.getClass().getSimpleName());
            return Resultado.noDisponible("error");
        }
    }

    /** Espejo de {@code CoachInformeRequest} (sin campos de más: el agente los rechaza). Solo lleva cifras, no teléfonos ni mensajes. */
    private static Map<String, Object> cuerpo(Peticion p) {
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("tareaId", p.informeId());
        cuerpo.put("marca", Map.of("id", p.marcaId(), "nombre", p.marcaNombre()));
        cuerpo.put("periodo", Map.of("desde", p.desde().toString(), "hasta", p.hasta().toString()));
        cuerpo.put("cifras", p.cifras());
        Map<String, Object> instrucciones = new LinkedHashMap<>();
        instrucciones.put("texto", p.instrucciones());
        instrucciones.put("version", Math.max(1, p.instruccionesVersion() == null ? 1 : p.instruccionesVersion()));
        cuerpo.put("instrucciones", instrucciones);
        cuerpo.put("documentos", p.documentos().stream().map(d -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", d.id());
            m.put("titulo", d.titulo());
            m.put("texto", d.texto());
            return m;
        }).toList());
        // Solo los experimentos con ganadora ya decidida por el CRM: el informe nada más propone adoptarla.
        cuerpo.put("experimentos", p.experimentos().stream().filter(e -> e.veredicto() != null && e.veredicto().startsWith("GANADORA_")).map(e -> {
            boolean gana0 = "GANADORA_A".equals(e.veredicto());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", e.id());
            m.put("ganadora", gana0 ? 0 : 1);
            m.put("textoGanador", gana0 ? e.varianteA() : e.varianteB());
            m.put("textoPerdedor", gana0 ? e.varianteB() : e.varianteA());
            return m;
        }).toList());
        return cuerpo;
    }

    private static boolean esTimeout(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) if (t instanceof InterruptedIOException) return true;
        return false;
    }
}
