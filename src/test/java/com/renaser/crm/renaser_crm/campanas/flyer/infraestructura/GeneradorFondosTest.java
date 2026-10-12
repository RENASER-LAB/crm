package com.renaser.crm.renaser_crm.campanas.flyer.infraestructura;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.renaser.crm.renaser_crm.campanas.CampanasProperties;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.GeneradorFondos;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.GeneradorFondos.Resultado;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.Map;
import javax.imageio.ImageIO;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** El generador de fondos: OpenAI, el degradado de prueba y el apagado (specs/003, T042). */
class GeneradorFondosTest {

    private static final String URL = "https://api.openai.com/v1/images/generations";
    private static final String CLAVE = "clave-de-prueba";
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0, 0, 13};

    private static CampanasProperties.Fondos config(String clave) {
        return new CampanasProperties.Fondos(null, clave, null, null, null, null);
    }

    private record Montaje(MockRestServiceServer servidor, GeneradorFondosOpenAi generador) {
    }

    private static Montaje openAi(String clave) {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer servidor = MockRestServiceServer.bindTo(builder).build();
        return new Montaje(servidor, new GeneradorFondosOpenAi(builder.build(), config(clave)));
    }

    @Test
    @DisplayName("OpenAI: pide una imagen vertical en calidad media con GPT Image 1 Mini, sin texto ni personas, y lee la imagen y el uso")
    void openAi() {
        Montaje m = openAi(CLAVE);
        m.servidor().expect(requestTo(URL)).andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer " + CLAVE))
                .andExpect(jsonPath("$.model").value("gpt-image-1-mini"))
                .andExpect(jsonPath("$.size").value("1024x1536"))
                .andExpect(jsonPath("$.quality").value("medium"))
                .andExpect(jsonPath("$.n").value(1))
                .andExpect(jsonPath("$.prompt").value(Matchers.allOf(Matchers.startsWith("Un pasillo con luz cálida"),
                        Matchers.containsString("sin logos y sin personas reconocibles"))))
                .andRespond(withSuccess("""
                        {"created":1,"data":[{"b64_json":"%s"}],
                         "usage":{"input_tokens":50,"output_tokens":1056,"input_tokens_details":{"cached_tokens":0}}}"""
                        .formatted(Base64.getEncoder().encodeToString(PNG)), MediaType.APPLICATION_JSON));

        Resultado r = m.generador().generar("Un pasillo con luz cálida al atardecer");

        assertThat(r.disponible()).isTrue();
        assertThat(r.imagen()).isEqualTo(PNG);
        assertThat(r.uso()).isEqualTo(new GeneradorFondos.Uso("gpt-image-1-mini", 50, 0, 1056));
        m.servidor().verify();
    }

    @Test
    @DisplayName("OpenAI sin clave: no se llama y no está disponible")
    void sinClave() {
        Montaje m = openAi(null);
        assertThat(m.generador().disponible()).isFalse();
        Resultado r = m.generador().generar("Un pasillo con luz cálida");
        assertThat(r.disponible()).isFalse();
        assertThat(r.llegoAlServicio()).isFalse();
        m.servidor().verify();
    }

    @Test
    @DisplayName("OpenAI: un 500 o una respuesta sin imagen es «no disponible» y la petición llegó; sin conexión, no llegó")
    void fallos() {
        Montaje m = openAi(CLAVE);
        m.servidor().expect(requestTo(URL)).andRespond(withServerError());
        Resultado error = m.generador().generar("Un pasillo con luz cálida");
        assertThat(error.disponible()).isFalse();
        assertThat(error.llegoAlServicio()).isTrue();

        m.servidor().reset();
        m.servidor().expect(requestTo(URL)).andRespond(withSuccess("""
                {"data":[],"usage":{"input_tokens":50,"output_tokens":0}}""", MediaType.APPLICATION_JSON));
        Resultado vacia = m.generador().generar("Un pasillo con luz cálida");
        assertThat(vacia.disponible()).isFalse();
        assertThat(vacia.uso()).isNotNull();

        m.servidor().reset();
        m.servidor().expect(requestTo(URL)).andRespond(withException(new java.net.ConnectException("refused")));
        assertThat(m.generador().generar("Un pasillo con luz cálida").llegoAlServicio()).isFalse();
    }

    @Test
    @DisplayName("la clave nunca sale en el toString de la configuración")
    void claveOculta() {
        assertThat(config("sk-secreta-123").toString()).doesNotContain("sk-secreta-123").contains("apiKey=***");
        assertThat(config(null).toString()).contains("apiKey=no");
    }

    @Test
    @DisplayName("el falso devuelve un PNG de 1024 × 1536 sin uso; el apagado no está disponible ni llama")
    void falsoYApagado() throws IOException {
        Resultado falso = new GeneradorFondosFalso().generar("Lo que sea");
        BufferedImage imagen = ImageIO.read(new ByteArrayInputStream(falso.imagen()));
        assertThat(imagen.getWidth()).isEqualTo(1024);
        assertThat(imagen.getHeight()).isEqualTo(1536);
        assertThat(falso.uso()).isNull();
        assertThat(falso.llegoAlServicio()).isTrue();

        GeneradorFondosApagado apagado = new GeneradorFondosApagado();
        assertThat(apagado.disponible()).isFalse();
        assertThat(apagado.generar("Lo que sea").llegoAlServicio()).isFalse();
    }

    @Test
    @DisplayName("la configuración elige: apagado por defecto; encendido, el falso en local y OpenAI con modo http")
    void eleccion() {
        FlyersConfig config = new FlyersConfig();
        assertThat(config.generadorFondos(propiedades(false), "http")).isInstanceOf(GeneradorFondosApagado.class);
        assertThat(config.generadorFondos(propiedades(true), "fake")).isInstanceOf(GeneradorFondosFalso.class);
        assertThat(config.generadorFondos(propiedades(true), "http")).isInstanceOf(GeneradorFondosOpenAi.class);
    }

    private static CampanasProperties propiedades(boolean fondosIa) {
        return new CampanasProperties(null, null, null, null, null, null, null, null, null, null, null, null,
                new CampanasProperties.Flyers(fondosIa, Map.of(), null, null, null));
    }
}
