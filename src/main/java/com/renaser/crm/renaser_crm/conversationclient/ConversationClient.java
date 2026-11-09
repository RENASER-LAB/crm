package com.renaser.crm.renaser_crm.conversationclient;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Cliente HTTP del servicio de conversación para envíos (T045): {@code POST /v1/envios} con
 * {@code Authorization: Bearer} ({@code channel:send}) e {@code Idempotency-Key} = {@code request_id}.
 *
 * <p>Nunca se llama con una transacción abierta (lo invoca {@code MensajeriaSalienteImpl} fuera de
 * ellas) y nunca reintenta por su cuenta: quien reintenta (la agenda) repite la misma solicitud.
 * La sombra viaja con la cabecera {@code X-Modo-Envio: SOMBRA}: el servicio la registra y no la
 * despacha. Sin credenciales en URL ni en logs.
 */
public class ConversationClient {
    /** Respuesta HTTP ya leída; {@code cuerpo} es null si no era JSON. */
    public record Respuesta(int status, JsonNode cuerpo) { }

    private final URI base;
    private final String token;
    private final Duration timeout;
    private final ObjectMapper json;
    private final Clock reloj;
    private final HttpClient http;
    private volatile Instant listoHasta = Instant.EPOCH;

    public ConversationClient(String baseUrl, String token, Duration timeout, boolean permitirHttpLocal, ObjectMapper json, Clock reloj) {
        URI uri = URI.create(baseUrl);
        boolean local = Set.of("localhost", "127.0.0.1", "::1", "[::1]").contains(uri.getHost());
        if (!"https".equals(uri.getScheme()) && !(permitirHttpLocal && local && "http".equals(uri.getScheme()))) {
            throw new IllegalArgumentException("El servicio de conversación requiere HTTPS; HTTP solo en loopback de pruebas");
        }
        if (uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null
                || !(uri.getPath() == null || uri.getPath().isEmpty() || uri.getPath().equals("/"))) {
            throw new IllegalArgumentException("Configure solo el origen del servicio de conversación");
        }
        if (token == null || token.isBlank() || timeout.isNegative() || timeout.isZero() || timeout.toSeconds() > 10) {
            throw new IllegalArgumentException("Credencial y timeout (≤10 s) del servicio de conversación requeridos");
        }
        this.base = URI.create(uri.getScheme() + "://" + uri.getRawAuthority());
        this.token = token; this.timeout = timeout; this.json = json; this.reloj = reloj;
        // HTTP/1.1 explícito: por defecto el cliente del JDK pide «Upgrade: h2c» en http:// y servidores
        // como uvicorn responden 400 a ese intento (lo destapó el ensayo de corte T050).
        this.http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(timeout)
                .followRedirects(HttpClient.Redirect.NEVER).build();
    }

    /** @throws IOException si no hubo respuesta (red, timeout): el resultado es desconocido. */
    public Respuesta enviar(JsonNode solicitud, UUID requestId, boolean sombra) throws IOException {
        return publicar("/v1/envios", solicitud, requestId, sombra);
    }

    /** {@code POST <ruta>} con la misma credencial y {@code Idempotency-Key}; lo usan {@code /v1/envios} y {@code /v1/interes}. */
    public Respuesta publicar(String ruta, JsonNode solicitud, UUID requestId, boolean sombra) throws IOException {
        var peticion = HttpRequest.newBuilder(base.resolve(ruta)).timeout(timeout)
                .header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", requestId.toString())
                .header("Content-Type", "application/json").header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(solicitud), StandardCharsets.UTF_8));
        if (sombra) peticion.header("X-Modo-Envio", "SOMBRA");
        try {
            HttpResponse<byte[]> r = http.send(peticion.build(), HttpResponse.BodyHandlers.ofByteArray());
            JsonNode cuerpo = null;
            if (r.body().length > 0 && r.body().length <= 1024 * 1024) {
                try { cuerpo = json.readTree(r.body()); } catch (RuntimeException ignorado) { /* fuera de contrato */ }
            }
            return new Respuesta(r.statusCode(), cuerpo);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrumpido", e);
        }
    }

    /** {@code GET /health/ready}; el resultado positivo se recuerda 30 s para no cargar cada envío. */
    public boolean listo() {
        if (reloj.instant().isBefore(listoHasta)) return true;
        try {
            var r = http.send(HttpRequest.newBuilder(base.resolve("/health/ready")).timeout(timeout).GET().build(),
                    HttpResponse.BodyHandlers.discarding());
            boolean ok = r.statusCode() == 200;
            if (ok) listoHasta = reloj.instant().plusSeconds(30);
            return ok;
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
