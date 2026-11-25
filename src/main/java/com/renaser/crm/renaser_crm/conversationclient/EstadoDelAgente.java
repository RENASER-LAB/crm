package com.renaser.crm.renaser_crm.conversationclient;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * El estado del servicio de modelos y del agente en el bot, de solo lectura (spec 041, C-09, FR-70): {@code GET /health} del servicio y
 * {@code GET /v1/agente/mediciones} del bot. <b>Nunca falla</b>: si el servicio o el bot no contestan, lo dice ({@code listo: false}, {@code null})
 * y la consola sigue. Antes de devolver nada se quitan los campos que parezcan secretos (claves, tokens, sesiones, rutas de archivos).
 */
@Component
public class EstadoDelAgente {

    private static final int PROFUNDIDAD = 4;

    private final BandejaConversacion bot;
    private final ObjectMapper json;
    private final String baseUrl;
    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(2))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    public EstadoDelAgente(BandejaConversacion bot, ObjectMapper json, @Value("${renaser.agente.base-url:http://localhost:8000}") String baseUrl) {
        this.bot = bot;
        this.json = json;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl : baseUrl + "/";
    }

    public ObjectNode estado() {
        ObjectNode r = json.createObjectNode();
        JsonNode servicio = servicio();
        boolean listo = servicio != null && !(servicio.path("agente_chat").isObject() && servicio.path("agente_chat").path("listo").isBoolean()
                && !servicio.path("agente_chat").path("listo").asBoolean());
        r.put("listo", listo);
        if (servicio == null) r.putNull("servicio"); else r.set("servicio", servicio);
        JsonNode mediciones = mediciones();
        if (mediciones == null) r.putNull("bot"); else r.set("bot", mediciones);
        return r;
    }

    private JsonNode servicio() {
        try {
            var peticion = HttpRequest.newBuilder(URI.create(baseUrl + "health")).timeout(Duration.ofSeconds(3)).header("Accept", "application/json").GET().build();
            HttpResponse<byte[]> respuesta = http.send(peticion, HttpResponse.BodyHandlers.ofByteArray());
            if (respuesta.statusCode() / 100 != 2 || respuesta.body().length > 1024 * 1024) return null;
            JsonNode n = json.readTree(respuesta.body());
            return n.isObject() ? limpio(n, 0) : null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    private JsonNode mediciones() {
        try {
            var r = bot.medicionesDelAgente();
            return r != null && r.ok() && r.cuerpo() != null && r.cuerpo().isObject() ? limpio(r.cuerpo(), 0) : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Copia lo que no parece un secreto, hasta {@link #PROFUNDIDAD} niveles: sin claves, tokens, sesiones, cookies, rutas ni credenciales. */
    private JsonNode limpio(JsonNode n, int nivel) {
        if (n.isObject()) {
            ObjectNode r = json.createObjectNode();
            if (nivel >= PROFUNDIDAD) return r;
            n.properties().forEach(e -> {
                String k = e.getKey().toLowerCase(Locale.ROOT);
                if (k.contains("token") || k.contains("clave") || k.contains("secret") || k.contains("key") || k.contains("auth")
                        || k.contains("password") || k.contains("sesion") || k.contains("session") || k.contains("cookie") || k.contains("path")
                        || k.contains("ruta") || k.contains("credencial")) {
                    return;
                }
                r.set(e.getKey(), limpio(e.getValue(), nivel + 1));
            });
            return r;
        }
        if (n.isArray()) {
            var r = json.createArrayNode();
            if (nivel >= PROFUNDIDAD) return r;
            n.forEach(v -> r.add(limpio(v, nivel + 1)));
            return r;
        }
        return n;
    }
}
