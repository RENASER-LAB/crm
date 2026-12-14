package com.renaser.crm.renaser_crm.agentclient;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import com.renaser.crm.renaser_crm.agentclient.config.AgenteProperties;
import com.renaser.crm.renaser_crm.agentclient.infrastructure.http.HttpAnalistaDeContenido;
import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeContenido.Imagen;
import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeContenido.Peticion;
import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeContenido.PublicacionParaIA;
import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeContenido.Resultado;
import com.sun.net.httpserver.HttpServer;

/** El cliente del analista de contenido contra un servidor de prueba que cumple {@code contracts/agente.md} de la spec 050. */
class HttpAnalistaDeContenidoTest {

    private HttpServer servidor;
    private final AtomicReference<String> cuerpo = new AtomicReference<>();
    private final AtomicReference<String> token = new AtomicReference<>();
    private volatile int estado = 200;
    private volatile String respuesta = "";
    private volatile long demoraMs = 0;

    @BeforeEach
    void arrancar() throws Exception {
        servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servidor.createContext("/agent/analisis-contenido", ex -> {
            cuerpo.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            token.set(ex.getRequestHeaders().getFirst("X-Agente-Token"));
            try {
                Thread.sleep(demoraMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] b = respuesta.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(estado, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        servidor.start();
    }

    @AfterEach
    void parar() {
        servidor.stop(0);
    }

    private HttpAnalistaDeContenido cliente(int lecturaMs, String token) {
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(Duration.ofSeconds(1));
        f.setReadTimeout(Duration.ofMillis(lecturaMs));
        return new HttpAnalistaDeContenido(RestClient.builder().requestFactory(f).build(),
                new AgenteProperties("http", "http://127.0.0.1:" + servidor.getAddress().getPort(), 5000), token);
    }

    private static Peticion peticion() {
        return new Peticion(UUID.randomUUID(), "INSTAGRAM", "FLYER", "@cuenta", LocalDate.of(2025, 12, 14), LocalDate.of(2026, 12, 14),
                Map.of("interes", new BigDecimal("2.0")), List.of(
                        new PublicacionParaIA("P1", "MEJOR", LocalDate.of(2026, 11, 12), "Texto", Map.of("interes", new BigDecimal("5")),
                                new Imagen("image/jpeg", "QUJD")),
                        new PublicacionParaIA("P2", "PEOR", LocalDate.of(2026, 11, 1), "Otro", Map.of(), null)));
    }

    @Test
    @DisplayName("manda el cuerpo del contrato (sin cifras nulas, con la imagen o nula) y entiende la respuesta")
    void contrato() {
        respuesta = """
                {"disponible":true,"motivo":null,"mejores":[{"texto":"Piden una acción","refs":["P1"]}],"peores":[],
                 "acciones":[{"texto":"Repetir","refs":[]}],"suposiciones":["Es una suposición"],"imagenesVistas":1,
                 "proveedor":"SUSCRIPCION","modelo":"m","esfuerzo":"alto","tokensEntrada":10,"tokensSalida":5}
                """;

        Resultado r = cliente(3000, "secreto").analizar(peticion());

        assertThat(r.disponible()).isTrue();
        assertThat(r.mejores()).singleElement().satisfies(p -> assertThat(p.refs()).containsExactly("P1"));
        assertThat(r.acciones().getFirst().refs()).isEmpty();
        assertThat(r.imagenesVistas()).isEqualTo(1);
        assertThat(r.proveedor()).isEqualTo("SUSCRIPCION");
        assertThat(token.get()).isEqualTo("secreto");
        assertThat(cuerpo.get()).contains("\"ref\":\"P1\"").contains("\"grupo\":\"MEJOR\"").contains("\"fecha\":\"2026-11-12\"")
                .contains("\"base64\":\"QUJD\"").contains("\"imagen\":null").contains("\"desde\":\"2025-12-14\"")
                .contains("\"cuenta\":\"@cuenta\"").doesNotContain("vecesLoNormal");
    }

    @Test
    @DisplayName("sin token configurado no manda la cabecera")
    void sinToken() {
        respuesta = "{\"disponible\":false,\"motivo\":\"sin_sesion\"}";

        Resultado r = cliente(3000, "").analizar(peticion());

        assertThat(r.disponible()).isFalse();
        assertThat(r.motivo()).isEqualTo("sin_sesion");
        assertThat(token.get()).isNull();
    }

    @Test
    @DisplayName("un resultado de la clave pagada se descarta: este análisis solo usa la suscripción")
    void nuncaLaClavePagada() {
        respuesta = """
                {"disponible":true,"mejores":[{"texto":"x","refs":["P1"]}],"proveedor":"CLAVE_API"}
                """;

        Resultado r = cliente(3000, "").analizar(peticion());

        assertThat(r.disponible()).isFalse();
        assertThat(r.mejores()).isEmpty();
    }

    @Test
    @DisplayName("nunca lanza: un 500, un cuerpo roto o un tiempo agotado son «no disponible» con su motivo")
    void nuncaLanza() {
        estado = 500;
        respuesta = "{}";
        assertThat(cliente(3000, "").analizar(peticion()).motivo()).isEqualTo("error");

        estado = 200;
        respuesta = "esto no es JSON";
        assertThat(cliente(3000, "").analizar(peticion()).disponible()).isFalse();

        respuesta = "{\"disponible\":true}";
        demoraMs = 800;
        assertThat(cliente(200, "").analizar(peticion()).motivo()).isEqualTo("timeout");
    }
}
