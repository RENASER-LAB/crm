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
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.CorrectorFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.CorrectorFlyer.Resultado;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.CorrectorFlyer.Tipo;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.RedactorFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyer;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** El corrector del chat del flyer: el cliente del agente y el falso de local (specs/003, T064). */
class CorrectorFlyerTest {

    private static final String URL = "http://localhost:8000/agent/corregir-flyer";
    private static final ContenidoFlyer BASE = new ContenidoFlyer("SESIÓN PRIVADA", "Resuelves lo de todos",
            "y lo tuyo espera", "Una tarde para ti.", null, List.of("MENTE"), List.of("Un plan"), "RESERVA TU LUGAR",
            null, null);

    private MockRestServiceServer servidor;
    private CorrectorFlyerHttp http;

    @BeforeEach
    void preparar() {
        RestClient.Builder builder = RestClient.builder();
        servidor = MockRestServiceServer.bindTo(builder).build();
        http = new CorrectorFlyerHttp(builder.build(), "http://localhost:8000/");
    }

    private static CorrectorFlyer.Peticion peticion(String instruccion) {
        return new CorrectorFlyer.Peticion(VersionFlyer.Angulo.ESPEJO, BASE, "Retrato", instruccion,
                new RedactorFlyer.Evento("Dirige tu vida", List.of("Dura cuatro horas.")),
                List.of(new RedactorFlyer.Dia(LocalDate.of(2026, 9, 26), LocalTime.of(17, 0), null, "Auditorio")),
                new RedactorFlyer.Marca("RENASER"), "Ana Torres", 8);
    }

    @Test
    @DisplayName("http: manda la petición con los nombres del contrato y lee un CAMBIO con su texto, su respuesta y su uso")
    void cambio() {
        servidor.expect(requestTo(URL)).andExpect(method(HttpMethod.POST))
                .andExpect(content().json("""
                        {"angulo":"ESPEJO",
                         "contenido":{"antetitulo":"SESIÓN PRIVADA","titular":"Resuelves lo de todos",
                          "titularAcento":"y lo tuyo espera","bajada":"Una tarde para ti.","etiquetas":["MENTE"],
                          "puntos":["Un plan"],"accion":"RESERVA TU LUGAR"},
                         "fotoIdeal":"Retrato","instruccion":"El titular más corto",
                         "evento":{"nombre":"Dirige tu vida","info":["Dura cuatro horas."]},
                         "dias":[{"fecha":"2026-09-26","inicio":"17:00","sede":"Auditorio"}],
                         "marca":{"nombre":"RENASER"},"ponente":"Ana Torres","titularMaxPalabras":8}"""))
                .andRespond(withSuccess("""
                        {"disponible":true,"tipo":"CAMBIO","respuesta":"Acorté el titular.",
                         "contenido":{"antetitulo":"SESIÓN PRIVADA","titular":"Resuelves todo","titularAcento":"menos lo tuyo",
                          "bajada":"Una tarde para ti.","puntos":["Un plan"],"accion":"RESERVA TU LUGAR"},
                         "fotoIdeal":"Retrato","titularSobra":null,
                         "uso":{"modelo":"deepseek-flash","tokensEntrada":1200,"tokensEntradaCache":800,"tokensSalida":300}}""",
                        MediaType.APPLICATION_JSON));

        Resultado r = http.corregir(peticion("El titular más corto"));

        assertThat(r.disponible()).isTrue();
        assertThat(r.tipo()).isEqualTo(Tipo.CAMBIO);
        assertThat(r.respuesta()).isEqualTo("Acorté el titular.");
        assertThat(r.borrador().comprobado().titular()).isEqualTo("Resuelves todo");
        assertThat(r.fotoIdeal()).isEqualTo("Retrato");
        assertThat(r.uso()).isEqualTo(new RedactorFlyer.Uso("deepseek-flash", 1200, 800, 300));
        servidor.verify();
    }

    @Test
    @DisplayName("http: RESPUESTA y NO_PERMITIDO llegan sin texto, con lo que lee la persona")
    void respuestaYNoPermitido() {
        servidor.expect(requestTo(URL)).andRespond(withSuccess("""
                {"disponible":true,"tipo":"RESPUESTA","respuesta":"Está claro.","contenido":null}""",
                MediaType.APPLICATION_JSON));
        Resultado respuesta = http.corregir(peticion("¿Qué te parece?"));
        assertThat(respuesta.tipo()).isEqualTo(Tipo.RESPUESTA);
        assertThat(respuesta.respuesta()).isEqualTo("Está claro.");
        assertThat(respuesta.borrador()).isNull();

        servidor.reset();
        // Aunque el agente mandara un texto con NO_PERMITIDO, sin CAMBIO no se usa.
        servidor.expect(requestTo(URL)).andRespond(withSuccess("""
                {"disponible":true,"tipo":"NO_PERMITIDO","respuesta":"Los cupos se cambian en la pantalla.",
                 "contenido":{"antetitulo":"X","titular":"Y","titularAcento":"Z","bajada":"B","puntos":["P"],"accion":"A"}}""",
                MediaType.APPLICATION_JSON));
        Resultado no = http.corregir(peticion("Quedan 10 cupos"));
        assertThat(no.disponible()).isTrue();
        assertThat(no.tipo()).isEqualTo(Tipo.NO_PERMITIDO);
        assertThat(no.borrador()).isNull();
    }

