package com.renaser.crm.renaser_crm.agentclient;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.agentclient.config.AgenteProperties;
import com.renaser.crm.renaser_crm.agentclient.infrastructure.http.HttpAnalistaDeProyecto;
import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeProyecto;
import com.sun.net.httpserver.HttpServer;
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
import java.math.BigDecimal;

/** El cliente del Analista de Proyecto contra un servidor de prueba que cumple {@code contracts/openapi-agent.yaml}. */
class HttpAnalistaDeProyectoTest {

    private HttpServer servidor;
    private final AtomicReference<String> cuerpo = new AtomicReference<>();
    private volatile int estado = 200;
    private volatile String respuesta = "";
    private volatile long demoraMs = 0;

    @BeforeEach
    void arrancar() throws Exception {
        servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servidor.createContext("/agent/analisis-proyecto", ex -> {
            cuerpo.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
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

    private HttpAnalistaDeProyecto cliente(int lecturaMs) {
        String base = "http://127.0.0.1:" + servidor.getAddress().getPort();
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(Duration.ofSeconds(1));
        f.setReadTimeout(Duration.ofMillis(lecturaMs));
        return new HttpAnalistaDeProyecto(RestClient.builder().requestFactory(f).build(),
                new AgenteProperties("http", base, 5000));
    }

    private static AnalistaDeProyecto.Peticion peticion() {
        return new AnalistaDeProyecto.Peticion(UUID.randomUUID(), "EVENTO", UUID.randomUUID(), "Paraíso Renaser",
                LocalDate.of(2026, 11, 2), LocalDate.of(2026, 11, 8), "PAGO", Map.of("inscritos", new BigDecimal("40")),
                List.of(new AnalistaDeProyecto.Fila("2026-11-02", Map.of("inscritos", new BigDecimal("7")))),
                "Instrucciones", "v1");
    }

    @Test
    @DisplayName("manda el cuerpo del contrato y entiende la respuesta, incluidos valores nuevos como FALSO")
    void camino() {
        respuesta = "{\"disponible\":true,\"texto\":\"Hola\",\"cifrasCitadas\":[\"inscritos\"],\"proveedor\":\"FALSO\","
                + "\"modelo\":\"falso\",\"esfuerzo\":null,\"tokensEntrada\":10,\"tokensSalida\":5,\"costoUsd\":null,"
                + "\"motivo\":\"modelo_no_disponible\"}";
        var r = cliente(5000).analizar(peticion());

        assertThat(r.disponible()).isTrue();
        assertThat(r.proveedor()).isEqualTo("FALSO");
        assertThat(r.motivo()).isEqualTo("modelo_no_disponible");
        assertThat(r.costoUsd()).isNull();
        assertThat(r.tokensEntrada()).isEqualTo(10);
        assertThat(cuerpo.get()).contains("\"tareaId\"", "\"alcance\"", "\"periodo\"", "\"acceso\":\"PAGO\"",
                "\"cifras\":{\"inscritos\":40}", "\"desglose\"", "\"instrucciones\"", "\"version\":\"v1\"",
                "\"desde\":\"2026-11-02\"");
    }

    @Test
    @DisplayName("disponible=false trae su motivo; un 500 o un JSON roto son «error»; sin texto es «salida_invalida»")
    void fallos() {
        respuesta = "{\"disponible\":false,\"texto\":\"\",\"cifrasCitadas\":[],\"proveedor\":\"NINGUNO\",\"motivo\":\"sin_clave\"}";
        assertThat(cliente(5000).analizar(peticion()).motivo()).isEqualTo("sin_clave");

        estado = 500;
        respuesta = "{}";
        assertThat(cliente(5000).analizar(peticion())).isEqualTo(AnalistaDeProyecto.Resultado.noDisponible("error"));

        estado = 200;
        respuesta = "no es json";
        assertThat(cliente(5000).analizar(peticion()).motivo()).isEqualTo("error");

        respuesta = "{\"disponible\":true,\"texto\":\"  \",\"proveedor\":\"SUSCRIPCION\"}";
        assertThat(cliente(5000).analizar(peticion()).motivo()).isEqualTo("salida_invalida");
    }

    @Test
    @DisplayName("si el agente tarda más que el margen de lectura, el resultado es «timeout»")
    void timeout() {
        demoraMs = 600;
        respuesta = "{\"disponible\":true,\"texto\":\"x\",\"proveedor\":\"SUSCRIPCION\"}";
        var r = cliente(150).analizar(peticion());
        assertThat(r.disponible()).isFalse();
        assertThat(r.motivo()).isEqualTo("timeout");
    }

    @Test
    @DisplayName("con el agente caído no lanza: es «error»")
    void caido() {
        var c = cliente(500);
        servidor.stop(0);
        assertThat(c.analizar(peticion()).motivo()).isEqualTo("error");
    }

    @Test
    @DisplayName("spec 032: manda maxPropuestas y resultadosPrevios y entiende las propuestas de la respuesta")
    void propuestasDeMarca() {
        respuesta = "{\"disponible\":true,\"texto\":\"Hola\",\"cifrasCitadas\":[],\"proveedor\":\"SUSCRIPCION\","
                + "\"propuestas\":[{\"tipo\":\"CUENTA_O_DIA\",\"cambio\":\"Cambiar de cuenta\","
                + "\"dato\":{\"cifra\":\"inscritos\",\"valor\":40},\"cifraObjetivo\":\"inscritos\","
                + "\"resultadoEsperado\":\"Mas gente\"},{\"tipo\":\"MENSAJE_O_LANDING\",\"cambio\":\"Otro titulo\","
                + "\"resultadoEsperado\":\"Mas registros\"}]}";
        var base = peticion();
        var p = new AnalistaDeProyecto.Peticion(base.tareaId(), "MARCA", base.alcanceId(), base.alcanceNombre(), base.desde(),
                base.hasta(), base.acceso(), base.cifras(), base.desglose(), base.instruccionesTexto(),
                base.instruccionesVersion(), 3,
                List.of(new AnalistaDeProyecto.ResultadoPrevio("CUENTA_O_DIA", "Cambiar de cuenta", "NO_FUNCIONO")));
        var r = cliente(5000).analizar(p);

        assertThat(cuerpo.get()).contains("\"tipo\":\"MARCA\"", "\"maxPropuestas\":3", "\"resultadosPrevios\"",
                "\"veredicto\":\"NO_FUNCIONO\"");
        assertThat(r.propuestas()).hasSize(2);
        assertThat(r.propuestas().get(0).datoCifra()).isEqualTo("inscritos");
        assertThat(r.propuestas().get(0).datoValor()).isEqualByComparingTo("40");
        assertThat(r.propuestas().get(1).datoCifra()).isNull(); // sin dato: el Validador del CRM la bloquea
    }
}
