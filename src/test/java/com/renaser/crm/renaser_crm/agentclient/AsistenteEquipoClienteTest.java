package com.renaser.crm.renaser_crm.agentclient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.renaser.crm.renaser_crm.agentclient.application.RespuestaAsistente;
import com.renaser.crm.renaser_crm.agentclient.config.AgenteProperties;
import com.renaser.crm.renaser_crm.agentclient.fake.FakeAgentClient;
import com.renaser.crm.renaser_crm.agentclient.infrastructure.http.HttpAgentClient;
import com.renaser.crm.renaser_crm.observabilidad.CanalMetricas;
import com.renaser.crm.renaser_crm.shared.ports.AgentClient;
import com.renaser.crm.renaser_crm.shared.ports.AgentRequest;
import com.renaser.crm.renaser_crm.shared.ports.AsistenteEquipo;
import com.renaser.crm.renaser_crm.shared.ports.AsistenteEquipo.BotonSugerido;
import com.renaser.crm.renaser_crm.shared.ports.AsistenteEquipo.MensajeHilo;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

/**
 * Las ayudas de la consola (resumir, redactar) siguen la regla del cliente: <b>nunca lanza</b>, y
 * lo que no cumple el contrato es vacío («la IA no está disponible»).
 */
class AsistenteEquipoClienteTest {

    private static final AgenteProperties PROPIEDADES = new AgenteProperties(
            "http", "http://localhost:8000/", 5000, "Recibimos tu consulta.");

    private static final AsistenteEquipo.PeticionResumen RESUMEN = new AsistenteEquipo.PeticionResumen(
            List.of(new MensajeHilo("ENTRANTE", "¿cuánto cuesta?", "2026-09-20T15:00:00Z")),
            new AsistenteEquipo.Persona("Rosa Quispe", "Dirige tu Vida", "REGISTRADO"));

    private static final AsistenteEquipo.PeticionRedaccion REDACCION = new AsistenteEquipo.PeticionRedaccion(
            "el precio y que se paga el día del evento",
            new AsistenteEquipo.EventoRedaccion("Dirige tu Vida", "2026-10-20 09:00–18:00", "Hotel Costa", null), null);

    private MockRestServiceServer servidor;
    private HttpAgentClient cliente;

    @BeforeEach
    void preparar() {
        RestClient.Builder builder = RestClient.builder();
        servidor = MockRestServiceServer.bindTo(builder).build();
        RestClient rest = builder.build();
        cliente = new HttpAgentClient(rest, rest, PROPIEDADES, new CanalMetricas(new SimpleMeterRegistry()));
    }

