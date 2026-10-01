package com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.renaser.crm.renaser_crm.whatsapp.plantillas.PlantillasMeta;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * {@link PlantillasMeta} sobre Graph API: {@code POST} y {@code GET /<WABA_ID>/message_templates}.
 *
 * <p>Usa el mismo {@link RestClient} que el envío (token por interceptor, timeouts de
 * {@link MetaProperties}). El token necesita el permiso {@code whatsapp_business_management}; con
 * solo {@code whatsapp_business_messaging} se envía pero no se crean plantillas.
 *
 * <p><b>Sin reintentos al crear.</b> Un POST que se cortó a medias pudo haber creado la plantilla;
 * repetirlo choca con el nombre. Mejor que la persona lo vuelva a intentar viendo el estado.
 */
public class GraphPlantillasMeta implements PlantillasMeta {

    private static final Logger log = LoggerFactory.getLogger(GraphPlantillasMeta.class);
    private static final String CAMPOS = "id,name,language,status,category,rejected_reason,components";
    private static final int MAX_PAGINAS = 20;

    private final RestClient restClient;
    private final MetaProperties propiedades;
    private final ObjectMapper json;

    public GraphPlantillasMeta(RestClient restClient, MetaProperties propiedades, ObjectMapper json) {
        this.restClient = restClient;
        this.propiedades = propiedades;
        this.json = json;
    }

    @Override
    public Creada crear(Solicitud s) {
        exigirWaba();
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("name", s.nombre());
        cuerpo.put("language", s.idioma());
        cuerpo.put("category", s.categoria());
        cuerpo.put("components", componentes(s));
        try {
            Respuesta r = restClient.post()
                    .uri(URI.create(propiedades.urlPlantillas()))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(cuerpo)
                    .retrieve()
                    .body(Respuesta.class);
            if (r == null || r.id() == null) {
                throw new MetaNoDisponibleException("Meta respondió sin el id de la plantilla", null);
            }
            log.info("plantillas.meta.creada nombre={} estado={}", s.nombre(), r.status());
            return new Creada(r.id(), r.status() == null ? "PENDING" : r.status());
        } catch (RestClientResponseException e) {
            throw traducir(e, "crear");
        } catch (RestClientException e) {
            throw new MetaNoDisponibleException("Meta no respondió al crear la plantilla. No sabemos si llegó: "
                    + "sincroniza antes de volver a intentarlo", e);
        }
    }

    @Override
    public List<Remota> listar() {
        exigirWaba();
        List<Remota> todas = new ArrayList<>();
        String url = propiedades.urlPlantillas() + "?fields=" + CAMPOS + "&limit=100";
        try {
            for (int pagina = 0; url != null && pagina < MAX_PAGINAS; pagina++) {
                // URI.create: `paging.next` ya viene codificada; como plantilla de URI se rompe.
                Lista respuesta = restClient.get().uri(URI.create(url)).retrieve().body(Lista.class);
                if (respuesta == null || respuesta.data() == null) {
                    break;
                }
                respuesta.data().stream().filter(p -> p != null && p.name() != null).map(GraphPlantillasMeta::remota)
                        .forEach(todas::add);
                url = respuesta.paging() == null ? null : respuesta.paging().next();
            }
        } catch (RestClientResponseException e) {
            throw traducir(e, "listar");
        } catch (RestClientException e) {
            throw new MetaNoDisponibleException("Meta no respondió al leer las plantillas", e);
        }
        return todas;
    }

    // ------------------------------------------------------------------ forma de Meta

    static List<Map<String, Object>> componentes(Solicitud s) {
        List<Map<String, Object>> componentes = new ArrayList<>();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", "BODY");
        body.put("text", s.cuerpo());
        if (s.ejemplos() != null && !s.ejemplos().isEmpty()) {
            body.put("example", Map.of("body_text", List.of(s.ejemplos())));
        }
        componentes.add(body);
        if (s.botones() != null && !s.botones().isEmpty()) {
            componentes.add(Map.of("type", "BUTTONS", "buttons", s.botones().stream()
                    .map(b -> Map.of("type", "QUICK_REPLY", "text", b))
                    .toList()));
        }
        return componentes;
    }

