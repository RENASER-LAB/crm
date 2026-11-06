package com.renaser.crm.renaser_crm.landingclient;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * El generador de landings de verdad, por HTTP hacia su panel ({@code landing-service/panel}):
 * <ol>
 *   <li>{@code POST /api/crm/landings}: el pedido con los datos de la campaña (fechas, sede y precios fijos);
 *       responde el evento del panel y el trabajo;</li>
 *   <li>{@code GET /api/trabajos/{id}}: la etapa y si terminó;</li>
 *   <li>{@code POST /api/eventos/{evento}/crm/publicar}: compila para {@code /l/<código>/v<n>/} y lo sube como
 *       versión nueva de la landing del CRM.</li>
 * </ol>
 * Si no se puede conectar, {@link NoDisponible} con «El diseñador de landings no está encendido»: el borrador
 * falla al instante y la consola ofrece reintentar o subir una landing hecha afuera.
 */
public class GeneradorLandingsHttp implements GeneradorLandings {

    private static final Logger log = LoggerFactory.getLogger(GeneradorLandingsHttp.class);
    static final String APAGADO = "El diseñador de landings no está encendido. Puedes reintentarlo más tarde o subir "
            + "una landing hecha afuera.";

    /** Lo que ve la persona por cada etapa del generador (las de {@code panel/src/estado.ts}). */
    static final Map<String, String> TEXTO_ETAPA = Map.ofEntries(
            Map.entry("en_cola", "Esperando su turno"),
            Map.entry("validando", "Revisando los datos"),
            Map.entry("medios", "Revisando las fotos"),
            Map.entry("referencias", "Mirando las referencias"),
            Map.entry("disenando", "Diseñando las páginas"),
            Map.entry("revisando", "Revisando que todo funcione"),
            Map.entry("exportando", "Preparando la página"),
            Map.entry("listo", "Lista"),
            Map.entry("fallo", "Algo falló"),
            Map.entry("interrumpido", "Se interrumpió"));

    private final HttpClient http;
    private final ObjectMapper json;
    private final GeneradorLandingsPropiedades propiedades;

    public GeneradorLandingsHttp(HttpClient http, ObjectMapper json, GeneradorLandingsPropiedades propiedades) {
        this.http = http;
        this.json = json;
        this.propiedades = propiedades;
    }

    @Override
    public Trabajo crear(Pedido p) {
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("crm_variante_id", p.varianteId().toString());
        cuerpo.put("campana", p.evento());
        cuerpo.put("programa", p.programa());
        cuerpo.put("quien_dirige", p.quienDirige());
        cuerpo.put("quien_dirige_rol", p.quienDirigeRol());
        List<Map<String, Object>> sesiones = new ArrayList<>();
        for (Sesion s : p.sesiones()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("ciudad", s.ciudad() == null ? "" : s.ciudad());
            m.put("lugar", s.lugar() == null ? "" : s.lugar());
            m.put("direccion", s.direccion() == null ? "" : s.direccion());
            m.put("mapa_url", s.mapsUrl());
            m.put("fecha", s.fecha().toString());
            m.put("hora_inicio", hora(s.inicio()));
            m.put("hora_fin", hora(s.fin()));
            m.put("hora_registro", s.registro() == null ? null : hora(s.registro()));
            sesiones.add(m);
        }
        cuerpo.put("sesiones", sesiones);
        cuerpo.put("acceso", "PAGO".equals(p.acceso()) ? "pagado" : "gratuito");
        cuerpo.put("cupos", p.cupos());
        cuerpo.put("modalidad", p.modalidad());
        if ("PAGO".equals(p.acceso()) && p.precio() != null) {
            Map<String, Object> plan = new LinkedHashMap<>();
            plan.put("nombre", "Entrada");
            plan.put("precio", p.precio());
            plan.put("moneda", p.moneda() == null ? "PEN" : p.moneda());
            plan.put("link_pago", p.enlacePago());
            cuerpo.put("planes", List.of(plan));
        } else {
            cuerpo.put("planes", List.of());
        }
        JsonNode r = pedir("POST", "/api/crm/landings", cuerpo, propiedades.timeoutMs());
        return new Trabajo(texto(r, "trabajo_id"), texto(r, "evento"));
    }

