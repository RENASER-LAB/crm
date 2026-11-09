package com.renaser.crm.renaser_crm.landingclient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * El cliente del generador de landings (specs/011, T045) contra un panel falso en un puerto libre: el pedido
 * lleva fechas, sede y precio como datos fijos, el avance se traduce a palabras y, si el panel no está
 * encendido, el motivo se entiende.
 */
class GeneradorLandingsTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private HttpServer servidor;
    private final List<String> rutas = new ArrayList<>();
    private final Map<String, String> cuerpos = new ConcurrentHashMap<>();
    private final Map<String, String> respuestas = new ConcurrentHashMap<>();
    private final Map<String, Integer> codigos = new ConcurrentHashMap<>();
    private final Map<String, Long> demoras = new ConcurrentHashMap<>();

    @BeforeEach
    void arrancar() throws IOException {
        servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servidor.createContext("/", intercambio -> {
            String clave = intercambio.getRequestMethod() + " " + intercambio.getRequestURI().getPath();
            rutas.add(clave);
            cuerpos.put(clave, new String(intercambio.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            long demora = demoras.getOrDefault(clave, 0L);
            if (demora > 0) {
                try {
                    Thread.sleep(demora);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            byte[] respuesta = respuestas.getOrDefault(clave, "{}").getBytes(StandardCharsets.UTF_8);
            intercambio.getResponseHeaders().add("content-type", "application/json");
            intercambio.sendResponseHeaders(codigos.getOrDefault(clave, 200), respuesta.length);
            intercambio.getResponseBody().write(respuesta);
            intercambio.close();
        });
        servidor.start();
    }

    @AfterEach
    void parar() {
        servidor.stop(0);
    }

    private GeneradorLandings cliente(String url) {
        return new GeneradorLandingsHttp(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build(), JSON,
                new GeneradorLandingsPropiedades("http", url, null, null, 2000, 0, null));
    }

    private String url() {
        return "http://127.0.0.1:" + servidor.getAddress().getPort();
    }

    private static GeneradorLandings.Pedido pedido(String acceso) {
        return new GeneradorLandings.Pedido(UUID.fromString("0192d3b4-0000-7000-8000-000000000001"),
                "Alquimia para crear riqueza", "Taller de dos días", "Ana Torres", "Facilitadora",
                List.of(new GeneradorLandings.Sesion("Arequipa", "Hotel Libertador", "Calle Bolívar 105",
                        "https://maps.app.goo.gl/abc", LocalDate.of(2026, 11, 20), LocalTime.of(18, 0),
                        LocalTime.of(21, 0), LocalTime.of(17, 30))),
                acceso, 40, "PAGO".equals(acceso) ? new BigDecimal("150.00") : null, "PEN",
                "PAGO".equals(acceso) ? "https://pay.hotmart.com/x" : null, "PRESENCIAL");
    }

    @Test
    @DisplayName("crea el trabajo con los datos de la campaña fijos y sigue su avance en palabras")
    void creaYSigue() {
        respuestas.put("POST /api/crm/landings", "{\"evento\":\"alquimia-aqp\",\"trabajo_id\":\"t-1\"}");
        respuestas.put("GET /api/trabajos/t-1", "{\"etapa\":\"disenando\",\"terminado\":false}");
        GeneradorLandings g = cliente(url());

        GeneradorLandings.Trabajo t = g.crear(pedido("PAGO"));
        GeneradorLandings.Avance a = g.avance(t.trabajoId());

        assertThat(t).isEqualTo(new GeneradorLandings.Trabajo("t-1", "alquimia-aqp"));
        assertThat(a.texto()).isEqualTo("Diseñando las páginas");
        assertThat(a.terminado()).isFalse();
        JsonNode enviado = JSON.readTree(cuerpos.get("POST /api/crm/landings"));
        assertThat(enviado.get("crm_variante_id").asString()).isEqualTo("0192d3b4-0000-7000-8000-000000000001");
        assertThat(enviado.get("acceso").asString()).isEqualTo("pagado");
        assertThat(enviado.get("quien_dirige").asString()).isEqualTo("Ana Torres");
        JsonNode sesion = enviado.get("sesiones").get(0);
        assertThat(sesion.get("fecha").asString()).isEqualTo("2026-11-20");
        assertThat(sesion.get("hora_inicio").asString()).isEqualTo("18:00");
        assertThat(sesion.get("hora_registro").asString()).isEqualTo("17:30");
        assertThat(sesion.get("lugar").asString()).isEqualTo("Hotel Libertador");
        assertThat(enviado.get("planes").get(0).get("precio").decimalValue()).isEqualByComparingTo("150");
        assertThat(enviado.get("planes").get(0).get("link_pago").asString()).isEqualTo("https://pay.hotmart.com/x");
    }

    @Test
    @DisplayName("un trabajo que falló dice por qué; al terminar bien se publica en su landing")
    void falloYPublicar() {
        respuestas.put("GET /api/trabajos/t-2", "{\"etapa\":\"fallo\",\"terminado\":true,\"causa\":\"Se acabó el saldo de la IA.\"}");
        GeneradorLandings g = cliente(url());

        GeneradorLandings.Avance a = g.avance("t-2");
        g.publicar(new GeneradorLandings.Trabajo("t-3", "alquimia-aqp"));

        assertThat(a.fallo()).isTrue();
        assertThat(a.causa()).isEqualTo("Se acabó el saldo de la IA.");
        assertThat(rutas).contains("POST /api/eventos/alquimia-aqp/crm/publicar");
    }

    @Test
    @DisplayName("un rechazo del panel llega con su mensaje en llano")
    void rechazo() {
        codigos.put("POST /api/crm/landings", 400);
        respuestas.put("POST /api/crm/landings", "{\"error\":\"Revisa los datos del evento.\",\"detalles\":[\"Fecha 1: Formato HH:MM\"]}");

        assertThatThrownBy(() -> cliente(url()).crear(pedido("GRATIS")))
                .isInstanceOf(GeneradorLandings.Rechazado.class)
                .hasMessage("Revisa los datos del evento. Fecha 1: Formato HH:MM");
    }

    @Test
    @DisplayName("con el panel apagado o sin dirección: «El diseñador de landings no está encendido»")
    void apagado() throws IOException {
        int libre;
        try (ServerSocket s = new ServerSocket(0)) {
            libre = s.getLocalPort();
        }
        assertThatThrownBy(() -> cliente("http://127.0.0.1:" + libre).crear(pedido("GRATIS")))
                .isInstanceOf(GeneradorLandings.NoDisponible.class)
                .hasMessageStartingWith("El diseñador de landings no está encendido");
        assertThatThrownBy(() -> cliente(null).crear(pedido("GRATIS")))
                .isInstanceOf(GeneradorLandings.NoDisponible.class);
    }

    @Test
    @DisplayName("con el servicio `landings` fuera del compose (nombre que no resuelve): «no está encendido»")
    void sinServicio() {
        assertThatThrownBy(() -> cliente("http://landings.invalid:8790").crear(pedido("GRATIS")))
                .isInstanceOf(GeneradorLandings.NoDisponible.class)
                .hasMessage(GeneradorLandingsHttp.APAGADO);
    }

    @Test
    @DisplayName("publicar espera a que el panel compile y suba: su plazo es el largo, no el de una consulta")
    void publicarConPlazoPropio() {
        demoras.put("POST /api/eventos/alquimia-aqp/crm/publicar", 1_200L);
        demoras.put("GET /api/trabajos/t-4", 1_200L);
        GeneradorLandings g = new GeneradorLandingsHttp(HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(2)).build(), JSON,
                new GeneradorLandingsPropiedades("http", url(), null, null, 400, 0, 10_000));

        g.publicar(new GeneradorLandings.Trabajo("t-4", "alquimia-aqp"));

        assertThat(rutas).contains("POST /api/eventos/alquimia-aqp/crm/publicar");
        assertThatThrownBy(() -> g.avance("t-4"))
                .isInstanceOf(GeneradorLandings.NoDisponible.class)
                .hasMessageContaining("no respondió a tiempo");
    }

    @Test
    @DisplayName("sin plazos en el entorno: 10 s por consulta y 5 minutos para publicar; la URL sin barra final")
    void propiedadesPorDefecto() {
        GeneradorLandingsPropiedades p = new GeneradorLandingsPropiedades(" HTTP ", "http://landings:8790/", null,
                null, null, null, null);

        assertThat(p.modo()).isEqualTo("http");
        assertThat(p.url()).isEqualTo("http://landings:8790");
        assertThat(p.timeoutMs()).isEqualTo(10_000);
        assertThat(p.publicarTimeoutMs()).isEqualTo(300_000);
        assertThat(new GeneradorLandingsPropiedades("", "", null, null, null, null, null).modo()).isNull();
    }

    @Test
    @DisplayName("el de mentira sube una landing mínima con las fechas de la campaña")
    void falso() {
        List<byte[]> subidas = new ArrayList<>();
        GeneradorLandingsFalso g = new GeneradorLandingsFalso((v, nombre, html) -> subidas.add(html));
        GeneradorLandings.Trabajo t = g.crear(pedido("GRATIS"));

        assertThat(g.avance(t.trabajoId()).terminado()).isTrue();
        g.publicar(t);

        String html = new String(subidas.getFirst(), StandardCharsets.UTF_8);
        assertThat(html).contains("Alquimia para crear riqueza", "viernes 20 de noviembre", "Hotel Libertador",
                "id=\"registro\"");
        assertThat(html).doesNotContain("<select");
    }
}
