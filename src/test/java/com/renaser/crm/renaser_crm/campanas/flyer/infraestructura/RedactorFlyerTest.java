package com.renaser.crm.renaser_crm.campanas.flyer.infraestructura;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.ContenidoFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.RedactorFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.RedactorFlyer.Resultado;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyer;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** El redactor del flyer: el cliente del agente y el falso de local (specs/003, T024). */
class RedactorFlyerTest {

    private static final String URL = "http://localhost:8000/agent/redactar-flyer";

    private MockRestServiceServer servidor;
    private RedactorFlyerHttp http;

    @BeforeEach
    void preparar() {
        RestClient.Builder builder = RestClient.builder();
        servidor = MockRestServiceServer.bindTo(builder).build();
        http = new RedactorFlyerHttp(builder.build(), "http://localhost:8000/");
    }

    private static RedactorFlyer.Peticion peticion(VersionFlyer.Angulo angulo) {
        return new RedactorFlyer.Peticion(angulo,
                new RedactorFlyer.Evento("Dirige tu vida", List.of("Dura cuatro horas.")),
                List.of(new RedactorFlyer.Dia(LocalDate.of(2026, 9, 26), LocalTime.of(17, 0), null, "Auditorio")),
                new RedactorFlyer.Marca("RENASER"), "Ana Torres", 6,
                List.of(new RedactorFlyer.Titular("Antes", "y después")),
                List.of(new RedactorFlyer.NoSirve("Muy genérico", "para todos", "suena a anuncio")));
    }

    @Test
    @DisplayName("http: manda la petición con los nombres del contrato y lee el texto, la foto y el uso")
    void http() {
        servidor.expect(requestTo(URL)).andExpect(method(HttpMethod.POST))
                .andExpect(content().json("""
                        {"angulo":"ESPEJO","evento":{"nombre":"Dirige tu vida","info":["Dura cuatro horas."]},
                         "dias":[{"fecha":"2026-09-26","inicio":"17:00","sede":"Auditorio"}],
                         "marca":{"nombre":"RENASER"},"ponente":"Ana Torres","titularMaxPalabras":6,
                         "anteriores":[{"titular":"Antes","titularAcento":"y después"}],
                         "noSirve":[{"titular":"Muy genérico","titularAcento":"para todos","motivo":"suena a anuncio"}]}"""))
                .andRespond(withSuccess("""
                        {"disponible":true,"contenido":{"antetitulo":"SESIÓN PRIVADA","titular":"Llevas años",
                         "titularAcento":"decidiendo por otros","bajada":"Una tarde para ti.","puntos":["Un plan"],
                         "accion":"RESERVA"},"fotoIdeal":"Retrato","sinCaso":false,"titularSobra":1,
                         "uso":{"modelo":"deepseek-flash","tokensEntrada":1200,"tokensEntradaCache":800,"tokensSalida":300}}""",
                        MediaType.APPLICATION_JSON));

        Resultado r = http.redactar(peticion(VersionFlyer.Angulo.ESPEJO));

        assertThat(r.disponible()).isTrue();
        assertThat(r.borrador().titular()).isEqualTo("Llevas años");
        assertThat(r.borrador().comprobado().puntos()).containsExactly("Un plan");
        assertThat(r.fotoIdeal()).isEqualTo("Retrato");
        assertThat(r.titularSobra()).isEqualTo(1);
        assertThat(r.uso()).isEqualTo(new RedactorFlyer.Uso("deepseek-flash", 1200, 800, 300));
        servidor.verify();
    }

    @Test
    @DisplayName("http: el agente dice «no disponible» y se respeta su motivo; sin uso queda null")
    void agenteNoDisponible() {
        servidor.expect(requestTo(URL)).andRespond(withSuccess("""
                {"disponible":false,"motivo":"tiempo_agotado"}""", MediaType.APPLICATION_JSON));
        Resultado r = http.redactar(peticion(VersionFlyer.Angulo.CASO));
        assertThat(r.disponible()).isFalse();
        assertThat(r.motivo()).isEqualTo("tiempo_agotado");
        assertThat(r.uso()).isNull();
    }