    @Override
    public Avance avance(String trabajoId) {
        JsonNode r = pedir("GET", "/api/trabajos/" + URLEncoder.encode(trabajoId, StandardCharsets.UTF_8), null,
                propiedades.timeoutMs());
        String etapa = texto(r, "etapa");
        boolean terminado = r.path("terminado").asBoolean(false);
        boolean fallo = "fallo".equals(etapa) || "interrumpido".equals(etapa);
        String causa = fallo ? causa(r) : null;
        return new Avance(etapa, TEXTO_ETAPA.getOrDefault(etapa, "Preparando la página"), terminado || fallo, fallo,
                causa);
    }

    /**
     * El panel responde cuando ya compiló la landing y la subió al CRM: con el plazo de una consulta (10 s) se daba
     * por fallida una publicación que sí llegaba. Por eso su propio plazo ({@code publicarTimeoutMs}).
     */
    @Override
    public void publicar(Trabajo trabajo) {
        pedir("POST", "/api/eventos/" + URLEncoder.encode(trabajo.evento(), StandardCharsets.UTF_8) + "/crm/publicar",
                Map.of(), propiedades.publicarTimeoutMs());
    }

    @Override
    public long esperaEntreConsultasMs() {
        return propiedades.esperaMs();
    }

    // ------------------------------------------------------------------ interno

    private JsonNode pedir(String metodo, String ruta, Object cuerpo, int timeoutMs) {
        if (propiedades.url() == null) {
            throw new NoDisponible(APAGADO);
        }
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(propiedades.url() + ruta))
                .timeout(Duration.ofMillis(timeoutMs))
                .header("accept", "application/json");
        if (propiedades.usuario() != null && !propiedades.usuario().isBlank() && propiedades.clave() != null) {
            b.header("authorization", "Basic " + Base64.getEncoder().encodeToString(
                    (propiedades.usuario() + ":" + propiedades.clave()).getBytes(StandardCharsets.UTF_8)));
        }
        if (cuerpo == null) {
            b.GET();
        } else {
            b.header("content-type", "application/json")
                    .method(metodo, HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(cuerpo)));
        }
        HttpResponse<String> r;
        try {
            r = http.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (ConnectException | HttpConnectTimeoutException e) {
            log.warn("landings.no_disponible ruta={} motivo={}", ruta, e.toString());
            throw new NoDisponible(APAGADO);
        } catch (HttpTimeoutException e) {
            throw new NoDisponible("El diseñador de landings no respondió a tiempo. Puedes reintentarlo en unos minutos.");
        } catch (IOException e) {
            log.warn("landings.fallo_red ruta={} motivo={}", ruta, e.toString());
            throw new NoDisponible(APAGADO);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new NoDisponible("Se interrumpió la conversación con el diseñador de landings.");
        }
        JsonNode cuerpoRespuesta = leer(r.body());
        if (r.statusCode() >= 500) {
            throw new NoDisponible("El diseñador de landings tuvo un problema: " + mensaje(cuerpoRespuesta, r.statusCode()));
        }
        if (r.statusCode() >= 400) {
            throw new Rechazado(mensaje(cuerpoRespuesta, r.statusCode()));
        }
        return cuerpoRespuesta;
    }

    private JsonNode leer(String texto) {
        try {
            return texto == null || texto.isBlank() ? json.createObjectNode() : json.readTree(texto);
        } catch (RuntimeException e) {
            return json.createObjectNode().put("error", texto.length() > 300 ? texto.substring(0, 300) : texto);
        }
    }

    /** El {@code error} del panel (ya en llano) con sus {@code detalles}, si los trae. */
    private static String mensaje(JsonNode r, int status) {
        String error = r.path("error").asString("");
        List<String> detalles = new ArrayList<>();
        r.path("detalles").forEach(d -> detalles.add(d.asString("")));
        if (error.isBlank()) {
            error = "El diseñador de landings respondió " + status + ".";
        }
        return detalles.isEmpty() ? error : error + " " + String.join(" ", detalles);
    }

    private static String causa(JsonNode r) {
        JsonNode c = r.path("causa");
        if (c.isString() && !c.asString().isBlank()) {
            return c.asString();
        }
        String mensaje = r.path("mensaje").asString("");
        return mensaje.isBlank() ? "El diseñador de landings no pudo terminar la página." : mensaje;
    }

    private static String texto(JsonNode r, String campo) {
        String valor = r.path(campo).asString("");
        if (valor.isBlank()) {
            throw new Rechazado("El diseñador de landings respondió sin " + campo + ".");
        }
        return valor;
    }

    private static String hora(java.time.LocalTime h) {
        return h == null ? null : String.format("%02d:%02d", h.getHour(), h.getMinute());
    }
}