    @Test
    @DisplayName("http: «no disponible» trae su motivo y su uso; un CAMBIO sin texto o un tipo raro tampoco valen")
    void noDisponible() {
        servidor.expect(requestTo(URL)).andRespond(withSuccess("""
                {"disponible":false,"motivo":"barreras:exclamacion",
                 "uso":{"modelo":"deepseek-flash","tokensEntrada":3000,"tokensEntradaCache":null,"tokensSalida":900}}""",
                MediaType.APPLICATION_JSON));
        Resultado r = http.corregir(peticion("Más alegre"));
        assertThat(r.disponible()).isFalse();
        assertThat(r.motivo()).isEqualTo("barreras:exclamacion");
        assertThat(r.uso()).isEqualTo(new RedactorFlyer.Uso("deepseek-flash", 3000, null, 900));
        assertThat(r.llegoAlAgente()).isTrue();

        servidor.reset();
        servidor.expect(requestTo(URL)).andRespond(withSuccess("""
                {"disponible":true,"tipo":"CAMBIO","respuesta":"Hecho."}""", MediaType.APPLICATION_JSON));
        assertThat(http.corregir(peticion("Más alegre")).disponible()).isFalse();

        servidor.reset();
        servidor.expect(requestTo(URL)).andRespond(withSuccess("""
                {"disponible":true,"tipo":"OTRA_COSA","respuesta":"Hecho."}""", MediaType.APPLICATION_JSON));
        assertThat(http.corregir(peticion("Más alegre")).disponible()).isFalse();
    }

    @Test
    @DisplayName("http: un 500 o una respuesta rota es «no disponible» y llegó; un 4xx o sin conexión, no llegó ni gastó")
    void fallas() {
        servidor.expect(requestTo(URL)).andRespond(withServerError());
        assertThat(http.corregir(peticion("Más alegre"))).isEqualTo(Resultado.noDisponible("agente no disponible"));

        servidor.reset();
        servidor.expect(requestTo(URL)).andRespond(withSuccess("no es json", MediaType.APPLICATION_JSON));
        Resultado roto = http.corregir(peticion("Más alegre"));
        assertThat(roto.disponible()).isFalse();
        assertThat(roto.llegoAlAgente()).isTrue();

        servidor.reset();
        servidor.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertThat(http.corregir(peticion("Más alegre")).llegoAlAgente()).isFalse();

        servidor.reset();
        servidor.expect(requestTo(URL)).andRespond(withException(new java.net.ConnectException("Connection refused")));
        assertThat(http.corregir(peticion("Más alegre"))).isEqualTo(Resultado.sinLlamada("agente no disponible"));
    }

    // ---- el falso

    @ParameterizedTest
    @ValueSource(strings = {"Pon la fecha", "Cambia la hora", "Agrega el WhatsApp", "Pon el @ de la marca",
            "Cambia el diseño a dorado", "Otra foto", "Su rol es coach", "Quedan pocos cupos", "Que sea virtual"})
    @DisplayName("falso: lo que no se cambia desde el chat es NO_PERMITIDO, sin texto")
    void falsoNoPermitido(String instruccion) {
        Resultado r = new CorrectorFlyerFalso().corregir(peticion(instruccion));
        assertThat(r.disponible()).isTrue();
        assertThat(r.tipo()).isEqualTo(Tipo.NO_PERMITIDO);
        assertThat(r.respuesta()).isEqualTo(CorrectorFlyerFalso.NO_SE_PUEDE);
        assertThat(r.borrador()).isNull();
    }

    @Test
    @DisplayName("falso: una pregunta se contesta; lo demás cambia el titular, alternando, y deja lo demás igual")
    void falsoRespuestaYCambio() {
        CorrectorFlyerFalso falso = new CorrectorFlyerFalso();
        Resultado pregunta = falso.corregir(peticion("¿Qué te parece?"));
        assertThat(pregunta.tipo()).isEqualTo(Tipo.RESPUESTA);
        assertThat(pregunta.borrador()).isNull();

        // «ahora» no es «hora», ni «control» es «rol».
        Resultado cambio = falso.corregir(peticion("Hazlo más directo ahora, con más control"));
        assertThat(cambio.tipo()).isEqualTo(Tipo.CAMBIO);
        assertThat(cambio.respuesta()).isEqualTo(CorrectorFlyerFalso.CAMBIADO);
        ContenidoFlyer nuevo = cambio.borrador().comprobado();
        assertThat(nuevo.titular()).isEqualTo(CorrectorFlyerFalso.TITULAR);
        assertThat(nuevo.bajada()).isEqualTo(BASE.bajada());
        assertThat(nuevo.puntos()).isEqualTo(BASE.puntos());
        assertThat(cambio.uso()).isNull();
        assertThat(cambio.llegoAlAgente()).isTrue();

        ContenidoFlyer yaCambiado = new ContenidoFlyer(BASE.antetitulo(), CorrectorFlyerFalso.TITULAR,
                BASE.titularAcento(), BASE.bajada(), null, BASE.etiquetas(), BASE.puntos(), BASE.accion(), null, null);
        CorrectorFlyer.Peticion otra = new CorrectorFlyer.Peticion(VersionFlyer.Angulo.ESPEJO, yaCambiado, null,
                "Otra vez", new RedactorFlyer.Evento("Dirige tu vida", List.of()), List.of(),
                new RedactorFlyer.Marca("RENASER"), null, 8);
        assertThat(falso.corregir(otra).borrador().titular()).isEqualTo(CorrectorFlyerFalso.OTRO_TITULAR);
    }
}