    @Test
    @DisplayName("http: «no disponible» tras gastar en intentos trae su uso, para registrarlo (FR-031)")
    void noDisponibleConUso() {
        servidor.expect(requestTo(URL)).andRespond(withSuccess("""
                {"disponible":false,"motivo":"barreras:contacto",
                 "uso":{"modelo":"deepseek-flash","tokensEntrada":3000,"tokensEntradaCache":null,"tokensSalida":900}}""",
                MediaType.APPLICATION_JSON));
        Resultado r = http.redactar(peticion(VersionFlyer.Angulo.ESPEJO));
        assertThat(r.disponible()).isFalse();
        assertThat(r.motivo()).isEqualTo("barreras:contacto");
        assertThat(r.uso()).isEqualTo(new RedactorFlyer.Uso("deepseek-flash", 3000, null, 900));
        assertThat(r.llegoAlAgente()).isTrue();
    }

    @Test
    @DisplayName("http: un 500 o una respuesta rota es «no disponible», nunca una excepción; la petición sí llegó")
    void falla() {
        servidor.expect(requestTo(URL)).andRespond(withServerError());
        assertThat(http.redactar(peticion(VersionFlyer.Angulo.ESPEJO)))
                .isEqualTo(Resultado.noDisponible("agente no disponible"));

        servidor.reset();
        servidor.expect(requestTo(URL)).andRespond(withSuccess("no es json", MediaType.APPLICATION_JSON));
        Resultado roto = http.redactar(peticion(VersionFlyer.Angulo.ESPEJO));
        assertThat(roto.disponible()).isFalse();
        assertThat(roto.llegoAlAgente()).isTrue();
    }

    @Test
    @DisplayName("http: un 4xx del agente (la ruta aún no existe, o la petición no vale) no llegó al modelo ni gastó")
    void cuatroCientos() {
        servidor.expect(requestTo(URL)).andRespond(withStatus(org.springframework.http.HttpStatus.NOT_FOUND));
        Resultado r = http.redactar(peticion(VersionFlyer.Angulo.ESPEJO));
        assertThat(r.disponible()).isFalse();
        assertThat(r.llegoAlAgente()).isFalse();
    }

    @Test
    @DisplayName("http: sin conexión con el agente, la petición no llegó y no hubo gasto")
    void sinConexion() {
        servidor.expect(requestTo(URL)).andRespond(withException(new java.net.ConnectException("Connection refused")));
        Resultado r = http.redactar(peticion(VersionFlyer.Angulo.ESPEJO));
        assertThat(r.disponible()).isFalse();
        assertThat(r.llegoAlAgente()).isFalse();
    }

    @Test
    @DisplayName("falso: un texto válido por ángulo, sin uso; «El caso» sin caso verificable")
    void falso() {
        RedactorFlyerFalso falso = new RedactorFlyerFalso();
        for (VersionFlyer.Angulo angulo : VersionFlyer.Angulo.values()) {
            Resultado r = falso.redactar(peticion(angulo));
            assertThat(r.disponible()).isTrue();
            ContenidoFlyer c = r.borrador().comprobado();
            assertThat(c.titular()).isNotBlank();
            assertThat(r.uso()).as("el costo queda desconocido").isNull();
            assertThat(r.fotoIdeal()).isNotBlank();
            assertThat(r.sinCaso()).isEqualTo(angulo == VersionFlyer.Angulo.CASO);
            String todo = String.join(" ", c.antetitulo(), c.titular(), c.titularAcento(), c.bajada(),
                    String.valueOf(c.pregunta()), String.join(" ", c.puntos()), c.accion(), String.valueOf(c.pie()));
            assertThat(todo).doesNotContain("!").doesNotContainIgnoringCase("inteligencia artificial")
                    .doesNotContainPattern("\\d{6,}").doesNotContain("http");
        }
    }

    @Test
    @DisplayName("falso: las dos de «El espejo» de una generación salen con titulares distintos, y los dos valen (R20)")
    void falsoDosEspejos() {
        RedactorFlyerFalso falso = new RedactorFlyerFalso();
        ContenidoFlyer uno = falso.redactar(peticion(VersionFlyer.Angulo.ESPEJO)).borrador().comprobado();
        ContenidoFlyer otro = falso.redactar(peticion(VersionFlyer.Angulo.ESPEJO)).borrador().comprobado();
        assertThat(otro.titular()).isNotEqualTo(uno.titular());
        assertThat(otro.pregunta()).doesNotContain("!");
        assertThat(falso.redactar(peticion(VersionFlyer.Angulo.ESPEJO)).borrador().titular()).isEqualTo(uno.titular());
    }
}
