package com.renaser.crm.renaser_crm.agentclient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.renaser.crm.renaser_crm.Fixtures;
import com.renaser.crm.renaser_crm.agentclient.application.ContextoAgente;
import com.renaser.crm.renaser_crm.agentclient.config.AgenteProperties;
import com.renaser.crm.renaser_crm.agentclient.infrastructure.http.HttpAgentClient;
import com.renaser.crm.renaser_crm.shared.ports.AgentRequest;
import com.renaser.crm.renaser_crm.shared.ports.AgentResult;
import com.renaser.crm.renaser_crm.shared.ports.AccionAgente;
import com.renaser.crm.renaser_crm.observabilidad.CanalMetricas;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

/**
 * El cliente del agente <b>nunca lanza</b>: todo fallo se traduce a {@code empty}, que para
 * quien llama significa «usa el fallback». Un LangGraph caído no puede tumbar el canal.
 */
class HttpAgentClientTest {

    private static final AgenteProperties PROPIEDADES = new AgenteProperties(
            "http", "http://localhost:8000", 5000, "Recibimos tu consulta.");

    private MockRestServiceServer servidor;
    private HttpAgentClient cliente;

    @BeforeEach
    void preparar() {
        RestClient.Builder builder = RestClient.builder();
        servidor = MockRestServiceServer.bindTo(builder).build();
        cliente = new HttpAgentClient(builder.build(), PROPIEDADES,
                new CanalMetricas(new SimpleMeterRegistry()));
    }

    @Test
    @DisplayName("la peticion cumple el contrato: thread_id, mensaje y los cuatro bloques de contexto")
    void laPeticionCumpleElContrato() {
        servidor.expect(requestTo("http://localhost:8000/agent/invoke"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.thread_id").value(
                        "evento-" + Fixtures.EVENTO + "-asistente-" + Fixtures.ASISTENTE))
                .andExpect(jsonPath("$.mensaje").value("¿a que hora empieza?"))
                .andExpect(jsonPath("$.contexto.asistente.id").value(Fixtures.ASISTENTE.toString()))
                .andExpect(jsonPath("$.contexto.asistente.nombre").value("María"))
                .andExpect(jsonPath("$.contexto.evento.slug").value(Fixtures.SLUG))
                .andExpect(jsonPath("$.contexto.dias[0].inicio").value("09:00"))
                .andExpect(jsonPath("$.contexto.inscripcion.estado").value("REGISTRADO"))
                .andRespond(withSuccess(respuestaOk(), MediaType.APPLICATION_JSON));

        cliente.invoke(peticion());

        servidor.verify();
    }

