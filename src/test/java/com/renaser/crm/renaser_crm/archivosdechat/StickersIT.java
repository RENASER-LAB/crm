package com.renaser.crm.renaser_crm.archivosdechat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Spec 055: los stickers del equipo y cómo se mandan, contra un bot falso en loopback. */
class StickersIT extends PruebaDeIntegracion {

    static final UUID CUENTA = UUID.fromString("0199aabc-0000-7000-8000-0000000000f1");
    static final UUID CONSOLA = UUID.fromString("0199aabc-0000-7000-8000-0000000000f2");
    static final UUID CHAT = UUID.fromString("0199aabc-0000-7000-8000-0000000000f4");
    static final UUID OTRO_CHAT = UUID.fromString("0199aabc-0000-7000-8000-0000000000f5");
    static final UUID MENSAJE = UUID.fromString("0199aabc-0000-7000-8000-0000000000f6");
    static final byte[] CORAZON = StickerWebpTest.deVerdad("fijo");
    static final byte[] LATE = StickerWebpTest.deVerdad("animado");
    static final String PERMISO = "{\"permitido\":true,\"motivo\":null,\"clases\":[\"image\",\"sticker\"]}";

    record Recibida(String ruta, String cuerpo) { }

    record Fija(int status, byte[] cuerpo, String clase) {
        Fija(int status, String cuerpo) {
            this(status, cuerpo.getBytes(StandardCharsets.UTF_8), null);
        }
    }

    static final List<Recibida> RECIBIDAS = new CopyOnWriteArrayList<>();
    static final Map<String, Fija> RESPUESTAS = new ConcurrentHashMap<>();
    static final HttpServer BOT = iniciar();

    @Autowired ObjectMapper json;
    @Autowired Stickers stickers;