    @Test
    @DisplayName("resumir: la peticion va a /agent/conversacion/resumen con el hilo y la persona")
    void resumirCumpleElContrato() {
        servidor.expect(requestTo("http://localhost:8000/agent/conversacion/resumen"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.mensajes[0].direccion").value("ENTRANTE"))
                .andExpect(jsonPath("$.mensajes[0].fecha").value("2026-09-20T15:00:00Z"))
                .andExpect(jsonPath("$.persona.nombre").value("Rosa Quispe"))
                .andRespond(withSuccess("""
                        {"resumen":"Pregunta el precio.","intencion":"DUDA",
                         "siguientePaso":"Envíale el precio.","borradorRespuesta":null}""",
                        MediaType.APPLICATION_JSON));

        var r = cliente.resumirConversacion(RESUMEN);

        servidor.verify();
        assertThat(r).get().extracting(AsistenteEquipo.ResumenConversacion::intencion).isEqualTo("DUDA");
    }

    @Test
    @DisplayName("resumir: una intencion fuera de la lista cerrada es vacio")
    void resumirIntencionInventada() {
        servidor.expect(requestTo("http://localhost:8000/agent/conversacion/resumen"))
                .andRespond(withSuccess("""
                        {"resumen":"x","intencion":"VENDER","siguientePaso":"y"}""", MediaType.APPLICATION_JSON));
        assertThat(cliente.resumirConversacion(RESUMEN)).isEmpty();
    }

    @Test
    @DisplayName("redactar: la peticion lleva descripcion y evento; la respuesta valida vuelve")
    void redactarCumpleElContrato() {
        servidor.expect(requestTo("http://localhost:8000/agent/bot/redactar"))
                .andExpect(jsonPath("$.descripcion").value(REDACCION.descripcion()))
                .andExpect(jsonPath("$.evento.sede").value("Hotel Costa"))
                .andRespond(withSuccess("""
                        {"titulo":"Precio","disparadores":["precio","cuanto cuesta","costo"],
                         "texto":"Cuesta [COMPLETAR precio] 😊","botones":[{"titulo":"📍 Ubicación","accion":"UBICACION"}]}""",
                        MediaType.APPLICATION_JSON));

        var r = cliente.redactarRespuestaBot(REDACCION);

        servidor.verify();
        assertThat(r).get().extracting(AsistenteEquipo.RespuestaRedactada::disparadores)
                .isEqualTo(List.of("precio", "cuanto cuesta", "costo"));
    }

    @Test
    @DisplayName("redactar: un boton RESPUESTA o de mas de 20 caracteres es vacio")
    void redactarBotonInvalido() {
        servidor.expect(requestTo("http://localhost:8000/agent/bot/redactar"))
                .andRespond(withSuccess("""
                        {"titulo":"Precio","disparadores":["a","b","c"],"texto":"Hola",
                         "botones":[{"titulo":"Otra","accion":"RESPUESTA"}]}""", MediaType.APPLICATION_JSON));
        assertThat(cliente.redactarRespuestaBot(REDACCION)).isEmpty();
    }

    @Test
    @DisplayName("503, 422 o conexion rechazada: vacio, nunca una excepcion")
    void fallosSonVacio() {
        servidor.expect(requestTo("http://localhost:8000/agent/bot/redactar"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        servidor.expect(requestTo("http://localhost:8000/agent/bot/redactar"))
                .andRespond(withStatus(HttpStatus.UNPROCESSABLE_CONTENT));
        servidor.expect(requestTo("http://localhost:8000/agent/conversacion/resumen"))
                .andRespond(withException(new java.io.IOException("Connection refused")));

        assertThat(cliente.redactarRespuestaBot(REDACCION)).isEmpty();
        assertThat(cliente.redactarRespuestaBot(REDACCION)).isEmpty();
        assertThat(cliente.resumirConversacion(RESUMEN)).isEmpty();
    }

    @Test
    @DisplayName("modo fake: textos fijos, de prueba, que cumplen el contrato")
    void fakeCumpleElContrato() {
        FakeAgentClient fake = new FakeAgentClient();

        var resumen = fake.resumirConversacion(RESUMEN).orElseThrow();
        assertThat(RespuestaAsistente.cumpleContrato(resumen)).isTrue();
        assertThat(resumen.resumen()).contains("prueba").contains("¿cuánto cuesta?");
        assertThat(resumen.intencion()).isEqualTo("DUDA");
        assertThat(resumen.borradorRespuesta()).startsWith("¡Hola Rosa!").contains("[COMPLETAR");
        assertThat(fake.resumirConversacion(RESUMEN)).contains(resumen); // determinista

        var redactada = fake.redactarRespuestaBot(REDACCION).orElseThrow();
        assertThat(RespuestaAsistente.cumpleContrato(redactada)).isTrue();
        assertThat(redactada.texto()).contains("[COMPLETAR").contains("Hotel Costa");
        assertThat(redactada.botones()).extracting(BotonSugerido::accion)
                .containsExactly("UBICACION", "HABLAR_CON_PERSONA");

        var sinNada = fake.redactarRespuestaBot(new AsistenteEquipo.PeticionRedaccion("info", null, null)).orElseThrow();
        assertThat(RespuestaAsistente.cumpleContrato(sinNada)).isTrue();
    }

    @Test
    @DisplayName("una implementacion que no conoce las ayudas de consola devuelve vacio")
    void implementacionAnteriorDevuelveVacio() {
        AgentClient viejo = (AgentRequest request) -> java.util.Optional.empty();
        assertThat(viejo.resumirConversacion(RESUMEN)).isEmpty();
        assertThat(viejo.redactarRespuestaBot(REDACCION)).isEmpty();
    }
}
