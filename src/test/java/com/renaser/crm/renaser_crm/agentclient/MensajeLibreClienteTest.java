package com.renaser.crm.renaser_crm.agentclient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.net.SocketTimeoutException;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.renaser.crm.renaser_crm.agentclient.config.AgenteProperties;
import com.renaser.crm.renaser_crm.agentclient.fake.FakeAgentClient;
import com.renaser.crm.renaser_crm.agentclient.infrastructure.http.HttpAgentClient;
import com.renaser.crm.renaser_crm.observabilidad.CanalMetricas;
import com.renaser.crm.renaser_crm.shared.ports.MensajeLibre;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

/** {@code /agent/redactar-mensaje}: nunca lanza, y lo que no cumple es vacío (sale el respaldo). */
class MensajeLibreClienteTest {

    private static final AgenteProperties PROPIEDADES = new AgenteProperties(
            "http", "http://localhost:8000/", 5000, "Recibimos tu consulta.");

    private static final MensajeLibre.Peticion PETICION = new MensajeLibre.Peticion(
            MensajeLibre.Tipo.RECORDATORIO, "Rosa", "Dirige tu Vida", null, "jueves 2 de octubre", "17:00",
            "20:00", "Auditorio Umacollo", null, 120, "2 horas",
            List.of(new MensajeLibre.MensajeReciente("ENTRANTE", "¿hay estacionamiento?")));

    private MockRestServiceServer servidor;
    private HttpAgentClient cliente;

    @BeforeEach
    void preparar() {
        RestClient.Builder builder = RestClient.builder();
        servidor = MockRestServiceServer.bindTo(builder).build();
        RestClient rest = builder.build();
        cliente = new HttpAgentClient(rest, rest, rest, PROPIEDADES, new CanalMetricas(new SimpleMeterRegistry()));
    }

    @Test
    @DisplayName("la peticion lleva los datos tal cual; un texto valido vuelve")
    void textoValido() {
        servidor.expect(requestTo("http://localhost:8000/agent/redactar-mensaje"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.tipo").value("RECORDATORIO"))
                .andExpect(jsonPath("$.fecha").value("jueves 2 de octubre"))
                .andExpect(jsonPath("$.tiempoRestante").value("2 horas"))
                .andExpect(jsonPath("$.ultimosMensajes[0].direccion").value("ENTRANTE"))
                .andRespond(withSuccess("""
                        {"disponible":true,"texto":"¡Hola, Rosa! El jueves 2 de octubre a las 17:00 te esperamos. ¿Vienes con alguien? 🙌","motivo":null}""",
                        MediaType.APPLICATION_JSON));

        assertThat(cliente.redactarMensaje(PETICION)).get().extracting(MensajeLibre.Resultado::disponible)
                .isEqualTo(true);
        servidor.verify();
    }

    @Test
    @DisplayName("disponible=false o un texto sin la hora: vacio")
    void noCumple() {
        servidor.expect(requestTo("http://localhost:8000/agent/redactar-mensaje"))
                .andRespond(withSuccess("""
                        {"disponible":false,"texto":"","motivo":"timeout"}""", MediaType.APPLICATION_JSON));
        assertThat(cliente.redactarMensaje(PETICION)).isEmpty();

        servidor.reset();
        servidor.expect(requestTo("http://localhost:8000/agent/redactar-mensaje"))
                .andRespond(withSuccess("""
                        {"disponible":true,"texto":"¡Hola! Te esperamos el jueves 2 de octubre. ¿Vienes?","motivo":null}""",
                        MediaType.APPLICATION_JSON));
        assertThat(cliente.redactarMensaje(PETICION)).isEmpty();
    }

    @Test
    @DisplayName("timeout: vacio, nunca una excepcion; el fake tampoco redacta")
    void timeoutYFake() {
        servidor.expect(requestTo("http://localhost:8000/agent/redactar-mensaje"))
                .andRespond(withException(new SocketTimeoutException("lento")));
        assertThat(cliente.redactarMensaje(PETICION)).isEmpty();
        assertThat(new FakeAgentClient().redactarMensaje(PETICION)).isEmpty();
    }
}
