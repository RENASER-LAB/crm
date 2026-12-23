package com.renaser.crm.renaser_crm.archivosdechat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.archivosdechat.ArchivosDeChat.Pedido;
import com.renaser.crm.renaser_crm.archivosdechat.dominio.ArchivoDeChat;
import com.renaser.crm.renaser_crm.archivosdechat.infraestructura.ArchivosDeChatJdbc;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.ports.EnlacesDelChat;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Spec 053: el recorrido de un archivo en el CRM, contra un bot falso en loopback, y lo que no se negocia. */
class ArchivosDeChatIT extends PruebaDeIntegracion {

    static final UUID CUENTA = UUID.fromString("0199aabc-0000-7000-8000-0000000000f1");
    static final UUID CONSOLA = UUID.fromString("0199aabc-0000-7000-8000-0000000000f2");
    static final UUID CHAT = UUID.fromString("0199aabc-0000-7000-8000-0000000000f4");
    static final UUID OTRO_CHAT = UUID.fromString("0199aabc-0000-7000-8000-0000000000f5");
    static final byte[] FOTO = ArchivosDePrueba.jpeg(1200, 900, 3);

    record Recibida(String metodo, String ruta, String clave, String cuerpo) { }

    record Fija(int status, String cuerpo) { }

    static final List<Recibida> RECIBIDAS = new CopyOnWriteArrayList<>();
    static final Map<String, Fija> RESPUESTAS = new ConcurrentHashMap<>();
    static final HttpServer BOT = iniciar();

    @Autowired ObjectMapper json;
    @Autowired ArchivosDeChat archivos;
    @Autowired LimpiezaDeArchivos limpieza;
    @Autowired ArchivosDeChatJdbc repositorio;
    @Autowired EnlacesDelChat enlaces;

    static HttpServer iniciar() {
        try {
            HttpServer s = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            s.createContext("/", e -> {
                String ruta = e.getRequestMethod() + " " + e.getRequestURI().getPath();
                Fija f;
                if (ruta.equals("GET /v1/consola")) {
                    f = new Fija(200, "{\"operador_id\":\"%s\",\"account_id\":\"%s\"}".formatted(CONSOLA, CUENTA));
                } else {
                    RECIBIDAS.add(new Recibida(e.getRequestMethod(), e.getRequestURI().getPath(), e.getRequestHeaders().getFirst("Idempotency-Key"),
                            new String(e.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
                    f = RESPUESTAS.getOrDefault(ruta, ruta.endsWith("/archivos") ? new Fija(200, "{\"permitido\":true,\"motivo\":null}")
                            : ruta.endsWith("/mensajes") && ruta.startsWith("POST") ? new Fija(202, "{\"envio_id\":\"x\",\"execution\":\"PENDIENTE\"}")
                            : new Fija(404, "{\"detail\":\"Not Found\"}"));
                }
                byte[] b = f.cuerpo().getBytes(StandardCharsets.UTF_8);
                e.getResponseHeaders().add("Content-Type", "application/json");
                e.sendResponseHeaders(f.status(), b.length);
                e.getResponseBody().write(b);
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
        r.add("renaser.conversacion.envios.token", () -> "credencial-ficticia-de-archivos");
    }

    @BeforeEach
    void limpiar() {
        RECIBIDAS.clear();
        RESPUESTAS.clear();
    }

    // ------------------------------------------------------------------ apoyo

    private ResultActions registrar(UUID chat, UUID id, String clase, String tipo, String nombre, long bytes, boolean voz) throws Exception {
        return mvc.perform(post("/api/bandeja/conversaciones/" + chat + "/archivos").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("archivo_id", id, "clase", clase, "tipo", tipo, "nombre", nombre, "bytes", bytes, "nota_de_voz", voz))));
    }

    private ResultActions subir(UUID chat, UUID id, byte[] cuerpo) throws Exception {
        return mvc.perform(put("/api/bandeja/conversaciones/" + chat + "/archivos/" + id).contentType(MediaType.APPLICATION_OCTET_STREAM).content(cuerpo));
    }

    private UUID listo(UUID chat, String clase, String tipo, String nombre, byte[] cuerpo, boolean voz) throws Exception {
        UUID id = Uuid7.nuevo();
        registrar(chat, id, clase, tipo, nombre, cuerpo.length, voz).andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("SUBIENDO"));
        subir(chat, id, cuerpo).andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("LISTO"));
        return id;
    }

    private UUID foto(UUID chat) throws Exception {
        return listo(chat, "image", "image/jpeg", "playa.jpg", FOTO, false);
    }

    private ResultActions mandar(UUID chat, Object contenido, String clave) throws Exception {
        return mvc.perform(post("/api/bandeja/conversaciones/" + chat + "/mensajes").header("Idempotency-Key", clave)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("request_id", "r", "content", contenido))));
    }

