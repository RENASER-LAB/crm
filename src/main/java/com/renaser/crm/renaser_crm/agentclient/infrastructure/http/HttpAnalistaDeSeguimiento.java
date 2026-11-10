package com.renaser.crm.renaser_crm.agentclient.infrastructure.http;

import com.renaser.crm.renaser_crm.agentclient.config.AgenteProperties;
import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeSeguimiento;
import java.io.InterruptedIOException;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Cliente HTTP del Analista de Seguimiento ({@code POST /agent/seguimiento}, spec 031). <b>Nunca lanza</b>: un timeout, un
 * error de red o una respuesta fuera del contrato se vuelven {@code noDisponible} con su motivo. No se loguea el contenido:
 * lleva conversaciones de personas.
 */
public class HttpAnalistaDeSeguimiento implements AnalistaDeSeguimiento {

    private static final Logger log = LoggerFactory.getLogger(HttpAnalistaDeSeguimiento.class);

    private final RestClient cliente;
    private final AgenteProperties propiedades;

    public HttpAnalistaDeSeguimiento(RestClient cliente, AgenteProperties propiedades) {
        this.cliente = cliente;
        this.propiedades = propiedades;
    }

    record EtiquetaR(String etiqueta, String frase) {
    }

    record AjusteR(int puntos, String motivo, String frase) {
    }

    /** Espejo de {@code SeguimientoResult}. */
    record Respuesta(boolean disponible, List<EtiquetaR> etiquetas, AjusteR ajuste, String accion, String borrador,
                     UUID eventoOfrecidoId, String proveedor, String modelo, String esfuerzo, Integer tokensEntrada,
                     Integer tokensSalida, BigDecimal costoUsd, String motivo) {
    }

    @Override
    public Resultado leer(Peticion p) {
        try {
            Respuesta r = cliente.post().uri(propiedades.url("agent/seguimiento")).contentType(MediaType.APPLICATION_JSON)
                    .body(cuerpo(p)).retrieve().body(Respuesta.class);
            if (r == null) {
                return Resultado.noDisponible("salida_invalida");
            }
            if (!r.disponible()) {
                log.warn("agent.seguimiento.no_disponible motivo={}", r.motivo());
                return Resultado.noDisponible(r.motivo() == null || r.motivo().isBlank() ? "error" : r.motivo());
            }
            List<EtiquetaIA> etiquetas = r.etiquetas() == null ? List.of() : r.etiquetas().stream()
                    .filter(java.util.Objects::nonNull).map(e -> new EtiquetaIA(e.etiqueta(), e.frase())).toList();
            AjusteIA ajuste = r.ajuste() == null ? null : new AjusteIA(r.ajuste().puntos(), r.ajuste().motivo(), r.ajuste().frase());
            log.info("agent.seguimiento.ok proveedor={} modelo={}", r.proveedor(), r.modelo());
            return new Resultado(true, etiquetas, ajuste, r.accion(), r.borrador(), r.eventoOfrecidoId(), r.proveedor(),
                    r.modelo(), r.esfuerzo(), r.tokensEntrada(), r.tokensSalida(), r.costoUsd(), null);
        } catch (RestClientException e) {
            boolean agotado = esTimeout(e);
            log.warn("agent.seguimiento.error tipo={} timeout={}", e.getClass().getSimpleName(), agotado);
            return Resultado.noDisponible(agotado ? "timeout" : "error");
        } catch (RuntimeException e) {
            log.warn("agent.seguimiento.error inesperado tipo={}", e.getClass().getSimpleName());
            return Resultado.noDisponible("error");
        }
    }

    private static Map<String, Object> cuerpo(Peticion p) {
        Map<String, Object> marca = new LinkedHashMap<>();
        marca.put("id", p.marcaId());
        marca.put("nombre", p.marcaNombre());
        Map<String, Object> evento = new LinkedHashMap<>();
        evento.put("id", p.eventoId());
        evento.put("nombre", p.eventoNombre());
        evento.put("acceso", p.acceso());
        evento.put("precio", p.precio());
        evento.put("dia", p.dia());
        Map<String, Object> interesado = new LinkedHashMap<>();
        interesado.put("nombre", p.nombre());
        interesado.put("etapa", p.etapa());
        interesado.put("respuestaBot", p.respuestaBot());
        Map<String, Object> senales = new LinkedHashMap<>();
        senales.put("pagoPendiente", p.pagoPendiente());
        senales.put("asistioAntes", p.asistioAntes());
        senales.put("cuposQueQuedan", p.cuposQueQuedan());
        Map<String, Object> instrucciones = new LinkedHashMap<>();
        instrucciones.put("texto", p.instruccionesTexto());
        instrucciones.put("version", p.instruccionesVersion());
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("casoId", p.casoId());
        c.put("marca", marca);
        c.put("evento", evento);
        c.put("interesado", interesado);
        c.put("puntajeBase", p.puntajeBase());
        c.put("senales", senales);
        c.put("conversacion", p.conversacion().stream().map(m -> {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("direccion", m.direccion());
            x.put("texto", m.texto());
            return x;
        }).toList());
        c.put("ventanaAbierta", p.ventanaAbierta());
        c.put("otrosEventos", p.otrosEventos().stream().map(o -> {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("id", o.id());
            x.put("nombre", o.nombre());
            x.put("dia", o.dia());
            x.put("precio", o.precio());
            return x;
        }).toList());
        c.put("comentario", p.comentario());
        c.put("instrucciones", instrucciones);
        return c;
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
