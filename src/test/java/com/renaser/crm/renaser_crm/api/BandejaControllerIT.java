package com.renaser.crm.renaser_crm.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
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

/**
 * T011: el proxy {@code /api/bandeja/**} contra un bot falso en loopback. Lo que se comprueba: que el CRM pone
 * cuenta, operador y responsable (el navegador no los elige), la traducción de errores (credencial → 502, caída →
 * 503, nunca 401), la lista cerrada de rutas, el contacto del CRM en cada conversación y que no guarda nada.
 */
class BandejaControllerIT extends PruebaDeIntegracion {
    static final UUID CUENTA = UUID.fromString("0199aabc-0000-7000-8000-0000000000d1");
    static final UUID CONSOLA = UUID.fromString("0199aabc-0000-7000-8000-0000000000d2");
    static final UUID OTRO = UUID.fromString("0199aabc-0000-7000-8000-0000000000d3");
    static final UUID CONV = UUID.fromString("0199aabc-0000-7000-8000-0000000000d4");
    static final String TOKEN = "credencial-ficticia-de-la-consola-it";

    record Recibida(String metodo, String ruta, Map<String, String> query, String autorizacion, String clave, String cuerpo) { }

    record Fija(int status, String cuerpo, long demoraMs) { }

    static final List<Recibida> RECIBIDAS = new CopyOnWriteArrayList<>();
    static final Map<String, Fija> RESPUESTAS = new ConcurrentHashMap<>();
    static final HttpServer BOT = iniciar();

    @Autowired ObjectMapper json;