    private static Remota remota(Plantilla p) {
        String cuerpo = null;
        String cabecera = null;
        List<String> botones = new ArrayList<>();
        if (p.components() != null) {
            for (Componente c : p.components()) {
                if (c == null || c.type() == null) {
                    continue;
                }
                switch (c.type().toUpperCase()) {
                    case "BODY" -> cuerpo = c.text();
                    case "HEADER" -> cabecera = c.format() == null ? null : c.format().toUpperCase();
                    case "BUTTONS" -> {
                        if (c.buttons() != null) {
                            c.buttons().stream().filter(b -> b != null && b.text() != null)
                                    .forEach(b -> botones.add(b.text()));
                        }
                    }
                    default -> {
                    }
                }
            }
        }
        return new Remota(p.id(), p.name(), p.language(), p.category(), p.status(), p.rejectedReason(), cuerpo,
                List.copyOf(botones), cabecera);
    }

    /**
     * 4xx al crear: Meta no la acepta (nombre repetido o en borrado, formato…) → la consola enseña su
     * mensaje. 401/403 o error de permisos: es la credencial, no la plantilla. 5xx: Meta caída.
     */
    private RuntimeException traducir(RestClientResponseException e, String operacion) {
        int status = e.getStatusCode().value();
        String mensaje = mensajeDeMeta(e.getResponseBodyAsString());
        log.warn("plantillas.meta.error operacion={} status={} detalle={}", operacion, status, mensaje);
        if (status == 401 || status == 403 || mensaje.contains("(#200)") || mensaje.contains("(#10)")) {
            return new MetaNoDisponibleException("Meta no aceptó la credencial del CRM para gestionar plantillas: "
                    + "el token necesita el permiso whatsapp_business_management sobre la cuenta "
                    + "(WHATSAPP_BUSINESS_ACCOUNT_ID). Detalle: " + mensaje, e);
        }
        if (status >= 500 || "listar".equals(operacion)) {
            return new MetaNoDisponibleException("Meta respondió con un error (" + status + "): " + mensaje, e);
        }
        return new PlantillaRechazadaPorMetaException("Meta no aceptó la plantilla: " + mensaje);
    }

    /** {@code error.error_user_msg} si viene (es el legible); si no, {@code error.message}. */
    private String mensajeDeMeta(String cuerpo) {
        if (cuerpo == null || cuerpo.isBlank()) {
            return "sin detalle";
        }
        try {
            JsonNode error = json.readTree(cuerpo).path("error");
            String usuario = error.path("error_user_msg").asString("");
            String titulo = error.path("error_user_title").asString("");
            String tecnico = error.path("message").asString("");
            if (!usuario.isBlank()) {
                return titulo.isBlank() ? usuario : titulo + ": " + usuario;
            }
            return tecnico.isBlank() ? "sin detalle" : tecnico;
        } catch (JacksonException ex) {
            return "sin detalle";
        }
    }

    private void exigirWaba() {
        if (propiedades.businessAccountId() == null || propiedades.businessAccountId().isBlank()) {
            throw new MetaNoDisponibleException("Falta WHATSAPP_BUSINESS_ACCOUNT_ID: sin la cuenta de WhatsApp "
                    + "Business no se pueden crear ni leer plantillas", null);
        }
    }

    // ------------------------------------------------------------------ DTO

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Respuesta(String id, String status, String category) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Lista(List<Plantilla> data, MetaPlantillasRespuesta.Paging paging) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Plantilla(String id, String name, String language, String status, String category,
                     @JsonProperty("rejected_reason") String rejectedReason, List<Componente> components) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Componente(String type, String format, String text, List<Boton> buttons) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Boton(String type, String text) {
    }
}
