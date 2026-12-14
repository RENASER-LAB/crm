package com.renaser.crm.renaser_crm.agentclient.infrastructure.http;

import java.io.InterruptedIOException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.renaser.crm.renaser_crm.agentclient.config.AgenteProperties;
import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeContenido;

/**
 * Cliente HTTP del analista de contenido ({@code POST /agent/analisis-contenido}, spec 050). <b>Nunca lanza</b>: un timeout, un
 * rechazo o una respuesta fuera del contrato son {@code noDisponible} con el motivo. No se loguea el contenido: lleva textos de
 * publicaciones, cifras y las imágenes. No manda ni lee ninguna clave de pago: ese interruptor vive en el agent-service, y un
 * resultado de proveedor {@code CLAVE_API} se rechaza aquí también.
 */
public class HttpAnalistaDeContenido implements AnalistaDeContenido {

    private static final Logger log = LoggerFactory.getLogger(HttpAnalistaDeContenido.class);

    private final RestClient cliente;
    private final AgenteProperties propiedades;
    private final String token;

    /** {@code token}: el secreto compartido con el agent-service ({@code X-Agente-Token}); vacío = no se manda. */
    public HttpAnalistaDeContenido(RestClient cliente, AgenteProperties propiedades, String token) {
        this.cliente = cliente;
        this.propiedades = propiedades;
        this.token = token == null ? "" : token;
    }

    record PuntoRespuesta(String texto, List<String> refs) {
    }

    /** Espejo de la respuesta del contrato. */
    record Respuesta(boolean disponible, String motivo, List<PuntoRespuesta> mejores, List<PuntoRespuesta> peores,
                     List<PuntoRespuesta> acciones, List<String> suposiciones, Integer imagenesVistas, String proveedor,
                     String modelo, String esfuerzo, Integer tokensEntrada, Integer tokensSalida) {
    }

    @Override
    public Resultado analizar(Peticion peticion) {
        long inicio = System.nanoTime();
        try {
            var llamada = cliente.post().uri(propiedades.url("agent/analisis-contenido")).contentType(MediaType.APPLICATION_JSON);
            if (!token.isBlank()) llamada = llamada.header("X-Agente-Token", token);
            Respuesta r = llamada.body(cuerpo(peticion)).retrieve().body(Respuesta.class);
            long ms = Duration.ofNanos(System.nanoTime() - inicio).toMillis();
            if (r == null) {
                log.warn("agent.analisis_contenido.sin_cuerpo ms={}", ms);
                return Resultado.noDisponible("salida_invalida");
            }
            String motivo = r.motivo() == null || r.motivo().isBlank() ? null : r.motivo();
            if (!r.disponible()) {
                log.warn("agent.analisis_contenido.no_disponible motivo={} ms={}", motivo, ms);
                return Resultado.noDisponible(motivo != null ? motivo : "error");
            }
            if ("CLAVE_API".equals(r.proveedor())) {
                // El contrato dice que nunca: si llega, no se usa lo que escribió.
                log.warn("agent.analisis_contenido.proveedor_no_permitido ms={}", ms);
                return Resultado.noDisponible("sin_sesion");
            }
            log.info("agent.analisis_contenido.ok proveedor={} modelo={} ms={}", r.proveedor(), r.modelo(), ms);
            return new Resultado(true, motivo, puntos(r.mejores()), puntos(r.peores()), puntos(r.acciones()),
                    r.suposiciones() == null ? List.of() : r.suposiciones().stream().filter(Objects::nonNull).toList(),
                    r.imagenesVistas() == null ? 0 : r.imagenesVistas(), r.proveedor(), r.modelo(), r.esfuerzo(),
                    r.tokensEntrada(), r.tokensSalida());
        } catch (RestClientException e) {
            boolean agotado = esTimeout(e);
            log.warn("agent.analisis_contenido.error tipo={} timeout={}", e.getClass().getSimpleName(), agotado);
            return Resultado.noDisponible(agotado ? "timeout" : "error");
        } catch (RuntimeException e) {
            log.warn("agent.analisis_contenido.error inesperado tipo={}", e.getClass().getSimpleName());
            return Resultado.noDisponible("error");
        }
    }

    private static List<Punto> puntos(List<PuntoRespuesta> lista) {
        return lista == null ? List.of() : lista.stream().filter(Objects::nonNull).map(p -> new Punto(p.texto(), p.refs())).toList();
    }

    /** Lo que se manda, tal como el contrato: una cifra nula no va, y la imagen nula va nula. */
    static Map<String, Object> cuerpo(Peticion p) {
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("explicacionId", p.explicacionId());
        cuerpo.put("red", p.red());
        cuerpo.put("formato", p.formato());
        cuerpo.put("cuenta", p.cuenta());
        cuerpo.put("desde", p.desde().toString());
        cuerpo.put("hasta", p.hasta().toString());
        cuerpo.put("medianas", p.medianas());
        cuerpo.put("publicaciones", p.publicaciones().stream().map(x -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("ref", x.ref());
            m.put("grupo", x.grupo());
            m.put("fecha", x.fecha().toString());
            m.put("texto", x.texto());
            m.put("cifras", x.cifras());
            m.put("imagen", x.imagen() == null ? null : Map.of("tipo", x.imagen().tipo(), "base64", x.imagen().base64()));
            return m;
        }).toList());
        return cuerpo;
    }

    private static boolean esTimeout(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof InterruptedIOException) return true;
        }
        return false;
    }
}