    static HttpServer iniciar() {
        try {
            HttpServer s = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            s.createContext("/", e -> {
                var query = new LinkedHashMap<String, String>();
                String crudo = e.getRequestURI().getRawQuery();
                if (crudo != null) {
                    for (String par : crudo.split("&")) {
                        String[] kv = par.split("=", 2);
                        query.put(kv[0], kv.length > 1 ? URLDecoder.decode(kv[1], StandardCharsets.UTF_8) : "");
                    }
                }
                String ruta = e.getRequestURI().getPath();
                if (ruta.equals("/v1/consola") && !RESPUESTAS.containsKey("GET /v1/consola")) {
                    // El CRM pregunta una vez en nombre de quién actúa su credencial (sin variables de la bandeja).
                    boolean propia = ("Bearer " + TOKEN).equals(e.getRequestHeaders().getFirst("Authorization"));
                    byte[] b = (propia ? "{\"operador_id\":\"%s\",\"account_id\":\"%s\",\"nombre\":\"Consola del equipo\"}"
                            .formatted(CONSOLA, CUENTA) : "{\"code\":\"credencial_invalida\"}").getBytes(StandardCharsets.UTF_8);
                    e.getResponseHeaders().add("Content-Type", "application/json");
                    e.sendResponseHeaders(propia ? 200 : 401, b.length);
                    e.getResponseBody().write(b);
                    e.close();
                    return;
                }
                RECIBIDAS.add(new Recibida(e.getRequestMethod(), ruta, query, e.getRequestHeaders().getFirst("Authorization"),
                        e.getRequestHeaders().getFirst("Idempotency-Key"),
                        new String(e.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
                Fija f = RESPUESTAS.getOrDefault(e.getRequestMethod() + " " + ruta, new Fija(200, "{\"items\":[],\"next_cursor\":null}", 0));
                try {
                    Thread.sleep(f.demoraMs());
                } catch (InterruptedException ignorado) {
                    Thread.currentThread().interrupt();
                }
                byte[] b = f.cuerpo().getBytes(StandardCharsets.UTF_8);
                e.getResponseHeaders().add("Content-Type", "application/json");
                e.sendResponseHeaders(f.status(), b.length);
                e.getResponseBody().write(b);
                e.close();
            });
            // Un hilo por petición: el caso de timeout deja su respuesta durmiendo 1,5 s después de que el CRM ya
            // contestó 503; con el despachador de un solo hilo (el de por defecto) la siguiente prueba quedaba en
            // cola detrás de ese sueño, el CRM agotaba sus 700 ms y daba 503, y la petición atrasada caía en
            // RECIBIDAS de otra prueba. El resultado dependía del orden de los métodos.
            s.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
            s.start();
            return s;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void bandeja(DynamicPropertyRegistry r) {
        // Sin variables de la bandeja: se enciende sola con la conexión de los envíos y le pregunta al bot
        // (/v1/consola) la cuenta y el operador «consola».
        r.add("renaser.conversacion.bandeja.timeout-ms", () -> "700");
        r.add("renaser.conversacion.envios.base-url", () -> "http://127.0.0.1:" + BOT.getAddress().getPort());
        r.add("renaser.conversacion.envios.token", () -> TOKEN);
    }

    @BeforeEach
    void limpiar() {
        RECIBIDAS.clear();
        RESPUESTAS.clear();
    }

    static void responde(String metodoYRuta, int status, String cuerpo) {
        RESPUESTAS.put(metodoYRuta, new Fija(status, cuerpo, 0));
    }

    static String resumen(String telefono, String estado, UUID operador) {
        return resumen(UUID.randomUUID(), telefono, estado, operador);
    }

    static String resumen(UUID id, String telefono, String estado, UUID operador) {
        return """
                {"conversation_id":"%s","account_id":"%s","state":"%s","revision":3,"pending":%s,
                 "window_until":"2026-10-15T15:00:00Z","interlocutor":"%s","operador_id":%s,"last_activity":null}"""
                .formatted(id, CUENTA, estado, estado.equals("PENDIENTE_HUMANO"), telefono,
                        operador == null ? "null" : "\"" + operador + "\"");
    }

    Recibida ultima() {
        assertThat(RECIBIDAS).isNotEmpty();
        return RECIBIDAS.getLast();
    }

    JsonNode cuerpo(ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }

    void asistente(String telefono, String nombre) {
        Evento e = crearEvento("bandeja-" + UUID.randomUUID().toString().substring(0, 8), 15, 8);
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("""
                insert into crm.asistente (id, evento_id, nombre, telefono_normalizado, estado, creado_en, actualizado_en)
                values (?, ?, ?, ?, 'REGISTRADO', ?, ?)""")
                .params(UUID.randomUUID(), e.getId(), nombre, telefono, ahora, ahora).update();
    }

    // ------------------------------------------------------------------ inyección

    @Test
    void elCrmPoneCuentaOperadorYCredencial() throws Exception {
        responde("POST /v1/conversaciones/" + CONV + "/atencion", 200,
                "{\"conversation_id\":\"" + CONV + "\",\"state\":\"TOMADA\",\"revision\":4,\"operador_id\":\"" + CONSOLA + "\"}");
        mvc.perform(post("/api/bandeja/conversaciones/" + CONV + "/atencion").header("Idempotency-Key", "clave-toma")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expected_revision\":3,\"action\":\"TOMAR\",\"operador_id\":\"" + OTRO + "\",\"extra\":1}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("TOMADA"))
                .andExpect(header().string("Cache-Control", "no-store"));
        Recibida r = ultima();
        assertThat(r.autorizacion()).isEqualTo("Bearer " + TOKEN);
        assertThat(r.clave()).isEqualTo("clave-toma");
        assertThat(json.readTree(r.cuerpo())).isEqualTo(json.readTree(
                "{\"expected_revision\":3,\"action\":\"TOMAR\",\"operador_id\":\"" + CONSOLA + "\"}"));

        responde("POST /v1/conversaciones/" + CONV + "/mensajes", 202, "{\"envio_id\":\"" + UUID.randomUUID() + "\",\"execution\":\"PENDIENTE\",\"revision\":1}");
        mvc.perform(post("/api/bandeja/conversaciones/" + CONV + "/mensajes").header("Idempotency-Key", "clave-envio")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"account_id\":\"" + OTRO + "\",\"origin\":\"CAMPANA\",\"content\":{\"type\":\"text\",\"body\":\"Hola\"}}"))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.execution").value("PENDIENTE"));
        JsonNode enviado = json.readTree(ultima().cuerpo());
        assertThat(enviado.path("account_id").asString()).isEqualTo(CUENTA.toString());
        assertThat(enviado.path("origin").asString()).isEqualTo("MANUAL");
        assertThat(enviado.path("content").path("body").asString()).isEqualTo("Hola");
        assertThat(ultima().clave()).isEqualTo("clave-envio");

        // Spec 025: sin la conversación en memoria (tras un reinicio), sale por la cuenta del sujeto que dio el bot.
        mvc.perform(post("/api/bandeja/conversaciones/" + CONV + "/mensajes").header("Idempotency-Key", "clave-envio-2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"subject_ref\":{\"account_id\":\"" + OTRO + "\"},\"content\":{\"type\":\"text\",\"body\":\"Hola\"}}"))
                .andExpect(status().isAccepted());
        assertThat(json.readTree(ultima().cuerpo()).path("account_id").asString()).isEqualTo(OTRO.toString());

        mvc.perform(get("/api/bandeja/conversaciones").param("search", "+51 999-000 101").param("postulantes", "solo")
                        .param("cursor", "abc").param("pending", "true"))
                .andExpect(status().isOk());
        assertThat(ultima().query()).containsEntry("account_id", CUENTA.toString()).containsEntry("search", "51999000101")
                .containsEntry("postulantes", "solo").containsEntry("cursor", "abc").containsEntry("pending", "true")
                .containsEntry("limit", "30");

        mvc.perform(get("/api/bandeja/plantillas")).andExpect(status().isOk());
        assertThat(ultima().query()).containsEntry("account_id", CUENTA.toString());
        mvc.perform(get("/api/bandeja/metricas").param("desde", "2026-10-01T00:00:00Z").param("hasta", "2026-10-14T00:00:00Z"))
                .andExpect(status().isOk());
        assertThat(ultima().query()).containsEntry("account_id", CUENTA.toString()).containsEntry("desde", "2026-10-01T00:00:00Z");
    }

    @Test
    void elResponsableDeUnSeguimientoSoloEsNadieOLaConsola() throws Exception {
        String tarea = "{\"id\":\"" + UUID.randomUUID() + "\",\"responsable\":\"" + CONSOLA + "\",\"estado\":\"ASIGNADA\",\"revision\":1}";
        responde("POST /v1/seguimientos", 202, tarea);
        String nuevo = "{\"source_operation_id\":\"" + UUID.randomUUID() + "\",\"conversation_id\":\"" + CONV
                + "\",\"vencimiento\":\"2026-10-20T15:00:00Z\",\"evidencia\":\"Llamar\",\"responsable\":\"CONSOLA\"}";
        mvc.perform(post("/api/bandeja/seguimientos").header("Idempotency-Key", "s1").contentType(MediaType.APPLICATION_JSON)
                        .content(nuevo))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.responsable_tipo").value("CONSOLA"));
        assertThat(json.readTree(ultima().cuerpo()).path("responsable").asString()).isEqualTo(CONSOLA.toString());

        int antes = RECIBIDAS.size();
        mvc.perform(post("/api/bandeja/seguimientos").header("Idempotency-Key", "s2").contentType(MediaType.APPLICATION_JSON)
                        .content(nuevo.replace("\"CONSOLA\"", "\"" + OTRO + "\"")))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("responsable_no_permitido"));
        assertThat(RECIBIDAS).hasSize(antes);

        UUID id = UUID.randomUUID();
        responde("PATCH /v1/seguimientos/" + id, 200, tarea);
        mvc.perform(patch("/api/bandeja/seguimientos/" + id).header("Idempotency-Key", "s3").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expected_revision\":1,\"estado\":\"ASIGNADA\",\"vencimiento\":\"2026-10-20T15:00:00Z\"}"))
                .andExpect(status().isOk());
        assertThat(json.readTree(ultima().cuerpo()).path("responsable").asString()).isEqualTo(CONSOLA.toString());
        mvc.perform(patch("/api/bandeja/seguimientos/" + id).header("Idempotency-Key", "s4").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expected_revision\":2,\"estado\":\"PENDIENTE\",\"responsable\":\"CONSOLA\",\"vencimiento\":\"2026-10-20T15:00:00Z\"}"))
                .andExpect(status().isUnprocessableContent());
        // Al cerrar se repite el responsable que tenía, aunque sea otra persona: el bot exige que no cambie.
        mvc.perform(patch("/api/bandeja/seguimientos/" + id).header("Idempotency-Key", "s5").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expected_revision\":2,\"estado\":\"CANCELADA\",\"responsable\":\"" + OTRO + "\",\"vencimiento\":\"2026-10-20T15:00:00Z\"}"))
                .andExpect(status().isOk());
        assertThat(json.readTree(ultima().cuerpo()).path("responsable").asString()).isEqualTo(OTRO.toString());
    }

    @Test
    @DisplayName("R19 · el pase de la conversación llega tal cual lo da el bot, con la credencial del CRM; sin pase es 404 con su código")
    void elPaseSeReenviaDesdeElBot() throws Exception {
        responde("GET /v1/conversaciones/" + CONV + "/pase", 200,
                "{\"motivo\":\"PIDIO_HUMANO\",\"resumen\":[\"Quiere pagar\",\"Duda del cupo\",\"Pidió hablar\"],\"alertas\":[]}");
        mvc.perform(get("/api/bandeja/conversaciones/" + CONV + "/pase")).andExpect(status().isOk())
                .andExpect(jsonPath("$.motivo").value("PIDIO_HUMANO")).andExpect(jsonPath("$.resumen[2]").value("Pidió hablar"))
                .andExpect(header().string("Cache-Control", "no-store"));
        assertThat(ultima().autorizacion()).isEqualTo("Bearer " + TOKEN);

        responde("GET /v1/conversaciones/" + CONV + "/pase", 404, "{\"code\":\"sin_pase\",\"message\":\"No espera a nadie\"}");
        mvc.perform(get("/api/bandeja/conversaciones/" + CONV + "/pase")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("sin_pase"));
    }

    // ------------------------------------------------------------------ errores

    @Test
    void credencialRechazadaEs502YCaidaEs503NuncaUn401() throws Exception {
        String ruta = "/api/bandeja/conversaciones";
        responde("GET /v1/conversaciones", 401, "{\"code\":\"credencial_invalida\",\"message\":\"x\"}");
        mvc.perform(get(ruta)).andExpect(status().isBadGateway()).andExpect(jsonPath("$.code").value("bandeja_credencial"));
        responde("GET /v1/conversaciones", 403, "{\"code\":\"fuera_de_ambito\",\"message\":\"x\"}");
        mvc.perform(get(ruta)).andExpect(status().isBadGateway()).andExpect(jsonPath("$.code").value("bandeja_credencial"));
        responde("GET /v1/conversaciones", 503, "{\"code\":\"persistencia_no_disponible\"}");
        mvc.perform(get(ruta)).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("bandeja_no_disponible"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("Sin conexión con el bot")));
        RESPUESTAS.put("GET /v1/conversaciones", new Fija(200, "{\"items\":[],\"next_cursor\":null}", 1_500));
        mvc.perform(get(ruta)).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("bandeja_no_disponible"));
    }

    @Test
    void losErroresDeDominioPasanConSuCodigo() throws Exception {
        String bot = "POST /v1/conversaciones/" + CONV + "/mensajes";
        String crm = "/api/bandeja/conversaciones/" + CONV + "/mensajes";
        String[][] casos = {
                {"409", "revision_obsoleta", "409"}, {"409", "ventana_cerrada", "409"}, {"422", "vigencia_invalida", "422"},
                {"429", "tope", "429"}, {"404", "conversacion_no_disponible", "404"},
                {"403", "operador_no_responsable", "409"}, {"403", "sin_autorizacion", "422"},
        };
        for (String[] c : casos) {
            responde(bot, Integer.parseInt(c[0]), "{\"code\":\"" + c[1] + "\",\"message\":\"Mensaje del bot\",\"retryable\":false}");
            mvc.perform(post(crm).header("Idempotency-Key", "k-" + c[1]).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().is(Integer.parseInt(c[2])))
                    .andExpect(jsonPath("$.code").value(c[1])).andExpect(jsonPath("$.message").value("Mensaje del bot"));
        }
    }

    @Test
    void cualquierOtraRutaEs404SinLlamarAlBot() throws Exception {
        mvc.perform(get("/api/bandeja/sesion")).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ruta_no_disponible"));
        mvc.perform(get("/api/bandeja/cuentas")).andExpect(status().isNotFound());
        mvc.perform(post("/api/bandeja/publicaciones").contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isNotFound());
        mvc.perform(post("/api/bandeja/envios").contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isNotFound());
        mvc.perform(delete("/api/bandeja/conversaciones/" + CONV + "/atencion")).andExpect(status().isNotFound());
        mvc.perform(get("/api/bandeja")).andExpect(status().isNotFound());
        assertThat(RECIBIDAS).isEmpty();
    }

    // ------------------------------------------------------------------ enriquecimiento

    @Test
    void cadaConversacionLlevaSuContactoYQuienLaAtiende() throws Exception {
        asistente("+51999000101", "Rosa Prueba");
        responde("GET /v1/conversaciones", 200, "{\"items\":[" + resumen("51999000101", "TOMADA", CONSOLA) + ","
                + resumen("51999000102", "TOMADA", OTRO) + "," + resumen("51999000103", "PENDIENTE_HUMANO", null)
                + "],\"next_cursor\":\"siguiente\"}");
        JsonNode r = cuerpo(mvc.perform(get("/api/bandeja/conversaciones")).andExpect(status().isOk()));
        assertThat(r.path("next_cursor").asString()).isEqualTo("siguiente");
        JsonNode rosa = r.path("items").get(0);
        assertThat(rosa.path("contacto").path("id").asString()).isEqualTo(IndiceContactos.idDe("+51999000101").toString());
        assertThat(rosa.path("contacto").path("nombre").asString()).isEqualTo("Rosa Prueba");
        assertThat(rosa.path("responsable").asString()).isEqualTo("CONSOLA");
        assertThat(rosa.path("interlocutor").asString()).isEqualTo("51999000101");
        assertThat(r.path("items").get(1).path("responsable").asString()).isEqualTo("OTRA_PERSONA");
        assertThat(r.path("items").get(1).path("contacto").isNull()).isTrue();
        assertThat(r.path("items").get(2).path("responsable").isNull()).isTrue();
        // El CRM no guarda copia de nada del bot (principio V).
        assertThat(jdbc.sql("select count(*) from crm.conversacion").query(Long.class).single()).isZero();
        assertThat(jdbc.sql("select count(*) from crm.mensaje").query(Long.class).single()).isZero();
    }

    @Test
    void pendientesCuentaHasta100YMuestraPocas() throws Exception {
        StringBuilder items = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            items.append(i == 0 ? "" : ",").append(resumen("519990002%02d".formatted(i), "PENDIENTE_HUMANO", null));
        }
        responde("GET /v1/conversaciones", 200, "{\"items\":[" + items + "],\"next_cursor\":\"mas\"}");
        mvc.perform(get("/api/bandeja/pendientes").param("muestra", "3"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(100)).andExpect(jsonPath("$.hayMas").value(true))
                .andExpect(jsonPath("$.items.length()").value(3));
        assertThat(ultima().query()).containsEntry("pending", "true").containsEntry("limit", "100")
                .containsEntry("account_id", CUENTA.toString());
        responde("GET /v1/conversaciones", 200, "{\"items\":[" + resumen("51999000301", "PENDIENTE_HUMANO", null) + "],\"next_cursor\":null}");
        mvc.perform(get("/api/bandeja/pendientes"))
                .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.hayMas").value(false))
                .andExpect(jsonPath("$.items.length()").value(1));
    }

    @Test
    void elEstadoSeRecuerdaTreintaSegundos() throws Exception {
        responde("GET /v1/cuentas", 200, "{\"items\":[{\"account_id\":\"" + CUENTA + "\",\"ambito\":\"renaser\",\"proveedor\":\"meta\","
                + "\"cuenta_externa\":\"111\",\"phase\":\"NUEVO\",\"paused\":true,\"revision\":2}],\"next_cursor\":null}");
        mvc.perform(get("/api/bandeja/estado")).andExpect(status().isOk())
                .andExpect(jsonPath("$.disponible").value(true)).andExpect(jsonPath("$.botPausado").value(true))
                .andExpect(jsonPath("$.fase").value("NUEVO"));
        long llamadas = RECIBIDAS.stream().filter(r -> r.ruta().equals("/v1/cuentas")).count();
        mvc.perform(get("/api/bandeja/estado")).andExpect(status().isOk());
        assertThat(RECIBIDAS.stream().filter(r -> r.ruta().equals("/v1/cuentas")).count()).isEqualTo(llamadas);
    }

    @Test
    void losSeguimientosDeUnContactoSeBuscanPorSuTelefono() throws Exception {
        asistente("+51999000401", "Luis Prueba");
        // La búsqueda del bot es por «contiene»: el CRM se queda con el número exacto.
        String conv = "{\"items\":[" + resumen("519990004011", "AUTOMATICA", null) + ","
                + resumen(CONV, "51999000401", "AUTOMATICA", null) + "],\"next_cursor\":null}";
        responde("GET /v1/conversaciones", 200, conv);
        responde("GET /v1/seguimientos", 200, "{\"items\":[{\"id\":\"" + UUID.randomUUID() + "\",\"conversation_id\":\"" + CONV
                + "\",\"responsable\":\"" + OTRO + "\",\"estado\":\"ASIGNADA\",\"revision\":2}],\"next_cursor\":null}");
        UUID contacto = IndiceContactos.idDe("+51999000401");
        mvc.perform(get("/api/bandeja/seguimientos").param("contacto", contacto.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.conversation_id").value(CONV.toString()))
                .andExpect(jsonPath("$.items[0].responsable_tipo").value("OTRA_PERSONA"));
        Recibida r = ultima();
        assertThat(r.ruta()).isEqualTo("/v1/seguimientos");
        assertThat(r.query()).containsEntry("conversation_id", CONV.toString()).containsEntry("abiertos", "true")
                .containsEntry("account_id", CUENTA.toString());
        Map<String, String> busqueda = new HashMap<>(RECIBIDAS.stream().filter(x -> x.ruta().equals("/v1/conversaciones"))
                .findFirst().orElseThrow().query());
        assertThat(busqueda).containsEntry("search", "51999000401");

        // Un contacto que el CRM no conoce: sin conversación y sin llamar al bot.
        RECIBIDAS.clear();
        JsonNode vacia = cuerpo(mvc.perform(get("/api/bandeja/seguimientos").param("contacto", UUID.randomUUID().toString()))
                .andExpect(status().isOk()));
        assertThat(vacia.path("items")).isEmpty();
        assertThat(vacia.path("conversation_id").isNull()).isTrue();
        assertThat(RECIBIDAS).isEmpty();
    }

    // ------------------------------------------------------------------ calendario de contacto (spec 012, T033)

    static final String CALENDARIO = "{\"zona\":\"America/Lima\",\"hora_inicio\":\"08:00\",\"hora_fin\":\"20:00\","
            + "\"tope_comercial_dia\":1,\"tope_comercial_semana\":3,\"tope_transaccional_dia\":3,\"revision\":4}";

    @Test
    void elCalendarioSeLeeConLaCuentaDelCrm() throws Exception {
        responde("GET /v1/calendario", 200, CALENDARIO);
        mvc.perform(get("/api/bandeja/calendario").param("account_id", OTRO.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(4))
                .andExpect(jsonPath("$.hora_fin").value("20:00")).andExpect(header().string("Cache-Control", "no-store"));
        Recibida r = ultima();
        assertThat(r.metodo()).isEqualTo("GET");
        assertThat(r.autorizacion()).isEqualTo("Bearer " + TOKEN);
        // El navegador no elige la cuenta.
        assertThat(r.query()).containsEntry("account_id", CUENTA.toString());
    }

    @Test
    void cambiarElCalendarioPasaSoloLoSuyoYTraduceLosErrores() throws Exception {
        responde("PUT /v1/calendario", 200, CALENDARIO.replace("\"revision\":4", "\"revision\":5"));
        mvc.perform(put("/api/bandeja/calendario").header("Idempotency-Key", "clave-calendario")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expected_revision\":4,\"hora_fin\":\"21:00\",\"tope_comercial_dia\":2,\"account_id\":\""
                                + OTRO + "\",\"operador_id\":\"" + OTRO + "\",\"extra\":1}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(5));
        Recibida r = ultima();
        assertThat(r.metodo()).isEqualTo("PUT");
        assertThat(r.clave()).isEqualTo("clave-calendario");
        assertThat(r.query()).containsEntry("account_id", CUENTA.toString());
        assertThat(json.readTree(r.cuerpo())).isEqualTo(json.readTree(
                "{\"expected_revision\":4,\"hora_fin\":\"21:00\",\"tope_comercial_dia\":2}"));

        // Otra persona cambió antes: el código del bot llega a la consola.
        responde("PUT /v1/calendario", 409, "{\"code\":\"revision_obsoleta\",\"message\":\"El calendario cambió\"}");
        mvc.perform(put("/api/bandeja/calendario").header("Idempotency-Key", "otra").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expected_revision\":3}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("revision_obsoleta"));
        // La credencial sin policy:write: es un problema de configuración, no de la persona, y nunca 401.
        responde("PUT /v1/calendario", 403, "{\"code\":\"scope_insuficiente\",\"message\":\"falta policy:write\"}");
        mvc.perform(put("/api/bandeja/calendario").header("Idempotency-Key", "sin-permiso").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expected_revision\":4}"))
                .andExpect(status().isBadGateway()).andExpect(jsonPath("$.code").value("bandeja_credencial"));
        mvc.perform(put("/api/bandeja/calendario").header("Idempotency-Key", "mal").contentType(MediaType.APPLICATION_JSON)
                .content("[1]")).andExpect(status().isUnprocessableEntity());
    }

    @Test
    void lasDecisionesDeUnContactoSeBuscanPorSuTelefono() throws Exception {
        asistente("+51999000501", "Rosa Prueba");
        responde("GET /v1/conversaciones", 200, "{\"items\":[" + resumen(CONV, "51999000501", "AUTOMATICA", null) + "],\"next_cursor\":null}");
        responde("GET /v1/calendario/decisiones", 200, "{\"items\":[{\"id\":\"" + UUID.randomUUID()
                + "\",\"clase\":\"COMERCIAL\",\"decision\":\"SUPRIMIDO\",\"motivo\":\"calendario_tope_persona\"}],\"next_cursor\":null}");
        mvc.perform(get("/api/bandeja/calendario/decisiones").param("contacto", IndiceContactos.idDe("+51999000501").toString())
                        .param("cursor", "abc"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].motivo").value("calendario_tope_persona"));
        Recibida r = ultima();
        assertThat(r.ruta()).isEqualTo("/v1/calendario/decisiones");
        assertThat(r.query()).containsEntry("conversation_id", CONV.toString()).containsEntry("cursor", "abc")
                .containsEntry("account_id", CUENTA.toString());

        // Un contacto que el CRM no conoce: sin lista y sin llamar al bot.
        RECIBIDAS.clear();
        JsonNode vacia = cuerpo(mvc.perform(get("/api/bandeja/calendario/decisiones").param("contacto", UUID.randomUUID().toString()))
                .andExpect(status().isOk()));
        assertThat(vacia.path("items")).isEmpty();
        assertThat(RECIBIDAS).isEmpty();
        mvc.perform(get("/api/bandeja/calendario/decisiones")).andExpect(status().isBadRequest());
    }

    /** specs/014, T043: {@code canal}, {@code red} y {@code origen} son opcionales y solo salen con red. */
    @Test
    void laRedYDeDondeVinoSonOpcionales() throws Exception {
        UUID cuenta = UUID.randomUUID();
        Timestamp ahora = Timestamp.from(Instant.now());
        try {
            jdbc.sql("""
                    insert into crm.red_cuenta (id, red, id_externo, usuario, estado, limites, activa, sondeo, revision,
                    tombstone, webhook_suscrito, created_at, updated_at)
                    values (?, 'INSTAGRAM', '1784', 'renaser.consulting', 'ACTIVA', '{}', false, false, 1, false, false, ?, ?)""")
                    .params(cuenta, ahora, ahora).update();
            jdbc.sql("""
                    insert into crm.contacto_red (id, red, cuenta_id, id_externo_hash, usuario, publicacion_externa, etiquetas,
                    telefono_normalizado, metodo_vinculo, vinculado_en, primera_vez, ultima_vez)
                    values (?, 'INSTAGRAM', ?, 'hash', 'persona', '1800', ARRAY['catalogo'], '+51999000701', 'CODIGO_WHATSAPP', ?, ?, ?)""")
                    .params(UUID.randomUUID(), cuenta, ahora, ahora, ahora).update();
            String deInstagram = resumen("ig-alfanumerico-77", "AUTOMATICA", null)
                    .replace("\"interlocutor\"", "\"canal\":\"instagram\",\"interlocutor\"");
            responde("GET /v1/conversaciones", 200, "{\"items\":[" + resumen("51999000701", "TOMADA", CONSOLA) + ","
                    + resumen("51999000702", "TOMADA", CONSOLA) + "," + deInstagram + "],\"next_cursor\":null}");

            JsonNode items = cuerpo(mvc.perform(get("/api/bandeja/conversaciones")).andExpect(status().isOk())).path("items");

            JsonNode vinculada = items.get(0);
            assertThat(vinculada.path("red").asString()).isEqualTo("INSTAGRAM");
            assertThat(vinculada.path("origen").path("usuario").asString()).isEqualTo("renaser.consulting");
            assertThat(vinculada.path("origen").path("publicacionExterna").asString()).isEqualTo("1800");
            assertThat(vinculada.path("canal").isNull()).isTrue();
            JsonNode comun = items.get(1);
            assertThat(comun.path("red").isNull()).isTrue();
            assertThat(comun.path("origen").isNull()).isTrue();
            JsonNode deRed = items.get(2);
            assertThat(deRed.path("canal").asString()).isEqualTo("instagram");
            assertThat(deRed.path("red").asString()).isEqualTo("INSTAGRAM");
            assertThat(deRed.path("origen").isNull()).isTrue();
        } finally {
            jdbc.sql("delete from crm.contacto_red").update();
            jdbc.sql("delete from crm.red_cuenta").update();
        }
    }

    /** Cierre de la 014: el filtro de red se hace en el servidor (lo pide el CRM al bot) y por defecto se ven todos los canales. */
    @Test
    void elFiltroDeRedViajaAlBot() throws Exception {
        mvc.perform(get("/api/bandeja/conversaciones")).andExpect(status().isOk());
        assertThat(ultima().query()).containsEntry("canal", "todos");
        mvc.perform(get("/api/bandeja/conversaciones").param("red", "INSTAGRAM")).andExpect(status().isOk());
        assertThat(ultima().query()).containsEntry("canal", "instagram");
        mvc.perform(get("/api/bandeja/conversaciones").param("red", "facebook")).andExpect(status().isOk());
        assertThat(ultima().query()).containsEntry("canal", "messenger");
        mvc.perform(get("/api/bandeja/conversaciones").param("red", "MARTE")).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("red_invalida"));
        mvc.perform(get("/api/bandeja/pendientes")).andExpect(status().isOk());
        assertThat(ultima().query()).containsEntry("canal", "todos");
    }

    /** El filtro «Cuenta»: viaja al bot como cuenta_red, solo con Instagram o Facebook, y los totales vuelven a la consola. */
    @Test
    void filtraPorNumeroDeWhatsAppYEtiquetaCadaChatConSuNumero() throws Exception {
        UUID kelin = UUID.fromString("0199aabc-0000-7000-8000-0000000000d9");
        responde("GET /v1/numeros", 200, """
                {"items":[{"id":"%s","nombre":"Renaser","numero_visible":"51928439930","proposito":"EVENTOS","estado":"ACTIVO","principal":true,"coexistencia":false,"revision":1},
                          {"id":"%s","nombre":"Kelin Merma","numero_visible":"51969485100","proposito":"EVENTOS","estado":"ACTIVO","principal":false,"coexistencia":true,"revision":2}]}
                """.formatted(CUENTA, kelin));
        responde("GET /v1/conversaciones", 200, "{\"items\":[" + resumen("51999000201", "AUTOMATICA", null) + ","
                + resumen("51999000202", "AUTOMATICA", null).replace(CUENTA.toString(), kelin.toString())
                + "],\"next_cursor\":null}");

        // Sin cuenta: todos los números, y cada chat dice a cuál le escribieron.
        JsonNode todos = cuerpo(mvc.perform(get("/api/bandeja/conversaciones")).andExpect(status().isOk()));
        assertThat(todos.path("items").get(0).path("cuentaId").asString()).isEqualTo(CUENTA.toString());
        assertThat(todos.path("items").get(0).path("numeroVisible").asString()).isEqualTo("51928439930");
        assertThat(todos.path("items").get(1).path("cuentaId").asString()).isEqualTo(kelin.toString());
        assertThat(todos.path("items").get(1).path("numeroVisible").asString()).isEqualTo("51969485100");
        assertThat(ultima().query()).containsEntry("canal", "todos").doesNotContainKey("cuenta_red");

        // Con cuenta: el bot filtra por ese número; el CRM solo pasa el id.
        mvc.perform(get("/api/bandeja/conversaciones").param("cuenta", kelin.toString())).andExpect(status().isOk());
        assertThat(ultima().query()).containsEntry("canal", "whatsapp").containsEntry("cuenta_red", kelin.toString());
        mvc.perform(get("/api/bandeja/conversaciones").param("red", "WHATSAPP").param("cuenta", kelin.toString()))
                .andExpect(status().isOk());
        assertThat(ultima().query()).containsEntry("canal", "whatsapp").containsEntry("cuenta_red", kelin.toString());
    }

    @Test
    void elFiltroPorCuentaViajaAlBotYLosTotalesVuelven() throws Exception {
        UUID ig = UUID.fromString("0199aabc-0000-7000-8000-0000000000f1");
        responde("GET /v1/conversaciones", 200,
                "{\"items\":[],\"next_cursor\":null,\"total\":0,\"total_en_todas\":7}");
        JsonNode cuerpo = cuerpo(mvc.perform(get("/api/bandeja/conversaciones").param("red", "INSTAGRAM")
                .param("cuenta", ig.toString())).andExpect(status().isOk()));
        assertThat(ultima().query()).containsEntry("canal", "instagram").containsEntry("cuenta_red", ig.toString());
        assertThat(cuerpo.path("total").asInt()).isZero();
        assertThat(cuerpo.path("total_en_todas").asInt()).isEqualTo(7);
        mvc.perform(get("/api/bandeja/conversaciones").param("red", "facebook").param("cuenta", ig.toString()))
                .andExpect(status().isOk());
        assertThat(ultima().query()).containsEntry("canal", "messenger").containsEntry("cuenta_red", ig.toString());
        // Con otra red (TikTok no tiene cuentas), una cuenta no tiene sentido: se dice en llano y no se llama al bot.
        // Sin red o con WhatsApp, la cuenta es un número de WhatsApp (spec 025): ver filtraPorNumeroDeWhatsAppYEtiquetaCadaChatConSuNumero.
        RECIBIDAS.clear();
        mvc.perform(get("/api/bandeja/conversaciones").param("red", "TIKTOK").param("cuenta", ig.toString()))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("cuenta_sin_red"));
        mvc.perform(get("/api/bandeja/conversaciones").param("red", "INSTAGRAM").param("cuenta", "no-es-uuid"))
                .andExpect(status().isBadRequest());
        assertThat(RECIBIDAS).isEmpty();
    }

    /** El nombre público, el estado «importada» y la ventana humana del bot llegan a la consola tal cual. */
    @Test
    void elNombreLaImportadaYLaVentanaPasanTalCual() throws Exception {
        UUID conv = UUID.fromString("0199aabc-0000-7000-8000-0000000000d1");
        String item = ("{\"conversation_id\":\"%s\",\"account_id\":\"%s\",\"state\":\"AUTOMATICA\",\"revision\":2,"
                + "\"pending\":false,\"window_until\":\"2026-10-17T10:00:00Z\",\"interlocutor\":\"messenger:5001\","
                + "\"operador_id\":null,\"last_activity\":null,\"canal\":\"messenger\",\"nombre\":\"Rosa Quispe\","
                + "\"importada\":true}").formatted(conv, CUENTA);
        responde("GET /v1/conversaciones", 200, "{\"items\":[" + item + "],\"next_cursor\":null}");
        mvc.perform(get("/api/bandeja/conversaciones").param("red", "FACEBOOK")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].nombre").value("Rosa Quispe"))
                .andExpect(jsonPath("$.items[0].importada").value(true))
                .andExpect(jsonPath("$.items[0].state").value("AUTOMATICA"))
                .andExpect(jsonPath("$.items[0].window_until").value("2026-10-17T10:00:00Z"));
    }

    /** El selector «Cuenta» lista solo las cuentas de Instagram y Facebook con su @usuario, ordenadas. */
    @Test
    void listaLasCuentasDeRedesConectadas() throws Exception {
        responde("GET /v1/cuentas", 200, ("{\"items\":["
                + "{\"account_id\":\"%s\",\"proveedor\":\"whatsapp\",\"usuario\":null},"
                + "{\"account_id\":\"0199aabc-0000-7000-8000-0000000000a2\",\"proveedor\":\"messenger\",\"usuario\":\"escuela_renaser\"},"
                + "{\"account_id\":\"0199aabc-0000-7000-8000-0000000000a3\",\"proveedor\":\"instagram\",\"usuario\":\"@kelin.merma\"},"
                + "{\"account_id\":\"0199aabc-0000-7000-8000-0000000000a4\",\"proveedor\":\"instagram\",\"usuario\":\"escuela_renaser\"},"
                + "{\"account_id\":\"0199aabc-0000-7000-8000-0000000000a5\",\"proveedor\":\"instagram\",\"usuario\":null}"
                + "],\"next_cursor\":null}").formatted(CUENTA));
        mvc.perform(get("/api/bandeja/cuentas-de-redes")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(3))
                .andExpect(jsonPath("$.items[0].red").value("FACEBOOK"))
                .andExpect(jsonPath("$.items[0].usuario").value("escuela_renaser"))
                .andExpect(jsonPath("$.items[1].red").value("INSTAGRAM"))
                .andExpect(jsonPath("$.items[1].usuario").value("escuela_renaser"))
                .andExpect(jsonPath("$.items[2].usuario").value("kelin.merma"))
                .andExpect(jsonPath("$.items[2].id").value("0199aabc-0000-7000-8000-0000000000a3"));
    }

    /** Una conversación de una red se contesta desde la cuenta del bot a la que pertenece, no desde la de WhatsApp. */
    @Test
    void respondeDesdeLaCuentaDeLaConversacion() throws Exception {
        UUID cuentaIg = UUID.fromString("0199aabc-0000-7000-8000-0000000000e1");
        UUID conv = UUID.fromString("0199aabc-0000-7000-8000-0000000000e2");
        String deRed = ("{\"conversation_id\":\"%s\",\"account_id\":\"%s\",\"state\":\"TOMADA\",\"revision\":3,\"pending\":false,"
                + "\"window_until\":null,\"interlocutor\":\"instagram:9001\",\"operador_id\":null,\"last_activity\":null,"
                + "\"canal\":\"instagram\",\"usuario\":\"rosa_ig\"}").formatted(conv, cuentaIg);
        responde("GET /v1/conversaciones", 200, "{\"items\":[" + deRed + "],\"next_cursor\":null}");
        JsonNode item = cuerpo(mvc.perform(get("/api/bandeja/conversaciones")).andExpect(status().isOk())).path("items").get(0);
        assertThat(item.path("usuario").asString()).isEqualTo("rosa_ig");
        assertThat(item.path("contacto").isNull()).isTrue(); // no es un teléfono: no se busca contacto

        responde("POST /v1/conversaciones/" + conv + "/mensajes", 202, "{\"execution\":\"PENDIENTE\"}");
        mvc.perform(post("/api/bandeja/conversaciones/" + conv + "/mensajes").header("Idempotency-Key", "k-red")
                .contentType(MediaType.APPLICATION_JSON).content("{\"content\":{\"type\":\"text\",\"body\":\"hola\"}}"))
                .andExpect(status().isAccepted());
        assertThat(json.readTree(ultima().cuerpo()).path("account_id").asString()).isEqualTo(cuentaIg.toString());
    }

    // ------------------------------------------------------------------ como WhatsApp (spec 052)

    @Test
    void buscarPorNombreLlevaAlBotLosTelefonosDelCrm() throws Exception {
        asistente("+51999000101", "José Núñez");
        asistente("+51999000102", "Rosa Prueba");
        mvc.perform(get("/api/bandeja/conversaciones").param("search", "  jose nun").param("postulantes", "todos")
                .param("archivadas", "false").param("noLeidas", "true")).andExpect(status().isOk());
        assertThat(ultima().query()).containsEntry("telefonos", "51999000101").containsEntry("postulantes", "todos")
                .containsEntry("archivadas", "false").containsEntry("no_leidas", "true");
        // Un teléfono, o un nombre que nadie tiene: no hay nada que añadir. Un % es texto, no un comodín.
        for (String otro : List.of("+51 999-000 101", "zacarias", "%a")) {
            mvc.perform(get("/api/bandeja/conversaciones").param("search", otro)).andExpect(status().isOk());
            assertThat(ultima().query()).doesNotContainKey("telefonos");
        }
    }

    @Test
    void laListaTraeElUltimoMensajeYLosGlobos() throws Exception {
        String item = resumen("51999000101", "AUTOMATICA", null).replaceFirst("\\{", """
                {"no_leidos":2,"archivada":false,"fijada":true,"marcada_no_leida":false,
                 "ultimo_mensaje":{"message_id":"x","direction":"ENTRANTE","content":{"type":"text","body":"hola"}},""");
        responde("GET /v1/conversaciones", 200, """
                {"items":[%s],"next_cursor":null,"total":1,"total_en_todas":1,"archivadas_total":4,
                 "no_leidas_por_cuenta":[{"account_id":"%s","no_leidas":3,"esperan":1}]}""".formatted(item, CUENTA));
        JsonNode r = cuerpo(mvc.perform(get("/api/bandeja/conversaciones")).andExpect(status().isOk()));
        assertThat(r.path("archivadas_total").asInt()).isEqualTo(4);
        assertThat(r.path("no_leidas_por_cuenta").get(0).path("cuentaId").asString()).isEqualTo(CUENTA.toString());
        assertThat(r.path("no_leidas_por_cuenta").get(0).path("no_leidas").asInt()).isEqualTo(3);
        assertThat(r.path("no_leidas_por_cuenta").get(0).path("esperan").asInt()).isEqualTo(1);
        JsonNode c = r.path("items").get(0);
        assertThat(c.path("no_leidos").asInt()).isEqualTo(2);
        assertThat(c.path("ultimo_mensaje").path("content").path("body").asString()).isEqualTo("hola");
    }

    @Test
    void marcarPasaSoloLasMarcas() throws Exception {
        responde("PATCH /v1/conversaciones/" + CONV + "/marcas", 200, "{\"no_leidos\":0,\"archivada\":true}");
        mvc.perform(patch("/api/bandeja/conversaciones/" + CONV + "/marcas").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"leida\":true,\"hasta\":7,\"archivada\":true,\"actor\":\"otro\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.archivada").value(true));
        assertThat(ultima().cuerpo()).isEqualTo("{\"leida\":true,\"hasta\":7,\"archivada\":true}");
    }

    @Test
    void lasPlantillasSonLasDelNumeroDelChat() throws Exception {
        mvc.perform(get("/api/bandeja/plantillas").param("cuenta", OTRO.toString())).andExpect(status().isOk());
        assertThat(ultima().query()).containsEntry("account_id", OTRO.toString());
        mvc.perform(get("/api/bandeja/plantillas")).andExpect(status().isOk());
        assertThat(ultima().query()).containsEntry("account_id", CUENTA.toString());
    }

    @Test
    @DisplayName("seguir sin esperar (spec 053): en nombre de la consola, con el código del bot, y con uno anterior un aviso claro")
    void seguirSinEsperar() throws Exception {
        UUID mensaje = UUID.fromString("0199aabc-0000-7000-8000-0000000000d9");
        String ruta = "/conversaciones/" + CONV + "/mensajes/" + mensaje + "/seguir";
        responde("POST /v1" + ruta, 200, "{\"envio_id\":\"e\",\"execution\":\"INCIERTO\",\"reason\":\"seguir_sin_esperar\",\"revision\":4}");
        mvc.perform(post("/api/bandeja" + ruta)).andExpect(status().isOk()).andExpect(jsonPath("$.execution").value("INCIERTO"));
        assertThat(json.readTree(RECIBIDAS.getLast().cuerpo()).path("operador_id").asString()).isEqualTo(CONSOLA.toString());

        responde("POST /v1" + ruta, 409, "{\"code\":\"envio_reciente\",\"message\":\"espere\"}");
        mvc.perform(post("/api/bandeja" + ruta)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("envio_reciente"));
        responde("POST /v1" + ruta, 403, "{\"code\":\"responsable_ajeno\",\"message\":\"x\"}");
        mvc.perform(post("/api/bandeja" + ruta)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("responsable_ajeno"));

        responde("POST /v1" + ruta, 404, "{\"detail\":\"Not Found\"}");
        mvc.perform(post("/api/bandeja" + ruta)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("bot_sin_seguir"));
    }
}
