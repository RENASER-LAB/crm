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
        // /health.agente_chat.listo del servicio es texto: «sí», «sí (con la clave de API)» o «no: falta…».
        boolean listo = servicio != null && (chat.path("listo").isMissingNode() || afirmativo(chat.path("listo")));
        r.put("listo", listo);
        // Solo valores simples y con nombre fijo: nada de lo que el servicio mande de más (claves, sesiones, rutas) llega a la consola.
        simple(r, "modo", chat.path("modo"));
        // El servicio manda «sí»/«no» (texto); la consola espera verdadero/falso.
        r.put("sesionChatgpt", afirmativo(chat.has("sesion_chatgpt") ? chat.path("sesion_chatgpt") : chat.path("sesion")));
        r.put("respaldoClave", afirmativo(chat.path("respaldo_clave")));
        JsonNode cola = chat.path("cola").isObject() ? chat.path("cola").path("largo") : chat.path("cola");
        simple(r, "cola", cola);
        JsonNode colaMax = chat.has("cola_max") ? chat.path("cola_max") : chat.path("cola").path("max");
        simple(r, "colaMax", colaMax);
        boolean saturado = chat.path("saturado").isBoolean() ? chat.path("saturado").asBoolean()
                : cola.isNumber() && colaMax.isNumber() && colaMax.asInt() > 0 && cola.asInt() >= colaMax.asInt();
        r.put("saturado", saturado);
        // El servicio informa si está pausado y cuántos segundos faltan; la consola quiere el instante en que termina.
        if (chat.path("pausado_por_limite").asBoolean(false) && chat.path("pausa_limite_segundos").isNumber()) {
            r.put("pausaLimiteHasta", java.time.Instant.now().plusSeconds(chat.path("pausa_limite_segundos").asLong()).toString());
        } else {
            simple(r, "pausaLimiteHasta", chat.path("pausa_limite_hasta"));
        }
        ObjectNode m = mediciones();
        if (m == null) r.putNull("mediciones"); else r.set("mediciones", m);
        return r;
    }

    /** «sí», «sí (con la clave de API)», {@code true}: afirmativo. «no», «no: falta…», ausente: no. */
    private static boolean afirmativo(JsonNode v) {
        if (v.isBoolean()) return v.asBoolean();
        if (!v.isString()) return false;
        String t = v.asString().trim().toLowerCase(java.util.Locale.ROOT);
        return t.startsWith("sí") || t.startsWith("si") || t.equals("true") || t.equals("activa") || t.equals("configurado");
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

    /**
     * Las mediciones del bot son por número ({@code account_id} obligatorio): se piden las de cada número con el agente encendido y se
     * juntan: porcentajes ponderados por turnos, y el peor p50 y p95. Sin números con agente o sin turnos, {@code null}.
     */
    private ObjectNode mediciones() {
        try {
            var lista = bot.numeros();
            if (lista == null || !lista.ok() || !lista.cuerpo().path("items").isArray()) return null;
            long turnos = 0;
            double respaldo = 0, saturado = 0;
            long p50 = 0, p95 = 0;
            boolean alguna = false;
            for (JsonNode n : lista.cuerpo().path("items")) {
                if (!n.path("agente_ia").asBoolean(false) || !n.path("id").isString()) continue;
                var r = bot.medicionesDelAgente(java.util.UUID.fromString(n.path("id").asString()));
                if (r == null || !r.ok() || r.cuerpo() == null || !r.cuerpo().isObject()) continue;
                JsonNode m = r.cuerpo();
                long t = m.path("turns").asLong(0);
                alguna = true;
                turnos += t;
                respaldo += m.path("fallback_pct").asDouble(0) * t;
                saturado += m.path("saturated_pct").asDouble(0) * t;
                p50 = Math.max(p50, m.path("p50_ms").asLong(0));
                p95 = Math.max(p95, m.path("p95_ms").asLong(0));
            }
            if (!alguna) return null;
            ObjectNode o = json.createObjectNode();
            o.put("p50Ms", p50);
            o.put("p95Ms", p95);
            o.put("pctRespaldo", turnos == 0 ? 0 : Math.round(respaldo / turnos * 10) / 10.0);
            o.put("pctSaturado", turnos == 0 ? 0 : Math.round(saturado / turnos * 10) / 10.0);
            return o;
        } catch (RuntimeException e) {
            return null;
        }
    }
}
