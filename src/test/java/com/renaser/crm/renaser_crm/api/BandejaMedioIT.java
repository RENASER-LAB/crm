package com.renaser.crm.renaser_crm.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Spec 048, FR-004: {@code GET /api/bandeja/conversaciones/{id}/mensajes/{mensajeId}/medio} pasa al bot
 * {@code GET /v1/conversaciones/{id}/mensajes/{mensaje_id}/medio} con la credencial de la consola, con los mismos bytes y
 * las mismas cabeceras, y propaga 404, 413 y 503 con su cuerpo.
 */
class BandejaMedioIT extends PruebaDeIntegracion {

    static final UUID CUENTA = UUID.fromString("0199aabc-0000-7000-8000-0000000000e1");
    static final UUID CONSOLA = UUID.fromString("0199aabc-0000-7000-8000-0000000000e2");
    static final UUID CONV = UUID.fromString("0199aabc-0000-7000-8000-0000000000e4");
    static final UUID MENSAJE = UUID.fromString("0199aabc-0000-7000-8000-0000000000e5");
    static final String TOKEN = "credencial-ficticia-de-la-consola-medio";
    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4, 5, 0, (byte) 0xFF};

    record Fija(int status, String tipo, byte[] cuerpo, Map<String, String> cabeceras) { }

    record Recibida(String ruta, String autorizacion) { }

    static final List<Recibida> RECIBIDAS = new CopyOnWriteArrayList<>();
    static final Map<String, Fija> RESPUESTAS = new ConcurrentHashMap<>();
    static final HttpServer BOT = iniciar();

    static HttpServer iniciar() {
        try {
            HttpServer s = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            s.createContext("/", e -> {
                String ruta = e.getRequestURI().getPath();
                String auth = e.getRequestHeaders().getFirst("Authorization");
                Fija f;
                if (ruta.equals("/v1/consola")) {
                    f = new Fija(200, "application/json", ("{\"operador_id\":\"%s\",\"account_id\":\"%s\"}".formatted(CONSOLA, CUENTA))
                            .getBytes(StandardCharsets.UTF_8), Map.of());
                } else {
                    RECIBIDAS.add(new Recibida(ruta, auth));
                    f = RESPUESTAS.getOrDefault(e.getRequestMethod() + " " + ruta,
                            new Fija(404, "application/json", "{\"code\":\"medio_no_disponible\"}".getBytes(StandardCharsets.UTF_8), Map.of()));
                }
                e.getResponseHeaders().add("Content-Type", f.tipo());
                f.cabeceras().forEach((k, v) -> e.getResponseHeaders().add(k, v));
                e.sendResponseHeaders(f.status(), f.cuerpo().length);
                e.getResponseBody().write(f.cuerpo());
                e.close();
            });
            s.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
            s.start();
            return s;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void bandeja(DynamicPropertyRegistry r) {
        r.add("renaser.conversacion.envios.base-url", () -> "http://127.0.0.1:" + BOT.getAddress().getPort());
        r.add("renaser.conversacion.envios.token", () -> TOKEN);
    }

    @BeforeEach
    void limpiar() {
        RECIBIDAS.clear();
        RESPUESTAS.clear();
    }

    static String ruta(UUID conv, UUID mensaje) {
        return "/v1/conversaciones/" + conv + "/mensajes/" + mensaje + "/medio";
    }

    @Test
    @DisplayName("pasa los bytes tal cual con Content-Type, Content-Length y Content-Disposition, y la credencial de la consola")
    void proxyConBytes() throws Exception {
        RESPUESTAS.put("GET " + ruta(CONV, MENSAJE), new Fija(200, "image/png", PNG,
                Map.of("Content-Disposition", "inline; filename=\"foto.png\"")));

        var r = mvc.perform(get("/api/bandeja/conversaciones/" + CONV + "/mensajes/" + MENSAJE + "/medio"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/png"))
                .andExpect(header().string("Content-Length", String.valueOf(PNG.length)))
                .andExpect(header().string("Content-Disposition", "inline; filename=\"foto.png\""))
                .andReturn();

        assertThat(r.getResponse().getContentAsByteArray()).isEqualTo(PNG);
        assertThat(RECIBIDAS).singleElement().satisfies(x -> {
            assertThat(x.ruta()).isEqualTo(ruta(CONV, MENSAJE));
            assertThat(x.autorizacion()).isEqualTo("Bearer " + TOKEN);
        });
    }

    @Test
    @DisplayName("un 404 del bot (Meta ya no lo tiene) se propaga con su cuerpo")
    void propaga404() throws Exception {
        mvc.perform(get("/api/bandeja/conversaciones/" + CONV + "/mensajes/" + MENSAJE + "/medio"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("medio_no_disponible"));
    }

    @Test
    @DisplayName("un 413 y un 503 del bot se propagan con su código")
    void propaga413Y503() throws Exception {
        RESPUESTAS.put("GET " + ruta(CONV, MENSAJE), new Fija(413, "application/json",
                "{\"code\":\"medio_excedido\",\"message\":\"pasa el tope\"}".getBytes(StandardCharsets.UTF_8), Map.of()));
        mvc.perform(get("/api/bandeja/conversaciones/" + CONV + "/mensajes/" + MENSAJE + "/medio"))
                .andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.code").value("medio_excedido"));

        RESPUESTAS.put("GET " + ruta(CONV, MENSAJE), new Fija(503, "application/json",
                "{\"code\":\"canal_no_configurado\"}".getBytes(StandardCharsets.UTF_8), Map.of()));
        mvc.perform(get("/api/bandeja/conversaciones/" + CONV + "/mensajes/" + MENSAJE + "/medio"))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("canal_no_configurado"));
    }

    @Test
    @DisplayName("un id que no es UUID da 400 y no llega al bot")
    void uuidInvalido400() throws Exception {
        mvc.perform(get("/api/bandeja/conversaciones/no-es-uuid/mensajes/" + MENSAJE + "/medio"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("id_invalido"));
        mvc.perform(get("/api/bandeja/conversaciones/" + CONV + "/mensajes/../medio"))
                .andExpect(status().is4xxClientError());
        mvc.perform(get("/api/bandeja/conversaciones/" + CONV + "/mensajes/xyz/medio"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("id_invalido"));
        assertThat(RECIBIDAS).isEmpty();
    }

    @Test
    @DisplayName("siempre lleva nosniff, una CSP que lo encierra y no-store; un tipo permitido pasa con su tipo")
    void cabecerasDeSeguridad() throws Exception {
        RESPUESTAS.put("GET " + ruta(CONV, MENSAJE), new Fija(200, "image/png", PNG, Map.of()));

        mvc.perform(get("/api/bandeja/conversaciones/" + CONV + "/mensajes/" + MENSAJE + "/medio"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Security-Policy", "sandbox; default-src 'none'"))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(header().string("Content-Type", "image/png"));
    }

    @Test
    @DisplayName("un tipo con parámetros o en mayúsculas de la lista permitida pasa; los demás de la lista también")
    void tiposPermitidos() throws Exception {
        for (String tipo : List.of("image/jpeg", "image/webp", "image/gif", "video/mp4", "video/3gpp", "audio/ogg; codecs=opus",
                "audio/mpeg", "audio/mp4", "audio/aac", "audio/amr", "application/pdf", "IMAGE/PNG")) {
            RESPUESTAS.put("GET " + ruta(CONV, MENSAJE), new Fija(200, tipo, PNG, Map.of()));
            var r = mvc.perform(get("/api/bandeja/conversaciones/" + CONV + "/mensajes/" + MENSAJE + "/medio"))
                    .andExpect(status().isOk()).andReturn().getResponse();
            assertThat(r.getContentType()).isEqualToIgnoringCase(tipo);
            assertThat(r.getHeader("Content-Disposition")).isNull();
        }
    }

    @Test
    @DisplayName("text/html y image/svg+xml del bot salen como octet-stream y attachment, con el filename saneado")
    void tiposPeligrososSalenComoDescarga() throws Exception {
        byte[] html = "<script>alert(1)</script>".getBytes(StandardCharsets.UTF_8);
        for (String tipo : List.of("text/html", "image/svg+xml", "text/html; charset=utf-8", "application/javascript", "")) {
            RESPUESTAS.put("GET " + ruta(CONV, MENSAJE), new Fija(200, tipo.isEmpty() ? "x-raro" : tipo, html,
                    Map.of("Content-Disposition", "inline; filename=\"../../mal\\\"nombre<b>.html\"")));
            var r = mvc.perform(get("/api/bandeja/conversaciones/" + CONV + "/mensajes/" + MENSAJE + "/medio"))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Content-Type", "application/octet-stream"))
                    .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                    .andExpect(header().string("Content-Security-Policy", "sandbox; default-src 'none'"))
                    .andReturn().getResponse();
            String d = r.getHeader("Content-Disposition");
            assertThat(d).startsWith("attachment; filename=\"").endsWith("\"");
            assertThat(d).doesNotContain("..").doesNotContain("/").doesNotContain("<").doesNotContain("\\");
            assertThat(r.getContentAsByteArray()).isEqualTo(html);
        }
    }

    @Test
    @DisplayName("sin filename, un tipo peligroso sale como attachment a secas")
    void sinFilename() throws Exception {
        RESPUESTAS.put("GET " + ruta(CONV, MENSAJE), new Fija(200, "text/html", PNG, Map.of()));

        mvc.perform(get("/api/bandeja/conversaciones/" + CONV + "/mensajes/" + MENSAJE + "/medio"))
                .andExpect(header().string("Content-Type", "application/octet-stream"))
                .andExpect(header().string("Content-Disposition", "attachment"));
    }

    @Test
    @DisplayName("un error del bot con cuerpo HTML no se sirve como HTML; uno JSON sigue siendo JSON, con las cabeceras de seguridad")
    void erroresSeguros() throws Exception {
        RESPUESTAS.put("GET " + ruta(CONV, MENSAJE), new Fija(404, "text/html", "<h1>no</h1>".getBytes(StandardCharsets.UTF_8), Map.of()));
        mvc.perform(get("/api/bandeja/conversaciones/" + CONV + "/mensajes/" + MENSAJE + "/medio"))
                .andExpect(status().isNotFound()).andExpect(header().string("Content-Type", "application/octet-stream"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));

        RESPUESTAS.put("GET " + ruta(CONV, MENSAJE), new Fija(404, "application/json", "{\"code\":\"medio_no_disponible\"}".getBytes(StandardCharsets.UTF_8), Map.of()));
        mvc.perform(get("/api/bandeja/conversaciones/" + CONV + "/mensajes/" + MENSAJE + "/medio"))
                .andExpect(status().isNotFound()).andExpect(header().string("Content-Type", org.hamcrest.Matchers.startsWith("application/json")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Security-Policy", "sandbox; default-src 'none'"));
    }
}