    static HttpServer iniciar() {
        try {
            HttpServer s = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            s.createContext("/", e -> {
                String ruta = e.getRequestMethod() + " " + e.getRequestURI().getPath();
                Fija f;
                if (ruta.equals("GET /v1/consola")) {
                    f = new Fija(200, "{\"operador_id\":\"%s\",\"account_id\":\"%s\"}".formatted(CONSOLA, CUENTA));
                } else {
                    RECIBIDAS.add(new Recibida(ruta, new String(e.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
                    f = RESPUESTAS.getOrDefault(ruta, ruta.endsWith("/archivos") ? new Fija(200, PERMISO)
                            : ruta.endsWith("/mensajes") && ruta.startsWith("POST") ? new Fija(202, "{\"envio_id\":\"x\",\"execution\":\"PENDIENTE\"}")
                            : new Fija(404, "{\"code\":\"medio_no_disponible\"}"));
                }
                e.getResponseHeaders().add("Content-Type", f.clase() == null ? "application/json" : "image/webp");
                if (f.clase() != null && !f.clase().isEmpty()) e.getResponseHeaders().add("X-Medio-Clase", f.clase());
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
        r.add("renaser.conversacion.envios.token", () -> "credencial-ficticia-de-stickers");
    }

    @BeforeEach
    void limpiar() {
        RECIBIDAS.clear();
        RESPUESTAS.clear();
    }

    // ------------------------------------------------------------------ apoyo

    private ResultActions crear(byte[] bytes) throws Exception {
        return mvc.perform(post("/api/bandeja/stickers").contentType("image/webp").content(bytes));
    }

    private UUID guardado(byte[] bytes) throws Exception {
        return UUID.fromString(leido(crear(bytes).andExpect(status().isOk())).path("id").asString());
    }

    private JsonNode leido(ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }

    private List<String> coleccion() throws Exception {
        List<String> ids = new ArrayList<>();
        leido(mvc.perform(get("/api/bandeja/stickers")).andExpect(status().isOk())).path("items").forEach(s -> ids.add(s.path("id").asString()));
        return ids;
    }

    private ResultActions poner(UUID chat, UUID archivo, UUID sticker) throws Exception {
        Map<String, Object> pedido = new LinkedHashMap<>(Map.of("archivo_id", archivo, "clase", "sticker", "tipo", "image/webp", "nombre", "sticker.webp", "bytes", 1));
        if (sticker != null) pedido.put("sticker_id", sticker);
        return mvc.perform(post("/api/bandeja/conversaciones/" + chat + "/archivos").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(pedido)));
    }

    private ResultActions mandar(UUID chat, UUID archivo, String clave) throws Exception {
        return mvc.perform(post("/api/bandeja/conversaciones/" + chat + "/mensajes").header("Idempotency-Key", clave).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("request_id", "r", "content", Map.of("type", "archivo", "archivo_id", archivo, "caption", "no va")))));
    }

    private ResultActions guardarDelChat(UUID chat, UUID mensaje, boolean delEquipo) throws Exception {
        return mvc.perform(post("/api/bandeja/conversaciones/" + chat + "/mensajes/" + mensaje + "/sticker" + (delEquipo ? "?archivo=true" : "")));
    }

    private static String medio(UUID chat, UUID mensaje) {
        return "GET /v1/conversaciones/" + chat + "/mensajes/" + mensaje + "/medio";
    }

    private static Path enDisco(UUID sticker) {
        return Path.of("target/campanas-test/campanas/stickers/" + sticker);
    }

    private long enElChat() {
        return jdbc.sql("select count(*) from crm.chat_archivo").query(Long.class).single();
    }

    // ------------------------------------------------------------------ mandar

    @Test
    @DisplayName("mandar uno no lo sube otra vez: queda listo, sale como sticker sin pie ni nombre, y WhatsApp lo baja con el enlace firmado")
    void recorrido() throws Exception {
        UUID sticker = guardado(CORAZON);
        UUID archivo = Uuid7.nuevo();
        poner(CHAT, archivo, sticker).andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("LISTO"));
        mandar(CHAT, archivo, "k").andExpect(status().isAccepted());
        JsonNode c = json.readTree(RECIBIDAS.getLast().cuerpo()).path("content");
        assertThat(c.path("kind").asString()).isEqualTo("sticker");
        assertThat(c.propertyNames()).containsExactlyInAnyOrder("type", "kind", "link", "archivo_id");
        URI u = URI.create(c.path("link").asString());
        mvc.perform(get(URI.create(u.getRawPath() + "?" + u.getRawQuery()))).andExpect(status().isOk()).andExpect(header().string("Content-Type", "image/webp"))
                .andExpect(content().bytes(CORAZON));

        RESPUESTAS.put("GET /v1/conversaciones/" + CHAT + "/mensajes", new Fija(200, "{\"items\":[{\"content\":" + c + "}]}"));
        mvc.perform(get("/api/bandeja/conversaciones/" + CHAT + "/mensajes")).andExpect(jsonPath("$.items[0].content.kind").value("sticker"))
                // La consola anterior enseña el nombre: ahí debe leerse «Sticker».
                .andExpect(jsonPath("$.items[0].content.archivo.nombre").value("Sticker"))
                .andExpect(jsonPath("$.items[0].content.link").doesNotExist()).andExpect(jsonPath("$.items[0].content.archivo.ancho").value(512));
        mvc.perform(get("/api/bandeja/conversaciones/" + CHAT + "/mensajes/" + archivo + "/medio?archivo=true")).andExpect(content().bytes(CORAZON));
    }

    @Test
    @DisplayName("repetir el mismo pedido, también a la vez, deja una sola copia; con ese id no se pide otro sticker ni otro chat")
    void elMismoPedido() throws Exception {
        UUID uno = guardado(CORAZON);
        UUID otro = guardado(LATE);
        UUID archivo = Uuid7.nuevo();
        try (var hilos = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Integer>> todos = new ArrayList<>();
            for (int i = 0; i < 8; i++) todos.add(hilos.submit(() -> poner(CHAT, archivo, uno).andReturn().getResponse().getStatus()));
            for (var f : todos) assertThat(f.get()).isEqualTo(200);
        }
        assertThat(enElChat()).isEqualTo(1);
        poner(CHAT, archivo, otro).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("archivo_distinto"));
        poner(OTRO_CHAT, archivo, uno).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("archivo_distinto"));
        mandar(OTRO_CHAT, archivo, "k").andExpect(status().isNotFound());
        mandar(CHAT, archivo, "k").andExpect(status().isAccepted());
    }

    @Test
    @DisplayName("quitarlo de la colección no cambia lo mandado, y el que alguien ya había tocado sale igual")
    void quitarUnoEnCola() throws Exception {
        UUID sticker = guardado(CORAZON);
        UUID mandado = Uuid7.nuevo();
        poner(CHAT, mandado, sticker).andExpect(status().isOk());
        mvc.perform(delete("/api/bandeja/stickers/" + sticker)).andExpect(status().isNoContent());
        mandar(CHAT, mandado, "a").andExpect(status().isAccepted());
        UUID enCola = Uuid7.nuevo();
        poner(CHAT, enCola, sticker).andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("LISTO"));