    private static Map<String, Object> archivo(UUID id) {
        return Map.of("type", "archivo", "archivo_id", id);
    }

    private JsonNode ultimoEnvio() {
        Recibida r = RECIBIDAS.stream().filter(x -> x.metodo().equals("POST") && x.ruta().endsWith("/mensajes")).reduce((a, b) -> b).orElseThrow();
        return json.readTree(r.cuerpo()).path("content");
    }

    private long enviosAlBot() {
        return RECIBIDAS.stream().filter(x -> x.metodo().equals("POST") && x.ruta().endsWith("/mensajes")).count();
    }

    private static Path enDisco(UUID chat, UUID id) {
        return Path.of("target/campanas-test/campanas/chat/" + chat + "/" + id);
    }

    private long filas() {
        return jdbc.sql("select count(*) from crm.chat_archivo").query(Long.class).single();
    }

    // ------------------------------------------------------------------ recorrido

    @Test
    @DisplayName("subir, mandar y verlo: el bot recibe el enlace firmado del CRM y el historial, el archivo sin enlace")
    void recorridoCompleto() throws Exception {
        UUID id = foto(CHAT);
        mandar(CHAT, Map.of("type", "archivo", "archivo_id", id, "caption", "  Mira la playa "), "clave-1").andExpect(status().isAccepted());

        JsonNode c = ultimoEnvio();
        assertThat(c.path("type").asString()).isEqualTo("media");
        assertThat(c.path("kind").asString()).isEqualTo("image");
        assertThat(c.path("caption").asString()).isEqualTo("Mira la playa");
        assertThat(c.path("archivo_id").asString()).isEqualTo(id.toString());
        assertThat(c.has("filename") || c.has("voice")).isFalse();
        String enlace = c.path("link").asString();
        assertThat(enlace).startsWith("https://crm.prueba/archivos/chat/" + id + "?exp=");

        // WhatsApp lo baja con ese enlace, sin ninguna clave.
        URI u = URI.create(enlace);
        MvcResult bajado = mvc.perform(get(URI.create(u.getRawPath() + "?" + u.getRawQuery()))).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/jpeg")).andExpect(header().longValue("Content-Length", FOTO.length))
                .andExpect(header().string("X-Content-Type-Options", "nosniff")).andReturn();
        assertThat(bajado.getResponse().getContentAsByteArray()).isEqualTo(FOTO);

        RESPUESTAS.put("GET /v1/conversaciones/" + CHAT + "/mensajes", new Fija(200, "{\"items\":[{\"message_id\":\"m\",\"direction\":\"SALIENTE\",\"content\":"
                + c + "},{\"message_id\":\"b\",\"content\":{\"type\":\"media\",\"kind\":\"video\",\"link\":\"https://crm.prueba/bienvenida\"}}],\"next_cursor\":null}"));
        String historial = mvc.perform(get("/api/bandeja/conversaciones/" + CHAT + "/mensajes")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].content.link").doesNotExist()).andExpect(jsonPath("$.items[0].content.archivo.nombre").value("playa.jpg"))
                .andExpect(jsonPath("$.items[0].content.archivo.ancho").value(1200)).andExpect(jsonPath("$.items[0].content.archivo.bytes").value(FOTO.length))
                // Una bienvenida sigue tal cual.
                .andExpect(jsonPath("$.items[1].content.link").value("https://crm.prueba/bienvenida")).andReturn().getResponse().getContentAsString();
        assertThat(historial).doesNotContain("firma=").doesNotContain("campanas/chat");

        mvc.perform(get("/api/bandeja/conversaciones/" + CHAT + "/mensajes/" + id + "/medio?archivo=true")).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/jpeg")).andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Security-Policy", "sandbox; default-src 'none'"))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.startsWith("inline")));
    }

    @Test
    @DisplayName("en la lista de chats, el último mensaje también trae el archivo sin su enlace")
    void enLaLista() throws Exception {
        UUID id = listo(CHAT, "document", "application/pdf", "Temario.pdf", ArchivosDePrueba.pdf(300), false);
        RESPUESTAS.put("GET /v1/conversaciones", new Fija(200, "{\"items\":[{\"conversation_id\":\"%s\",\"account_id\":\"%s\",\"interlocutor\":\"51999000111\",\"ultimo_mensaje\":{\"content\":{\"type\":\"media\",\"kind\":\"document\",\"link\":\"https://x.pe/y\",\"archivo_id\":\"%s\"}}}],\"next_cursor\":null}"
                .formatted(CHAT, CUENTA, id)));
        mvc.perform(get("/api/bandeja/conversaciones")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].ultimo_mensaje.content.archivo.nombre").value("Temario.pdf"))
                .andExpect(jsonPath("$.items[0].ultimo_mensaje.content.link").doesNotExist());
    }

    @Test
    @DisplayName("nota de voz: voice y el tipo con su códec; documento: su nombre, y se descarga")
    void vozYDocumento() throws Exception {
        UUID voz = listo(CHAT, "audio", "audio/ogg; codecs=opus", "voz", ArchivosDePrueba.ogg("OpusHead", 1), true);
        mandar(CHAT, Map.of("type", "archivo", "archivo_id", voz, "caption", "no va"), "v1").andExpect(status().isAccepted());
        assertThat(ultimoEnvio().path("voice").asBoolean()).isTrue();
        assertThat(ultimoEnvio().has("caption") || ultimoEnvio().has("filename")).isFalse();
        mvc.perform(get("/api/bandeja/conversaciones/" + CHAT + "/mensajes/" + voz + "/medio?archivo=true"))
                .andExpect(header().string("Content-Type", "audio/ogg; codecs=opus"));

        UUID doc = listo(CHAT, "document", "application/pdf", "../../Guía \"1\".exe", ArchivosDePrueba.pdf(300), false);
        mandar(CHAT, archivo(doc), "d1").andExpect(status().isAccepted());
        assertThat(ultimoEnvio().path("filename").asString()).isEqualTo("Guía _1_.exe.pdf");
        String d = mvc.perform(get("/api/bandeja/conversaciones/" + CHAT + "/mensajes/" + doc + "/medio?archivo=true"))
                .andReturn().getResponse().getHeader("Content-Disposition");
        assertThat(d).startsWith("attachment;");
    }

    @Test
    @DisplayName("un video se pide por partes; un tramo imposible da 416")
    void porPartes() throws Exception {
        byte[] video = ArchivosDePrueba.mp4("mp42", "avc1", "mp4a");
        UUID id = listo(CHAT, "video", "video/mp4", "v.mp4", video, false);
        String ruta = "/api/bandeja/conversaciones/" + CHAT + "/mensajes/" + id + "/medio?archivo=true";
        byte[] tramo = mvc.perform(get(ruta).header("Range", "bytes=10-19")).andExpect(status().isPartialContent())
                .andExpect(header().string("Content-Range", "bytes 10-19/" + video.length)).andReturn().getResponse().getContentAsByteArray();
        assertThat(tramo).isEqualTo(java.util.Arrays.copyOfRange(video, 10, 20));
        assertThat(mvc.perform(get(ruta).header("Range", "bytes=-5")).andExpect(status().isPartialContent()).andReturn().getResponse()
                .getContentAsByteArray()).isEqualTo(java.util.Arrays.copyOfRange(video, video.length - 5, video.length));
        mvc.perform(get(ruta).header("Range", "bytes=99999999-")).andExpect(status().isRequestedRangeNotSatisfiable());
        mvc.perform(get(ruta).header("Range", "tonterías")).andExpect(status().isOk());
    }

    // ------------------------------------------------------------------ regla 1: ni a otra persona ni dos veces

    @Test
    @DisplayName("un archivo de otro chat no se puede mandar, subir, ver ni cancelar desde este")
    void deOtroChat() throws Exception {
        UUID id = foto(CHAT);
        mandar(OTRO_CHAT, archivo(id), "x").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("archivo_no_encontrado"));
        subir(OTRO_CHAT, id, FOTO).andExpect(status().isNotFound());
        mvc.perform(get("/api/bandeja/conversaciones/" + OTRO_CHAT + "/mensajes/" + id + "/medio?archivo=true")).andExpect(status().isNotFound());
        mvc.perform(delete("/api/bandeja/conversaciones/" + OTRO_CHAT + "/archivos/" + id)).andExpect(status().isNoContent());
        registrar(OTRO_CHAT, id, "image", "image/jpeg", "playa.jpg", FOTO.length, false).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("archivo_distinto"));
        assertThat(enviosAlBot()).isZero();
        mandar(CHAT, archivo(id), "x").andExpect(status().isAccepted());
    }

    @Test
    @DisplayName("repetir con la misma clave manda exactamente lo mismo, también el enlace, para que el bot lo reconozca")
    void mismaClaveMismoCuerpo() throws Exception {
        UUID id = foto(CHAT);
        mandar(CHAT, archivo(id), "clave-a").andExpect(status().isAccepted());
        JsonNode primero = ultimoEnvio();
        Thread.sleep(1100);
        mandar(CHAT, archivo(id), "clave-a").andExpect(status().isAccepted());
        assertThat(ultimoEnvio()).isEqualTo(primero);
        assertThat(RECIBIDAS.stream().filter(r -> r.ruta().endsWith("/mensajes")).map(Recibida::clave)).containsExactly("clave-a", "clave-a");
    }

    @Test
    @DisplayName("si el bot dice que ya se mandó, se dice; el primer envío y su clave no cambian")
    void otraClaveLaDecideElBot() throws Exception {
        UUID id = foto(CHAT);
        mandar(CHAT, archivo(id), "clave-a").andExpect(status().isAccepted());
        JsonNode primero = ultimoEnvio();
        RESPUESTAS.put("POST /v1/conversaciones/" + CHAT + "/mensajes", new Fija(409, "{\"code\":\"archivo_ya_enviado\",\"message\":\"Ese archivo ya se mandó\"}"));
        mandar(CHAT, archivo(id), "clave-b").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("archivo_ya_enviado"));
        RESPUESTAS.clear();
        mandar(CHAT, archivo(id), "clave-a").andExpect(status().isAccepted());
        assertThat(ultimoEnvio()).isEqualTo(primero);
        // Lo mandado ya no se cancela.
        mvc.perform(delete("/api/bandeja/conversaciones/" + CHAT + "/archivos/" + id)).andExpect(status().isConflict());
        assertThat(enDisco(CHAT, id)).exists();
    }

    @Test
    @DisplayName("subir dos veces no cambia lo guardado; a la vez, el segundo espera su turno")
    void subirDosVeces() throws Exception {
        UUID id = foto(CHAT);
        byte[] otra = FOTO.clone();
        otra[otra.length - 1] = 9;
        subir(CHAT, id, otra).andExpect(status().isOk());
        assertThat(Files.readAllBytes(enDisco(CHAT, id))).isEqualTo(FOTO);

        UUID lento = Uuid7.nuevo();
        archivos.registrar(CHAT, new Pedido(lento, "image", "a.jpg", "image/jpeg", FOTO.length, false, null, null, null));
        var llego = new CountDownLatch(1);
        var sigue = new CountDownLatch(1);
        InputStream despacio = new InputStream() {
            int i;

            @Override
            public int read() throws IOException {
                llego.countDown();
                try {
                    sigue.await();
                } catch (InterruptedException e) {
                    throw new IOException(e);
                }
                return i < FOTO.length ? FOTO[i++] & 0xff : -1;
            }
        };
        try (var hilos = Executors.newVirtualThreadPerTaskExecutor()) {
            var primera = hilos.submit(() -> archivos.subir(CHAT, lento, despacio));
            llego.await();
            subir(CHAT, lento, FOTO).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("subida_en_curso"));
            sigue.countDown();
            assertThat(primera.get().listo()).isTrue();
        }
    }

    // ------------------------------------------------------------------ regla 2: nunca un enlace del navegador

    @Test
    @DisplayName("un enlace, un medio o una cabecera de archivo del navegador se rechazan sin llegar al bot")
    void sinEnlaces() throws Exception {
        for (Object malo : List.of(Map.of("type", "media", "kind", "image", "link", "https://malo.pe/x.jpg"),
                Map.of("type", "text", "body", "hola", "link", "https://malo.pe"),
                Map.of("type", "template", "name", "x", "language", "es", "header_media", Map.of("kind", "image", "link", "https://malo.pe/x.jpg")),
                Map.of("type", "template", "name", "x", "language", "es", "header_image", Map.of("mime", "image/png")))) {
            mandar(CHAT, malo, "x").andExpect(status().is(422)).andExpect(jsonPath("$.code").value("contenido_no_permitido"));
        }
        // Un enlace escondido en el pedido de un archivo no llega a ninguna parte.
        mandar(CHAT, Map.of("type", "archivo", "archivo_id", foto(CHAT), "link", "https://malo.pe"), "x").andExpect(status().is(422));
        assertThat(enviosAlBot()).isZero();
        mandar(CHAT, Map.of("type", "text", "body", "hola"), "t").andExpect(status().isAccepted());
        assertThat(ultimoEnvio()).isEqualTo(json.readTree("{\"type\":\"text\",\"body\":\"hola\"}"));
    }

    // ------------------------------------------------------------------ regla 3: qué es, cuánto pesa, a quién

    @Test
    @DisplayName("se comprueba antes de subir: tipo, peso, vacío e id; y al llegar: que sea lo que dice y pese lo que dijo")
    void validaciones() throws Exception {
        registrar(CHAT, Uuid7.nuevo(), "image", "image/svg+xml", "a.svg", 10, false).andExpect(status().is(422)).andExpect(jsonPath("$.code").value("tipo_no_aceptado"));
        registrar(CHAT, Uuid7.nuevo(), "document", "text/html", "a.html", 10, false).andExpect(status().is(422));
        registrar(CHAT, Uuid7.nuevo(), "image", "image/jpeg", "a.jpg", 5L * 1024 * 1024 + 1, false).andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("archivo_muy_pesado")).andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("5 MB")));
        registrar(CHAT, Uuid7.nuevo(), "image", "image/jpeg", "a.jpg", 0, false).andExpect(status().is(422));
        registrar(CHAT, UUID.randomUUID(), "image", "image/jpeg", "a.jpg", 10, false).andExpect(status().is(422));
        registrar(CHAT, Uuid7.nuevo(), "audio", "audio/mpeg", "a.mp3", 10, true).andExpect(status().is(422));
        assertThat(filas()).isZero();
        assertThat(RECIBIDAS).isEmpty();

        byte[] html = "<html><script>alert(1)</script></html>".getBytes(StandardCharsets.UTF_8);
        UUID falso = Uuid7.nuevo();
        registrar(CHAT, falso, "image", "image/jpeg", "foto.jpg", html.length, false).andExpect(status().isOk());
        subir(CHAT, falso, html).andExpect(status().is(422)).andExpect(jsonPath("$.code").value("contenido_distinto"));
        assertThat(filas()).isZero();
        assertThat(enDisco(CHAT, falso)).doesNotExist();

        UUID corto = Uuid7.nuevo();
        registrar(CHAT, corto, "image", "image/jpeg", "foto.jpg", FOTO.length, false).andExpect(status().isOk());
        subir(CHAT, corto, java.util.Arrays.copyOf(FOTO, 20)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("subida_incompleta"));
        subir(CHAT, corto, java.util.Arrays.copyOf(FOTO, FOTO.length + 1)).andExpect(status().is(422)).andExpect(jsonPath("$.code").value("tamano_distinto"));
        mandar(CHAT, archivo(corto), "x").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("archivo_incompleto"));
        // Y después de un corte se puede volver a subir el mismo.
        subir(CHAT, corto, FOTO).andExpect(status().isOk());
    }

    @Test
    @DisplayName("ventana cerrada, baja o red: se dice antes de subir y no queda nada anotado")
    void permisoDelBot() throws Exception {
        Map<String, Integer> casos = Map.of("ventana_cerrada", 409, "baja_vigente", 409, "solo_whatsapp", 422);
        for (var caso : casos.entrySet()) {
            RESPUESTAS.put("GET /v1/conversaciones/" + CHAT + "/archivos", new Fija(200, "{\"permitido\":false,\"motivo\":\"" + caso.getKey() + "\"}"));
            registrar(CHAT, Uuid7.nuevo(), "image", "image/jpeg", "a.jpg", 10, false).andExpect(status().is(caso.getValue()))
                    .andExpect(jsonPath("$.code").value(caso.getKey()));
        }
        assertThat(filas()).isZero();
    }

    // ------------------------------------------------------------------ regla 6: el enlace firmado no se adivina

    @Test
    @DisplayName("sin firma, con otra firma, con otro id, vencido o con una firma de la bienvenida: 404")
    void firmaDelEnlace() throws Exception {
        UUID id = foto(CHAT);
        UUID otro = foto(CHAT);
        mandar(CHAT, archivo(id), "k").andExpect(status().isAccepted());
        String enlace = ultimoEnvio().path("link").asString();
        String exp = enlace.replaceAll(".*exp=(\\d+).*", "$1");
        String firma = enlace.replaceAll(".*firma=", "");
        // Vale más que la ventana de 24 h: ningún envío espera tanto.
        assertThat(Instant.ofEpochSecond(Long.parseLong(exp))).isAfter(reloj.instant().plus(Duration.ofHours(25)));
        String base = "/archivos/chat/";
        for (String malo : List.of(base + id, base + id + "?exp=" + exp, base + id + "?exp=" + exp + "&firma=" + "0".repeat(64), base + otro + "?exp=" + exp + "&firma=" + firma,
                base + id + "?exp=" + (Long.parseLong(exp) + 1) + "&firma=" + firma, base + "no-es-uuid?exp=" + exp + "&firma=" + firma,
                "/archivos/bienvenida?clave=campanas/chat/" + CHAT + "/" + id + "&mime=image/jpeg&exp=" + exp + "&firma=" + firma)) {
            mvc.perform(get(URI.create(malo))).andExpect(status().isNotFound());
        }
        mvc.perform(get(URI.create(base + id + "?exp=" + exp + "&firma=" + firma))).andExpect(status().isOk());
    }

    @Test
    @DisplayName("un enlace bien firmado deja de valer cuando vence, y con una fecha enorme es 404")
    void enlaceVencido() throws Exception {
        UUID id = foto(CHAT);
        Instant ahora = reloj.instant();
        for (Instant vence : List.of(ahora.minus(Duration.ofDays(1)), ahora.minusSeconds(1), ahora)) {
            mvc.perform(get(URI.create(sinOrigen(enlaces.enlace(id, vence))))).andExpect(status().isNotFound());
        }
        mvc.perform(get(URI.create(sinOrigen(enlaces.enlace(id, ahora.plusSeconds(60)))))).andExpect(status().isOk());
        for (String ruta : List.of("/archivos/chat/" + id + "?", "/archivos/bienvenida?clave=a&mime=image/jpeg&")) {
            for (long exp : new long[] {Long.MAX_VALUE, Long.MIN_VALUE}) {
                mvc.perform(get(URI.create(ruta + "exp=" + exp + "&firma=" + "0".repeat(64)))).andExpect(status().isNotFound());
            }
        }
    }

    private static String sinOrigen(String enlace) {
        URI u = URI.create(enlace);
        return u.getRawPath() + "?" + u.getRawQuery();
    }

    @Test
    @DisplayName("si otro pedido ya ató el archivo a su envío, este no se lo quita")
    void dosPedidosAlMismoTiempo() throws Exception {
        UUID id = foto(CHAT);
        ArchivoDeChat visto = repositorio.buscar(id).orElseThrow();
        Instant ahora = reloj.instant();
        assertThat(repositorio.atar(visto, "uno", ahora.plusSeconds(60), ahora)).isTrue();
        assertThat(repositorio.atar(visto, "dos", ahora.plusSeconds(90), ahora)).isFalse();
        assertThat(repositorio.buscar(id).orElseThrow().envioClave()).isEqualTo("uno");
        // Tampoco si en medio se canceló.
        UUID cancelado = foto(CHAT);
        ArchivoDeChat antes = repositorio.buscar(cancelado).orElseThrow();
        assertThat(repositorio.porBorrar(cancelado)).isTrue();
        assertThat(repositorio.atar(antes, "tres", ahora.plusSeconds(60), ahora)).isFalse();
    }

    @Test
    @DisplayName("un reintento rechazado no suelta el archivo: el primer envío pudo salir")
    void reintentoRechazado() throws Exception {
        UUID id = foto(CHAT);
        mandar(CHAT, archivo(id), "clave-1").andExpect(status().isAccepted());
        RESPUESTAS.put("POST /v1/conversaciones/" + CHAT + "/mensajes", new Fija(409, "{\"code\":\"revision_obsoleta\",\"message\":\"x\"}"));
        mandar(CHAT, archivo(id), "clave-1").andExpect(status().isConflict());
        ArchivoDeChat a = repositorio.buscar(id).orElseThrow();
        assertThat(a.envioClave()).isEqualTo("clave-1");
        assertThat(a.enviadoEn()).isNotNull();
        mvc.perform(delete("/api/bandeja/conversaciones/" + CHAT + "/archivos/" + id)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("archivo_ya_enviado"));
        assertThat(enDisco(CHAT, id)).exists();
    }

    @Test
    @DisplayName("un texto demasiado largo se rechaza sin tocar el archivo: se puede cancelar o mandar con otro")
    void textoMuyLargo() throws Exception {
        UUID id = foto(CHAT);
        mandar(CHAT, Map.of("type", "archivo", "archivo_id", id, "caption", "a".repeat(1025)), "larga").andExpect(status().is(422))
                .andExpect(jsonPath("$.code").value("texto_muy_largo"));
        assertThat(enviosAlBot()).isZero();
        assertThat(repositorio.buscar(id).orElseThrow().enviadoEn()).isNull();
        mvc.perform(delete("/api/bandeja/conversaciones/" + CHAT + "/archivos/" + id)).andExpect(status().isNoContent());
        assertThat(enDisco(CHAT, id)).doesNotExist();
        UUID otra = foto(CHAT);
        mandar(CHAT, Map.of("type", "archivo", "archivo_id", otra, "caption", "a".repeat(1024)), "justa").andExpect(status().isAccepted());
    }

    // ------------------------------------------------------------------ regla 7: el CRM se actualiza antes que el bot

    @Test
    @DisplayName("con el bot anterior se explica antes de subir; y si justo cambió, al mandar, sin dar el archivo por mandado")
    void botAnterior() throws Exception {
        RESPUESTAS.put("GET /v1/conversaciones/" + CHAT + "/archivos", new Fija(404, "{\"detail\":\"Not Found\"}"));
        registrar(CHAT, Uuid7.nuevo(), "image", "image/jpeg", "a.jpg", 10, false).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("bot_sin_archivos"));
        assertThat(filas()).isZero();
        RESPUESTAS.clear();

        UUID id = foto(CHAT);
        RESPUESTAS.put("POST /v1/conversaciones/" + CHAT + "/mensajes", new Fija(422, "{\"code\":\"peticion_invalida\",\"message\":\"Revise los campos\"}"));
        mandar(CHAT, archivo(id), "k").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("bot_sin_archivos"));
        // Un texto con el mismo rechazo sigue diciendo lo de siempre.
        mandar(CHAT, Map.of("type", "text", "body", "a"), "k2").andExpect(status().is(422)).andExpect(jsonPath("$.code").value("peticion_invalida"));
        RESPUESTAS.clear();
        mandar(CHAT, archivo(id), "k3").andExpect(status().isAccepted());
    }

    @Test
    @DisplayName("sin respuesta del bot al mandar no se sabe si salió: 503, y el archivo queda atado a su clave")
    void sinRespuesta() throws Exception {
        UUID id = foto(CHAT);
        RESPUESTAS.put("POST /v1/conversaciones/" + CHAT + "/mensajes", new Fija(500, "{}"));
        mandar(CHAT, archivo(id), "k").andExpect(status().isServiceUnavailable());
        JsonNode primero = ultimoEnvio();
        limpieza.limpiar(reloj.instant().plus(Duration.ofHours(30)));
        RESPUESTAS.clear();
        mandar(CHAT, archivo(id), "k").andExpect(status().isAccepted());
        assertThat(ultimoEnvio()).isEqualTo(primero);
    }

    // ------------------------------------------------------------------ regla 4: memoria y cuánto se guarda

    @Test
    @DisplayName("un documento de 100 MB se sube y se baja sin cargarlo en memoria")
    void cienMegasSinMemoria() throws Exception {
        long largo = 100L * 1024 * 1024;
        Set<Path> temporales = temporales();
        UUID id = Uuid7.nuevo();
        archivos.registrar(CHAT, new Pedido(id, "document", "grande.pdf", "application/pdf", largo, false, null, null, null));
        var hilo = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        long antes = hilo.getCurrentThreadAllocatedBytes();
        var listo = archivos.subir(CHAT, id, new InputStream() {
            long i;

            @Override
            public int read() {
                return i++ < largo ? 'x' : -1;
            }

            @Override
            public int read(byte[] b, int desde, int n) {
                if (i >= largo) return -1;
                int van = (int) Math.min(n, largo - i);
                java.util.Arrays.fill(b, desde, desde + van, (byte) 'x');
                if (i == 0) System.arraycopy("%PDF-".getBytes(StandardCharsets.US_ASCII), 0, b, desde, 5);
                i += van;
                return van;
            }
        });
        long bajados = 0;
        try (InputStream in = archivos.abrir(listo, 0, largo)) {
            byte[] b = new byte[8192];
            for (int n = in.read(b); n >= 0; n = in.read(b)) bajados += n;
        }
        long usados = hilo.getCurrentThreadAllocatedBytes() - antes;
        assertThat(bajados).isEqualTo(largo);
        assertThat(usados).as("bytes pedidos a la memoria").isLessThan(5L * 1024 * 1024);
        archivos.cancelar(CHAT, id);
        assertThat(enDisco(CHAT, id)).doesNotExist();
        assertThat(temporales()).isSubsetOf(temporales);
    }

    /** Puede haber alguno de otra pasada que se cortó. */
    private static Set<Path> temporales() throws java.io.IOException {
        try (var todos = Files.list(Path.of(System.getProperty("java.io.tmpdir")))) {
            return todos.filter(p -> p.getFileName().toString().startsWith(ArchivosDeChat.TEMPORAL)).collect(java.util.stream.Collectors.toSet());
        }
    }

    @Test
    @DisplayName("cancelar borra el archivo y su fila; se puede repetir, y ya no se puede mandar")
    void cancelar() throws Exception {
        UUID id = foto(CHAT);
        for (int i = 0; i < 2; i++) mvc.perform(delete("/api/bandeja/conversaciones/" + CHAT + "/archivos/" + id)).andExpect(status().isNoContent());
        assertThat(filas()).isZero();
        assertThat(enDisco(CHAT, id)).doesNotExist();
        mandar(CHAT, archivo(id), "x").andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("cancelar mientras llega: no queda ni el archivo ni la fila")
    void cancelarMientrasLlega() throws Exception {
        UUID id = Uuid7.nuevo();
        archivos.registrar(CHAT, new Pedido(id, "image", "a.jpg", "image/jpeg", FOTO.length, false, null, null, null));
        InputStream cancela = new InputStream() {
            int i;

            @Override
            public int read() {
                if (i == 10) archivos.cancelar(CHAT, id);
                return i < FOTO.length ? FOTO[i++] & 0xff : -1;
            }
        };
        assertThatThrownBy(() -> archivos.subir(CHAT, id, cancela)).isInstanceOfSatisfying(RechazoConCodigoException.class,
                e -> assertThat(e.getCodigo()).isEqualTo("archivo_cancelado"));
        assertThat(filas()).isZero();
        assertThat(enDisco(CHAT, id)).doesNotExist();
    }

    @Test
    @DisplayName("limpieza: lo no mandado dura 24 h; lo mandado, mientras el bot conserve el chat, y se borra a la segunda comprobación")
    void limpieza() throws Exception {
        UUID suelto = foto(CHAT);
        UUID vivo = foto(CHAT);
        UUID borrado = foto(OTRO_CHAT);
        mandar(CHAT, archivo(vivo), "a").andExpect(status().isAccepted());
        mandar(OTRO_CHAT, archivo(borrado), "b").andExpect(status().isAccepted());
        Instant t0 = reloj.instant();
        // Con el bot anterior (404) o caído no se borra nada mandado.
        assertThat(limpieza.limpiar(t0.plus(Duration.ofHours(23)))).isZero();
        assertThat(limpieza.limpiar(t0.plus(Duration.ofHours(25)))).isEqualTo(1);
        assertThat(enDisco(CHAT, suelto)).doesNotExist();
        assertThat(filas()).isEqualTo(2);

        RESPUESTAS.put("POST /v1/conversaciones/vigentes", new Fija(200, "{\"vigentes\":[\"" + CHAT + "\"]}"));
        assertThat(limpieza.limpiar(t0.plus(Duration.ofHours(26)))).as("primera vez que falta").isZero();
        assertThat(limpieza.limpiar(t0.plus(Duration.ofHours(27)))).as("todavía no toca volver a preguntar").isZero();
        assertThat(enDisco(OTRO_CHAT, borrado)).exists();
        assertThat(limpieza.limpiar(t0.plus(Duration.ofHours(51)))).isEqualTo(1);
        assertThat(enDisco(OTRO_CHAT, borrado)).doesNotExist();
        assertThat(enDisco(CHAT, vivo)).exists();
        assertThat(filas()).isEqualTo(1);
    }

    @Test
    @DisplayName("un chat que el bot dejó de ver una vez y volvió no pierde sus archivos")
    void ausenciaPasajera() throws Exception {
        UUID id = foto(CHAT);
        mandar(CHAT, archivo(id), "a").andExpect(status().isAccepted());
        Instant t0 = reloj.instant();
        RESPUESTAS.put("POST /v1/conversaciones/vigentes", new Fija(200, "{\"vigentes\":[]}"));
        limpieza.limpiar(t0.plus(Duration.ofHours(1)));
        RESPUESTAS.put("POST /v1/conversaciones/vigentes", new Fija(200, "{\"vigentes\":[\"" + CHAT + "\"]}"));
        limpieza.limpiar(t0.plus(Duration.ofHours(26)));
        RESPUESTAS.put("POST /v1/conversaciones/vigentes", new Fija(200, "{\"vigentes\":[]}"));
        assertThat(limpieza.limpiar(t0.plus(Duration.ofHours(51)))).isZero();
        assertThat(enDisco(CHAT, id)).exists();
    }

    @Test
    @DisplayName("si el bot contesta con error, la limpieza no da por borrado ningún chat, tantas veces como pase")
    void limpiezaConElBotEnError() throws Exception {
        UUID id = foto(CHAT);
        mandar(CHAT, archivo(id), "a").andExpect(status().isAccepted());
        Instant t0 = reloj.instant();
        List<Fija> errores = List.of(new Fija(422, "{\"code\":\"peticion_invalida\"}"), new Fija(409, "{\"code\":\"x\",\"vigentes\":[]}"),
                new Fija(404, "{\"detail\":\"Not Found\"}"), new Fija(200, "{}"), new Fija(500, "{\"vigentes\":[]}"));
        for (int dia = 1; dia <= 10; dia++) {
            RESPUESTAS.put("POST /v1/conversaciones/vigentes", errores.get(dia % errores.size()));
            assertThat(limpieza.limpiar(t0.plus(Duration.ofHours(25L * dia)))).isZero();
        }
        assertThat(enDisco(CHAT, id)).exists();
        assertThat(jdbc.sql("select count(*) from crm.chat_archivo where ausente_desde is not null").query(Long.class).single()).isZero();
    }
}