    @Test
    @DisplayName("el contexto NO lleva el telefono: el agente no lo necesita")
    void elContextoNoLlevaPii() {
        servidor.expect(requestTo("http://localhost:8000/agent/invoke"))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString(Fixtures.TELEFONO))))
                .andRespond(withSuccess(respuestaOk(), MediaType.APPLICATION_JSON));

        cliente.invoke(peticion());

        servidor.verify();
    }

    @Test
    void respuestaNormalSeMapea() {
        servidor.expect(requestTo("http://localhost:8000/agent/invoke"))
                .andRespond(withSuccess(respuestaOk(), MediaType.APPLICATION_JSON));

        Optional<AgentResult> resultado = cliente.invoke(peticion());

        assertThat(resultado).isPresent();
        assertThat(resultado.get().intencion()).isEqualTo("CONSULTAR_HORARIO");
        assertThat(resultado.get().respuesta()).contains("9:00");
        assertThat(resultado.get().handoff()).isFalse();
        assertThat(resultado.get().confianza()).isEqualTo(0.94d);
        assertThat(com.renaser.crm.renaser_crm.agentclient.application.RespuestaAgente.tieneRespuestaEnviable(resultado.get())).isTrue();
    }

    @Test
    void accionesPropuestasSeMapean() {
        servidor.expect(requestTo("http://localhost:8000/agent/invoke"))
                .andRespond(withSuccess("""
                        {"intencion":"CANCELAR_ASISTENCIA","respuesta":"Entiendo.",
                         "acciones":[{"tipo":"CANCELAR_ASISTENCIA"}],"handoff":false,"confianza":0.8}
                        """, MediaType.APPLICATION_JSON));

        AgentResult resultado = cliente.invoke(peticion()).orElseThrow();

        assertThat(resultado.acciones()).hasSize(1);
        assertThat(resultado.acciones().get(0).tipo()).isEqualTo(AccionAgente.Tipo.CANCELAR_ASISTENCIA);
    }

    @Test
    @DisplayName("handoff: respuesta vacia y nada enviable")
    void handoffNoTraeRespuestaEnviable() {
        servidor.expect(requestTo("http://localhost:8000/agent/invoke"))
                .andRespond(withSuccess("""
                        {"intencion":"FUERA_DE_ALCANCE","respuesta":"","acciones":[],
                         "handoff":true,"confianza":1.0}
                        """, MediaType.APPLICATION_JSON));

        AgentResult resultado = cliente.invoke(peticion()).orElseThrow();

        assertThat(resultado.handoff()).isTrue();
        assertThat(com.renaser.crm.renaser_crm.agentclient.application.RespuestaAgente.tieneRespuestaEnviable(resultado)).isFalse();
    }

    @Test
    @DisplayName("500 del agente: empty, sin excepcion")
    void errorDelServidorDaEmpty() {
        servidor.expect(requestTo("http://localhost:8000/agent/invoke")).andRespond(withServerError());

        assertThat(cliente.invoke(peticion())).isEmpty();
    }

    @Test
    @DisplayName("JSON invalido: empty, sin excepcion")
    void jsonInvalidoDaEmpty() {
        servidor.expect(requestTo("http://localhost:8000/agent/invoke"))
                .andRespond(withSuccess("esto no es json", MediaType.APPLICATION_JSON));

        assertThat(cliente.invoke(peticion())).isEmpty();
    }

    @Test
    @DisplayName("respuesta que no cumple el contrato: empty, se usa el fallback")
    void respuestaSinCamposObligatoriosDaEmpty() {
        servidor.expect(requestTo("http://localhost:8000/agent/invoke"))
                .andRespond(withSuccess("{\"handoff\":false}", MediaType.APPLICATION_JSON));

        assertThat(cliente.invoke(peticion())).isEmpty();
    }

    @Test
    @DisplayName("servicio caido o timeout de red: empty en vez de excepcion")
    void servicioCaidoDaEmpty() {
        servidor.expect(requestTo("http://localhost:8000/agent/invoke"))
                .andRespond(withException(new java.io.IOException("Connection refused")));

        assertThat(cliente.invoke(peticion())).isEmpty();
    }

    /**
     * El contrato fija 5 s <b>totales</b>. Repartirlos evita el clásico «5 s de conexión más
     * 5 s de lectura» que en la práctica son diez.
     */
    @Test
    @DisplayName("el presupuesto de 5 s es total: conexion + lectura no lo superan")
    void elTimeoutTotalNoSePasaDeCinco() {
        assertThat(PROPIEDADES.connectTimeoutMs() + PROPIEDADES.readTimeoutMs())
                .isEqualTo(PROPIEDADES.timeoutMs())
                .isLessThanOrEqualTo(5000);
    }

    private static AgentRequest peticion() {
        return ContextoAgente.construir(Fixtures.contexto(), "¿a que hora empieza?");
    }

    private static String respuestaOk() {
        return """
                {"intencion":"CONSULTAR_HORARIO",
                 "respuesta":"María, el congreso empieza el lunes 20 a las 9:00.",
                 "acciones":[],"handoff":false,"confianza":0.94}
                """;
    }
}
