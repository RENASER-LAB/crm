package com.renaser.crm.renaser_crm.conversationclient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.CredencialRechazada;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.NoDisponible;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.Respuesta;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** T010: el cliente de la bandeja contra un bot falso en loopback, y la bandeja falsa de {@code dev}. */
class BandejaConversacionTest {
    static final UUID CUENTA = UUID.fromString("0199aabc-0000-7000-8000-0000000000c1");
    static final UUID CONSOLA = UUID.fromString("0199aabc-0000-7000-8000-0000000000c2");
    static final String TOKEN = "credencial-ficticia-de-la-consola";

    record Recibida(String metodo, String ruta, String query, Map<String, String> cabeceras, String cuerpo) { }

    final ObjectMapper json = JsonMapper.builder().build();
    final List<Recibida> recibidas = new CopyOnWriteArrayList<>();
    volatile int status = 200;
    volatile String respuesta = "{\"items\":[],\"next_cursor\":null}";
    volatile long demoraMs;
    volatile String location;
    HttpServer servidor;

    @BeforeEach
    void iniciar() throws IOException {
        servidor = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        servidor.createContext("/", e -> {
            var cabeceras = new HashMap<String, String>();
            e.getRequestHeaders().forEach((k, v) -> cabeceras.put(k.toLowerCase(), v.getFirst()));
            recibidas.add(new Recibida(e.getRequestMethod(), e.getRequestURI().getPath(), e.getRequestURI().getRawQuery(),
                    cabeceras, new String(e.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            try {
                Thread.sleep(demoraMs);
            } catch (InterruptedException ignorado) {
                Thread.currentThread().interrupt();
            }
            if (location != null) e.getResponseHeaders().add("Location", location);
            byte[] b = respuesta.getBytes(StandardCharsets.UTF_8);
            e.getResponseHeaders().add("Content-Type", "application/json");
            e.sendResponseHeaders(status, b.length == 0 ? -1 : b.length);
            if (b.length > 0) e.getResponseBody().write(b);
            e.close();
        });
        servidor.start();
    }

    @AfterEach
    void parar() {
        servidor.stop(0);
    }

    String url() {
        return "http://127.0.0.1:" + servidor.getAddress().getPort();
    }

    BandejaConversacion.Http cliente() {
        return new BandejaConversacion.Http(url(), TOKEN, Duration.ofMillis(800), CUENTA, CONSOLA, json);
    }

    void responde(int estado, String cuerpo) {
        status = estado;
        respuesta = cuerpo;
    }

    @Test
    void mandaLaCredencialLaCuentaYLaClaveDeIdempotencia() {
        var http = cliente();
        http.conversaciones(CUENTA, Map.of("pending", "true", "search", "51 999", "limit", "100", "otro", "x"));
        Recibida r = recibidas.getLast();
        assertThat(r.metodo()).isEqualTo("GET");
        assertThat(r.ruta()).isEqualTo("/v1/conversaciones");
        assertThat(r.query()).isEqualTo("account_id=" + CUENTA + "&pending=true&search=51+999&limit=100");
        assertThat(r.cabeceras()).containsEntry("authorization", "Bearer " + TOKEN).doesNotContainKey("idempotency-key");

        responde(202, "{\"envio_id\":\"x\",\"execution\":\"PENDIENTE\"}");
        ObjectNode cuerpo = json.createObjectNode().put("origin", "MANUAL");
        Respuesta enviada = http.enviar(CONSOLA, cuerpo, "clave-1");
        assertThat(enviada.status()).isEqualTo(202);
        r = recibidas.getLast();
        assertThat(r.metodo()).isEqualTo("POST");
        assertThat(r.ruta()).isEqualTo("/v1/conversaciones/" + CONSOLA + "/mensajes");
        assertThat(r.cabeceras()).containsEntry("idempotency-key", "clave-1").containsEntry("content-type", "application/json");
        assertThat(r.cuerpo()).isEqualTo("{\"origin\":\"MANUAL\"}");

        responde(200, "{}");
        http.cambiarSeguimiento(CUENTA, cuerpo, "clave-2");
        assertThat(recibidas.getLast().metodo()).isEqualTo("PATCH");
        http.seguimientos(CUENTA, CONSOLA, true, null, null);
        assertThat(recibidas.getLast().query()).isEqualTo("account_id=" + CUENTA + "&conversation_id=" + CONSOLA + "&abiertos=true");
        http.plantillas(CUENTA);
        assertThat(recibidas.getLast().ruta()).isEqualTo("/v1/plantillas");
        http.metricas(CUENTA, "2026-10-01T00:00:00Z", "2026-10-14T00:00:00Z");
        assertThat(recibidas.getLast().query()).contains("desde=2026-10-01T00%3A00%3A00Z");
    }

    @Test
    void distingueCredencialDominioYCaida() {
        var http = cliente();
        responde(401, "{\"code\":\"credencial_invalida\"}");
        assertThatThrownBy(http::cuentas).isInstanceOf(CredencialRechazada.class);
        responde(403, "{\"code\":\"fuera_de_ambito\"}");
        assertThatThrownBy(http::cuentas).isInstanceOf(CredencialRechazada.class);
        responde(403, "");
        assertThatThrownBy(http::cuentas).isInstanceOf(CredencialRechazada.class);
        // Los 403 de la conversación son de dominio: pasan con su código.
        responde(403, "{\"code\":\"operador_no_responsable\",\"message\":\"Primero tome la conversación\"}");
        assertThat(http.enviar(CONSOLA, json.createObjectNode(), "k").codigo()).isEqualTo("operador_no_responsable");
        responde(409, "{\"code\":\"revision_obsoleta\"}");
        Respuesta conflicto = http.atencion(CONSOLA, json.createObjectNode(), "k");
        assertThat(conflicto.ok()).isFalse();
        assertThat(conflicto.status()).isEqualTo(409);
        assertThat(conflicto.codigo()).isEqualTo("revision_obsoleta");
        responde(429, "{\"code\":\"tope\"}");
        assertThat(http.cuentas().status()).isEqualTo(429);
        responde(503, "{\"code\":\"persistencia_no_disponible\"}");
        assertThatThrownBy(http::cuentas).isInstanceOf(NoDisponible.class);
        responde(500, "boom");
        assertThatThrownBy(http::cuentas).isInstanceOf(NoDisponible.class);
        responde(200, "<html>no es json</html>");
        assertThatThrownBy(http::cuentas).isInstanceOf(NoDisponible.class);
    }

    @Test
    void noSigueRedireccionesNiEsperaDeMas() {
        var http = cliente();
        responde(302, "");
        location = "https://otro.ejemplo/v1/cuentas";
        assertThatThrownBy(http::cuentas).isInstanceOf(NoDisponible.class);
        assertThat(recibidas).hasSize(1);
        location = null;
        responde(200, "{}");
        demoraMs = 2_000;
        long inicio = System.nanoTime();
        assertThatThrownBy(http::cuentas).isInstanceOf(NoDisponible.class).hasMessageNotContaining(TOKEN);
        assertThat(Duration.ofNanos(System.nanoTime() - inicio)).isLessThan(Duration.ofMillis(1_900));
    }

    @Test
    void sinBotEsNoDisponible() throws IOException {
        int libre;
        try (var s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            libre = s.getLocalPort();
        }
        var http = new BandejaConversacion.Http("http://127.0.0.1:" + libre, TOKEN, Duration.ofMillis(500), CUENTA, CONSOLA, json);
        assertThatThrownBy(http::cuentas).isInstanceOf(NoDisponible.class);
    }

    @Test
    void soloHttpsSalvoLoopbackYSoloElOrigen() {
        Duration t = Duration.ofSeconds(3);
        assertThatThrownBy(() -> new BandejaConversacion.Http("http://bot.ejemplo", TOKEN, t, CUENTA, CONSOLA, json))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BandejaConversacion.Http("https://bot.ejemplo/v1", TOKEN, t, CUENTA, CONSOLA, json))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BandejaConversacion.Http("https://u:p@bot.ejemplo", TOKEN, t, CUENTA, CONSOLA, json))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BandejaConversacion.Http("https://bot.ejemplo", " ", t, CUENTA, CONSOLA, json))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BandejaConversacion.Http("https://bot.ejemplo", TOKEN, Duration.ofSeconds(11), CUENTA, CONSOLA, json))
                .isInstanceOf(IllegalArgumentException.class);
        // Sin cuenta ni operador: se le preguntan al bot en la primera llamada.
        assertThat(new BandejaConversacion.Http("https://bot.ejemplo", TOKEN, t, null, null, json)).isNotNull();
        assertThat(new BandejaConversacion.Http("https://bot.ejemplo/", TOKEN, t, CUENTA, CONSOLA, json).cuenta()).isEqualTo(CUENTA);
        assertThat(new BandejaConversacion.Http("http://localhost:8010", TOKEN, t, CUENTA, CONSOLA, json).operador()).isEqualTo(CONSOLA);
    }

    @Test
    void propiedadesValidanYNoImprimenLaCredencial() {
        new BandejaPropiedades(null, null, null, null, 3000).validar();
        assertThatThrownBy(() -> new BandejaPropiedades(true, TOKEN, CONSOLA, CUENTA, 20_000).validar())
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new BandejaPropiedades(true, TOKEN, CONSOLA, CUENTA, 3000).toString()).doesNotContain(TOKEN);
        assertThat(new BandejaPropiedades(null, null, null, null, 3000).credencial("de-envios")).isEqualTo("de-envios");
        assertThat(new BandejaPropiedades(null, TOKEN, null, null, 3000).credencial("de-envios")).isEqualTo(TOKEN);
    }

    @Test
    void seEnciendeSolaConLaConexionDeLosEnvios() {
        var config = new BandejaConversacion.Configuracion();
        Clock reloj = Clock.systemUTC();
        var porDefecto = new BandejaPropiedades(null, null, null, null, 3000);
        var apagada = new BandejaPropiedades(false, null, null, null, 3000);
        var dev = new MockEnvironment();
        dev.setActiveProfiles("dev");
        var prod = new MockEnvironment();
        // Con la dirección y la credencial de los envíos: la real, en dev y fuera de dev.
        assertThat(config.bandejaConversacion(porDefecto, prod, json, reloj, url(), TOKEN)).isInstanceOf(BandejaConversacion.Http.class);
        assertThat(config.bandejaConversacion(porDefecto, dev, json, reloj, url(), TOKEN)).isInstanceOf(BandejaConversacion.Http.class);
        // El interruptor la apaga aunque haya conexión.
        assertThat(config.bandejaConversacion(apagada, prod, json, reloj, url(), TOKEN)).isInstanceOf(BandejaConversacion.Apagada.class);
        // Sin conexión: la falsa en dev, «no disponible» fuera de dev.
        assertThat(config.bandejaConversacion(porDefecto, dev, json, reloj, "", "")).isInstanceOf(BandejaFalsa.class);
        assertThat(config.bandejaConversacion(apagada, dev, json, reloj, "", "")).isInstanceOf(BandejaFalsa.class);
        BandejaConversacion sin = config.bandejaConversacion(porDefecto, prod, json, reloj, "https://bot.ejemplo", "");
        assertThat(sin).isInstanceOf(BandejaConversacion.Apagada.class);
        assertThatThrownBy(sin::cuentas).isInstanceOf(NoDisponible.class);
        // Exigida sin conexión: no arranca.
        assertThatThrownBy(() -> config.bandejaConversacion(new BandejaPropiedades(true, null, null, null, 3000), prod, json, reloj, url(), ""))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void preguntaAlBotLaCuentaYElOperadorUnaVez() {
        var http = new BandejaConversacion.Http(url(), TOKEN, Duration.ofMillis(800), null, null, json);
        responde(404, "{\"code\":\"consola_no_configurada\"}");
        assertThatThrownBy(http::cuenta).isInstanceOf(CredencialRechazada.class);
        responde(200, "{\"account_id\":\"" + CUENTA + "\",\"operador_id\":\"" + CONSOLA + "\",\"nombre\":\"Consola del equipo\"}");
        assertThat(http.cuenta()).isEqualTo(CUENTA);
        assertThat(http.operador()).isEqualTo(CONSOLA);
        assertThat(recibidas.getLast().ruta()).isEqualTo("/v1/consola");
        assertThat(recibidas.getLast().cabeceras()).containsEntry("authorization", "Bearer " + TOKEN);
        int llamadas = recibidas.size();
        http.cuenta();
        assertThat(recibidas).hasSize(llamadas);
        // Si el bot rechaza la credencial, la próxima vez se vuelve a preguntar.
        responde(401, "{\"code\":\"credencial_invalida\"}");
        assertThatThrownBy(http::cuentas).isInstanceOf(CredencialRechazada.class);
        responde(200, "{\"account_id\":\"" + CUENTA + "\",\"operador_id\":\"" + CONSOLA + "\",\"nombre\":\"x\"}");
        http.operador();
        assertThat(recibidas.getLast().ruta()).isEqualTo("/v1/consola");
        responde(200, "{\"account_id\":\"no-es-uuid\"}");
        var otra = new BandejaConversacion.Http(url(), TOKEN, Duration.ofMillis(800), null, null, json);
        assertThatThrownBy(otra::operador).isInstanceOf(NoDisponible.class);
    }

    // ------------------------------------------------------------------ bandeja falsa (dev)

    final Clock reloj = Clock.fixed(Instant.parse("2026-10-14T15:00:00Z"), ZoneOffset.UTC);

    BandejaFalsa falsa() {
        return new BandejaFalsa(new BandejaPropiedades(false, null, null, null, 3000), json, reloj);
    }

    JsonNode conversacion(BandejaFalsa f, String telefono) {
        for (JsonNode c : f.conversaciones(f.cuenta(), Map.of()).cuerpo().path("items")) {
            if (c.path("interlocutor").asString().equals(telefono)) return c;
        }
        throw new AssertionError(telefono);
    }

    ObjectNode tomar(JsonNode c, UUID operador) {
        return json.createObjectNode().put("action", "TOMAR").put("expected_revision", c.path("revision").asInt())
                .put("operador_id", operador.toString());
    }

    ObjectNode envio(BandejaFalsa f, JsonNode toma, JsonNode contenido) {
        ObjectNode s = json.createObjectNode().put("account_id", f.cuenta().toString()).put("origin", "MANUAL")
                .put("expected_revision", toma.path("revision").asInt());
        s.set("authorization_ref", toma.path("authorization_ref"));
        s.set("content", contenido);
        return s;
    }

    @Test
    void laFalsaAtiendeComoElBot() {
        BandejaFalsa f = falsa();
        assertThat(f.conversaciones(f.cuenta(), Map.of("pending", "true")).cuerpo().path("items")).hasSize(2);
        JsonNode c = conversacion(f, "51999000101");
        Respuesta toma = f.atencion(UUID.fromString(c.path("conversation_id").asString()), tomar(c, f.operador()), "t1");
        assertThat(toma.cuerpo().path("state").asString()).isEqualTo("TOMADA");
        assertThat(toma.cuerpo().path("authorization_ref").path("id").isString()).isTrue();
        assertThat(f.atencion(UUID.fromString(c.path("conversation_id").asString()), tomar(c, f.operador()), "t1"))
                .isEqualTo(toma);
        UUID id = UUID.fromString(c.path("conversation_id").asString());
        Respuesta enviada = f.enviar(id, envio(f, toma.cuerpo(), json.createObjectNode().put("type", "text").put("body", "Hola")), "e1");
        assertThat(enviada.status()).isEqualTo(202);
        assertThat(f.mensajes(id, null, 50).cuerpo().path("items").get(3).path("source").asString()).isEqualTo("MANUAL");
        // Ya la tiene otra persona.
        JsonNode ajena = conversacion(f, "51999000104");
        Respuesta otra = f.atencion(UUID.fromString(ajena.path("conversation_id").asString()), tomar(ajena, f.operador()), "t2");
        assertThat(otra.codigo()).isEqualTo("responsable_ajeno");
        // Fuera de su cuenta es credencial, como en el bot.
        assertThatThrownBy(() -> f.plantillas(UUID.randomUUID())).isInstanceOf(CredencialRechazada.class);
    }

    @Test
    void laFalsaFueraDeVentanaSoloAdmitePlantillas() {
        BandejaFalsa f = falsa();
        JsonNode c = conversacion(f, "51999000102");
        UUID id = UUID.fromString(c.path("conversation_id").asString());
        JsonNode toma = f.atencion(id, tomar(c, f.operador()), "t1").cuerpo();
        assertThat(toma.path("authorization_ref").isObject()).isTrue();
        Respuesta texto = f.enviar(id, envio(f, toma, json.createObjectNode().put("type", "text").put("body", "Hola")), "e1");
        assertThat(texto.codigo()).isEqualTo("ventana_cerrada");
        ObjectNode plantilla = json.createObjectNode().put("type", "template").put("name", "retomar_atencion").put("language", "es");
        plantilla.putObject("variables").put("1", "Rosa");
        assertThat(f.enviar(id, envio(f, toma, plantilla), "e2").status()).isEqualTo(202);
    }

    @Test
    void laFalsaLlevaSeguimientos() {
        BandejaFalsa f = falsa();
        JsonNode c = conversacion(f, "51999000103");
        ObjectNode nuevo = json.createObjectNode().put("source_operation_id", UUID.randomUUID().toString())
                .put("conversation_id", c.path("conversation_id").asString())
                .put("vencimiento", "2026-10-15T15:00:00Z").put("evidencia", "Llamar mañana");
        JsonNode t = f.crearSeguimiento(nuevo, "s1").cuerpo();
        assertThat(t.path("estado").asString()).isEqualTo("PENDIENTE");
        ObjectNode asignar = json.createObjectNode().put("expected_revision", 1).put("estado", "ASIGNADA")
                .put("responsable", f.operador().toString()).put("vencimiento", "2026-10-15T15:00:00Z");
        UUID tid = UUID.fromString(t.path("id").asString());
        assertThat(f.cambiarSeguimiento(tid, asignar, "s2").cuerpo().path("estado").asString()).isEqualTo("ASIGNADA");
        assertThat(f.cambiarSeguimiento(tid, asignar, "s3").codigo()).isEqualTo("revision_obsoleta");
        assertThat(f.seguimientos(f.cuenta(), UUID.fromString(c.path("conversation_id").asString()), true, null, null)
                .cuerpo().path("items")).hasSize(1);
        assertThat(f.metricas(f.cuenta(), null, null).cuerpo().path("total_cost").isNull()).isTrue();
    }
}