        stickers.limpiar(reloj.instant().plus(Duration.ofHours(25)));
        assertThat(enDisco(sticker)).doesNotExist();
        mvc.perform(get("/api/bandeja/conversaciones/" + CHAT + "/mensajes/" + mandado + "/medio?archivo=true")).andExpect(content().bytes(CORAZON));
        poner(CHAT, Uuid7.nuevo(), sticker).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("sticker_no_encontrado"));
        // Repetir el pedido de uno que ya estaba en el chat no necesita la colección.
        poner(CHAT, enCola, sticker).andExpect(status().isOk());
    }

    @Test
    @DisplayName("con el bot anterior, la ventana cerrada, una baja o en redes se dice antes y no queda nada anotado")
    void cuandoNoSePuede() throws Exception {
        UUID sticker = guardado(CORAZON);
        String permiso = "GET /v1/conversaciones/" + CHAT + "/archivos";
        for (var caso : Map.of("{\"permitido\":true,\"motivo\":null}", "bot_sin_stickers", "{\"permitido\":false,\"motivo\":\"ventana_cerrada\"}", "ventana_cerrada",
                "{\"permitido\":false,\"motivo\":\"baja_vigente\"}", "baja_vigente", "{\"permitido\":false,\"motivo\":\"solo_whatsapp\"}", "solo_whatsapp").entrySet()) {
            RESPUESTAS.put(permiso, new Fija(200, caso.getKey()));
            poner(CHAT, Uuid7.nuevo(), sticker).andExpect(status().is4xxClientError()).andExpect(jsonPath("$.code").value(caso.getValue()));
        }
        assertThat(enElChat()).isZero();
        poner(OTRO_CHAT, Uuid7.nuevo(), null).andExpect(status().is(422)).andExpect(jsonPath("$.code").value("sticker_no_encontrado"));
        poner(OTRO_CHAT, UUID.randomUUID(), sticker).andExpect(status().is(422));

        // El bot volvió a la versión anterior justo antes de mandar: no lo da por mandado y se puede repetir.
        UUID archivo = Uuid7.nuevo();
        poner(OTRO_CHAT, archivo, sticker).andExpect(status().isOk());
        RESPUESTAS.put("POST /v1/conversaciones/" + OTRO_CHAT + "/mensajes", new Fija(422, "{\"code\":\"peticion_invalida\",\"message\":\"x\"}"));
        mandar(OTRO_CHAT, archivo, "k").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("bot_sin_stickers"));
        RESPUESTAS.clear();
        mandar(OTRO_CHAT, archivo, "k2").andExpect(status().isAccepted());
    }

    // ------------------------------------------------------------------ la colección

    @Test
    @DisplayName("el último guardado va primero; la imagen se sirve segura y el navegador la guarda")
    void coleccionEnOrden() throws Exception {
        UUID uno = guardado(CORAZON);
        Thread.sleep(5);
        UUID dos = guardado(LATE);
        mvc.perform(get("/api/bandeja/stickers")).andExpect(jsonPath("$.items[0].id").value(dos.toString())).andExpect(jsonPath("$.items[0].animado").value(true))
                .andExpect(jsonPath("$.items[1].id").value(uno.toString())).andExpect(jsonPath("$.items[1].animado").value(false)).andExpect(jsonPath("$.tope").value(200));
        mvc.perform(get("/api/bandeja/stickers/" + uno + "/medio")).andExpect(status().isOk()).andExpect(content().bytes(CORAZON))
                .andExpect(header().string("Content-Type", "image/webp")).andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Security-Policy", "sandbox; default-src 'none'"))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.allOf(org.hamcrest.Matchers.containsString("private"),
                        org.hamcrest.Matchers.containsString("immutable"))));
        mvc.perform(get("/api/bandeja/stickers/" + UUID.randomUUID() + "/medio")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("dos personas guardando el mismo a la vez: queda uno solo, y sin bytes sueltos")
    void elMismoALaVez() throws Exception {
        var ids = new HashSet<UUID>();
        try (var hilos = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<UUID>> todos = new ArrayList<>();
            for (int i = 0; i < 8; i++) todos.add(hilos.submit(() -> guardado(CORAZON)));
            for (var f : todos) ids.add(f.get());
        }
        assertThat(ids).hasSize(1);
        assertThat(coleccion()).containsExactly(ids.iterator().next().toString());
    }

    @Test
    @DisplayName("quitar se puede deshacer y vuelve a su sitio; guardarlo de nuevo lo pone primero; al día se borra del todo")
    void quitarYDeshacer() throws Exception {
        UUID uno = guardado(CORAZON);
        Thread.sleep(5);
        UUID dos = guardado(LATE);
        for (int i = 0; i < 2; i++) mvc.perform(delete("/api/bandeja/stickers/" + uno)).andExpect(status().isNoContent());
        assertThat(coleccion()).containsExactly(dos.toString());
        mvc.perform(post("/api/bandeja/stickers/" + uno + "/recuperar")).andExpect(status().isNoContent());
        assertThat(coleccion()).containsExactly(dos.toString(), uno.toString());

        mvc.perform(delete("/api/bandeja/stickers/" + uno)).andExpect(status().isNoContent());
        Thread.sleep(5);
        assertThat(guardado(CORAZON)).isEqualTo(uno);
        assertThat(coleccion()).containsExactly(uno.toString(), dos.toString());

        mvc.perform(delete("/api/bandeja/stickers/" + uno)).andExpect(status().isNoContent());
        stickers.limpiar(reloj.instant().plus(Duration.ofHours(23)));
        assertThat(enDisco(uno)).exists();
        stickers.limpiar(reloj.instant().plus(Duration.ofHours(25)));
        assertThat(enDisco(uno)).doesNotExist();
        assertThat(enDisco(dos)).exists();
        mvc.perform(post("/api/bandeja/stickers/" + uno + "/recuperar")).andExpect(status().isNotFound());
        assertThat(guardado(CORAZON)).isNotEqualTo(uno);
    }

    @Test
    @DisplayName("lo que WhatsApp no aceptaría no entra, y con 200 se dice que hay que quitar alguno")
    void loQueNoEntra() throws Exception {
        crear(java.util.Arrays.copyOf(CORAZON, CORAZON.length - 9)).andExpect(status().is(422)).andExpect(jsonPath("$.code").value("contenido_distinto"));
        crear(ArchivosDePrueba.png(512, 512, 8, 6)).andExpect(status().is(422)).andExpect(jsonPath("$.code").value("contenido_distinto"));
        crear(ArchivosDePrueba.webp(300, 300, 50)).andExpect(status().is(422)).andExpect(jsonPath("$.code").value("sticker_medidas"));
        crear(ArchivosDePrueba.webp(512, 512, 110 * 1024)).andExpect(status().is(422)).andExpect(jsonPath("$.code").value("sticker_pesado"));
        crear(new byte[3 * 1024 * 1024]).andExpect(status().is(422)).andExpect(jsonPath("$.code").value("sticker_pesado"));
        assertThat(coleccion()).isEmpty();

        UUID primero = guardado(CORAZON);
        for (int i = 1; i < Stickers.TOPE; i++) guardado(ArchivosDePrueba.webp(512, 512, 50 + 2 * i));
        crear(LATE).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("stickers_llenos"));
        // Uno que ya está sigue contestando cuál es.
        assertThat(guardado(CORAZON)).isEqualTo(primero);
    }

    @Test
    @DisplayName("con sitio para dos, ocho guardando a la vez dejan 200; deshacer tampoco lo pasa")
    void elTopeConPedidosALaVez() throws Exception {
        UUID quitado = guardado(CORAZON);
        mvc.perform(delete("/api/bandeja/stickers/" + quitado)).andExpect(status().isNoContent());
        for (int i = 2; i < Stickers.TOPE; i++) guardado(ArchivosDePrueba.webp(512, 512, 50 + 2 * i));
        int antes = enDisco(quitado).getParent().toFile().list().length;
        try (var hilos = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Integer>> todos = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                byte[] otro = ArchivosDePrueba.webp(512, 512, 1000 + 2 * i);
                todos.add(hilos.submit(() -> crear(otro).andReturn().getResponse().getStatus()));
            }
            List<Integer> estados = new ArrayList<>();
            for (var f : todos) estados.add(f.get());
            assertThat(estados).containsOnly(200, 409);
        }
        assertThat(coleccion()).hasSize(Stickers.TOPE);
        assertThat(enDisco(quitado).getParent().toFile().list()).as("lo que no entró no deja bytes sueltos").hasSize(antes + 2);
        mvc.perform(post("/api/bandeja/stickers/" + quitado + "/recuperar")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("stickers_llenos"));
        // Repetir «Deshacer» sobre uno que sigue ahí no es un error.
        mvc.perform(post("/api/bandeja/stickers/" + coleccion().getFirst() + "/recuperar")).andExpect(status().isNoContent());
    }

    // ------------------------------------------------------------------ guardar uno del chat

    @Test
    @DisplayName("uno con bytes de más tras lo que declara se guarda sin ellos; cortado, no")
    void recibidoConBytesDeMas() throws Exception {
        RESPUESTAS.put(medio(CHAT, MENSAJE), new Fija(200, java.util.Arrays.copyOf(CORAZON, CORAZON.length + 7), "sticker"));
        UUID id = UUID.fromString(leido(guardarDelChat(CHAT, MENSAJE, false).andExpect(status().isOk()).andExpect(jsonPath("$.bytes").value(CORAZON.length))).path("id").asString());
        mvc.perform(get("/api/bandeja/stickers/" + id + "/medio")).andExpect(content().bytes(CORAZON));
        assertThat(guardado(CORAZON)).isEqualTo(id);

        RESPUESTAS.put(medio(CHAT, MENSAJE), new Fija(200, java.util.Arrays.copyOf(CORAZON, CORAZON.length - 7), "sticker"));
        guardarDelChat(CHAT, MENSAJE, false).andExpect(status().is(422)).andExpect(jsonPath("$.code").value("contenido_distinto"));
    }

    @Test
    @DisplayName("el que mandó la persona se busca en el bot, y no se guarda de quién vino")
    void guardarRecibido() throws Exception {
        RESPUESTAS.put(medio(CHAT, MENSAJE), new Fija(200, LATE, "sticker"));
        guardarDelChat(CHAT, MENSAJE, false).andExpect(status().isOk()).andExpect(jsonPath("$.animado").value(true)).andExpect(jsonPath("$.huella").isString());
        guardarDelChat(CHAT, MENSAJE, false).andExpect(status().isOk());
        assertThat(coleccion()).hasSize(1);
        assertThat(jdbc.sql("select * from crm.sticker").query().singleRow().values().toString()).doesNotContain(CHAT.toString()).doesNotContain(MENSAJE.toString());
        // De otro chat, el bot no lo da.
        guardarDelChat(OTRO_CHAT, MENSAJE, false).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("sticker_no_disponible"));
    }

    @Test
    @DisplayName("una foto, un bot anterior o uno que no cumple: se dice por qué y no se guarda")
    void recibidoQueNoSirve() throws Exception {
        for (var caso : List.of(Map.entry(new Fija(200, CORAZON, "image"), "no_es_sticker"), Map.entry(new Fija(200, CORAZON, ""), "bot_sin_stickers"),
                Map.entry(new Fija(200, ArchivosDePrueba.webp(320, 320, 50), "sticker"), "sticker_medidas"),
                Map.entry(new Fija(200, new byte[900 * 1024], "sticker"), "sticker_pesado"),
                Map.entry(new Fija(413, "{\"code\":\"medio_excedido\"}"), "sticker_no_disponible"))) {
            RESPUESTAS.put(medio(CHAT, MENSAJE), caso.getKey());
            guardarDelChat(CHAT, MENSAJE, false).andExpect(status().is4xxClientError()).andExpect(jsonPath("$.code").value(caso.getValue()));
        }
        assertThat(coleccion()).isEmpty();
    }

    @Test
    @DisplayName("también uno que mandó el equipo, si es de ese chat y es un sticker")
    void guardarEnviado() throws Exception {
        UUID sticker = guardado(CORAZON);
        UUID archivo = Uuid7.nuevo();
        poner(CHAT, archivo, sticker).andExpect(status().isOk());
        mvc.perform(delete("/api/bandeja/stickers/" + sticker)).andExpect(status().isNoContent());
        guardarDelChat(OTRO_CHAT, archivo, true).andExpect(status().isNotFound());
        guardarDelChat(CHAT, archivo, true).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(sticker.toString()));

        UUID foto = Uuid7.nuevo();
        byte[] jpg = ArchivosDePrueba.jpeg(100, 100, 3);
        mvc.perform(post("/api/bandeja/conversaciones/" + CHAT + "/archivos").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("archivo_id", foto, "clase", "image", "tipo", "image/jpeg", "nombre", "a.jpg", "bytes", jpg.length)))).andExpect(status().isOk());
        guardarDelChat(CHAT, foto, true).andExpect(status().isNotFound());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/bandeja/conversaciones/" + CHAT + "/archivos/" + foto).content(jpg))
                .andExpect(status().isOk());
        guardarDelChat(CHAT, foto, true).andExpect(status().is(422)).andExpect(jsonPath("$.code").value("no_es_sticker"));
        assertThat(Files.exists(enDisco(sticker))).isTrue();
    }
}
