package com.renaser.crm.renaser_crm.agentclient;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.agentclient.config.AgenteProperties;
import com.renaser.crm.renaser_crm.agentclient.infrastructure.http.HttpRedactorDelInforme;
import com.renaser.crm.renaser_crm.shared.ports.RedactorDelInforme;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

/** R2x (spec 043): {@code /agent/coach/informe} exige el secreto compartido, igual que el chat y el puntaje; el cliente lo manda siempre. */
class HttpRedactorDelInformeTest {

    private static final String TOKEN = "secreto-de-prueba";
    private HttpServer servidor;
    private final AtomicReference<String> tokenRecibido = new AtomicReference<>();

    @BeforeEach
    void arrancar() throws Exception {
        servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servidor.createContext("/agent/coach/informe", ex -> {
            tokenRecibido.set(ex.getRequestHeaders().getFirst("X-Agente-Token"));
            ex.getRequestBody().readAllBytes();
            boolean autorizado = TOKEN.equals(tokenRecibido.get());
            byte[] b = (autorizado ? "{\"disponible\":true,\"resumen\":\"ok\",\"cambios\":[],\"proveedor\":\"FALSO\"}" : "{}").getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(autorizado ? 200 : 401, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        servidor.start();
    }

    @AfterEach
    void parar() {
        servidor.stop(0);
    }

    private HttpRedactorDelInforme cliente(String token) {
        String base = "http://127.0.0.1:" + servidor.getAddress().getPort();
        return new HttpRedactorDelInforme(RestClient.builder().build(), new AgenteProperties("http", base, 5000), token);
    }

    private static RedactorDelInforme.Peticion peticion() {
        return new RedactorDelInforme.Peticion(UUID.randomUUID(), UUID.randomUUID(), "Renaser", LocalDate.of(2026, 11, 2), LocalDate.of(2026, 11, 8),
                Map.of(), List.of(), List.of(), "Eres amable.", 1, List.of(), List.of(), 3, List.of());
    }

    @Test
    @DisplayName("manda X-Agente-Token y el informe queda disponible")
    void mandaElToken() {
        var r = cliente(TOKEN).redactar(peticion());
        assertThat(tokenRecibido.get()).isEqualTo(TOKEN);
        assertThat(r.disponible()).isTrue();
    }

    @Test
    @DisplayName("sin token configurado el agente responde 401 y el informe queda no disponible, sin lanzar")
    void sinToken() {
        var r = cliente("").redactar(peticion());
        assertThat(tokenRecibido.get()).isNull();
        assertThat(r.disponible()).isFalse();
    }
}
