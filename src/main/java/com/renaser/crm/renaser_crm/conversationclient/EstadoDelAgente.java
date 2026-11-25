package com.renaser.crm.renaser_crm.conversationclient;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * El estado del servicio de modelos y del agente en el bot, de solo lectura (spec 041, C-09, FR-70): {@code GET /health} del servicio y
 * {@code GET /v1/agente/mediciones} del bot. <b>Nunca falla</b>: si el servicio o el bot no contestan, lo dice ({@code listo: false}, {@code null})
 * y la consola sigue. Solo salen campos simples con nombre fijo: nada más del servicio o del bot llega a la consola.
 */
@Component
public class EstadoDelAgente {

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
        JsonNode chat = servicio == null ? json.createObjectNode() : servicio.path("agente_chat");
        boolean listo = servicio != null && !(chat.path("listo").isBoolean() && !chat.path("listo").asBoolean());
        r.put("listo", listo);
        // Solo valores simples y con nombre fijo: nada de lo que el servicio mande de más (claves, sesiones, rutas) llega a la consola.
        simple(r, "modo", chat.path("modo"));
        simple(r, "sesionChatgpt", chat.has("sesion_chatgpt") ? chat.path("sesion_chatgpt") : chat.path("sesion"));
        simple(r, "respaldoClave", chat.path("respaldo_clave"));
        JsonNode cola = chat.path("cola").isObject() ? chat.path("cola").path("largo") : chat.path("cola");
        simple(r, "cola", cola);
        JsonNode colaMax = chat.has("cola_max") ? chat.path("cola_max") : chat.path("cola").path("max");
        simple(r, "colaMax", colaMax);
        boolean saturado = chat.path("saturado").isBoolean() ? chat.path("saturado").asBoolean()
                : cola.isNumber() && colaMax.isNumber() && colaMax.asInt() > 0 && cola.asInt() >= colaMax.asInt();
        r.put("saturado", saturado);
        simple(r, "pausaLimiteHasta", chat.path("pausa_limite_hasta"));
        JsonNode m = mediciones();
        if (m == null) {
            r.putNull("mediciones");
        } else {
            ObjectNode o = r.putObject("mediciones");
            simple(o, "p50Ms", m.path("p50_ms"));
            simple(o, "p95Ms", m.path("p95_ms"));
            simple(o, "pctRespaldo", m.path("pct_respaldo"));
            simple(o, "pctSaturado", m.path("pct_saturado"));
        }
        return r;
    }

    private static void simple(ObjectNode r, String campo, JsonNode v) {
        if (v.isString() || v.isNumber() || v.isBoolean()) r.set(campo, v); else r.putNull(campo);
    }

    private JsonNode servicio() {
        try {
            var peticion = HttpRequest.newBuilder(URI.create(baseUrl + "health")).timeout(Duration.ofSeconds(3)).header("Accept", "application/json").GET().build();
            HttpResponse<byte[]> respuesta = http.send(peticion, HttpResponse.BodyHandlers.ofByteArray());
            if (respuesta.statusCode() / 100 != 2 || respuesta.body().length > 1024 * 1024) return null;
            JsonNode n = json.readTree(respuesta.body());
            return n.isObject() ? n : null;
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
            return r != null && r.ok() && r.cuerpo() != null && r.cuerpo().isObject() ? r.cuerpo() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }
}
