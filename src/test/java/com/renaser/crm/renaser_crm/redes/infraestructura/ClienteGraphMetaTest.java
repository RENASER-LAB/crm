package com.renaser.crm.renaser_crm.redes.infraestructura;

import static com.renaser.crm.renaser_crm.redes.infraestructura.ClienteGraphMeta.parametros;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.client.ExpectedCount.never;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.RequestMatcher;
import org.springframework.test.web.client.ResponseActions;
import org.springframework.web.client.RestClient;

import com.renaser.crm.renaser_crm.redes.aplicacion.FalloMeta;
import com.renaser.crm.renaser_crm.redes.aplicacion.PublicacionNoExiste;

import tools.jackson.databind.json.JsonMapper;

/**
 * El único cliente HTTP de {@code redes} contra una Graph API simulada (specs/008, T010): solo GET, la
 * clave en la cabecera y nunca en la URL (salvo {@code debug_token}), los reintentos, los errores con su
 * motivo, y ninguna de las dos claves en una excepción ni en la salida. Las claves son inventadas.
 */
@ExtendWith(OutputCaptureExtension.class)
class ClienteGraphMetaTest {

    private static final String CLAVE = "CLAVE-DE-PRUEBA-123";
    private static final String CLAVE_PAGINA = "CLAVE-DE-PAGINA-456";
    private static final String BASE = "https://graph.prueba/v26.0";

    private MockRestServiceServer meta;

    private ClienteGraphMeta cliente(String clave) {
        RestClient.Builder builder = RestClient.builder();
        meta = MockRestServiceServer.bindTo(builder).build();
        return new ClienteGraphMeta(builder.build(), BASE + "/", clave, JsonMapper.builder().build(), Duration.ZERO);
    }

    private ClienteGraphMeta cliente() {
        return cliente(CLAVE);
    }

    /** Toda petición a Meta es un GET sin ninguna clave en la URL. */
    private ResponseActions esperar(String ruta) {
        return meta.expect(requestTo(startsWith(BASE + ruta))).andExpect(method(HttpMethod.GET))
                .andExpect(sinClaveEnLaUrl());
    }

    private static RequestMatcher sinClaveEnLaUrl() {
        return pedido -> assertThat(pedido.getURI().toString()).doesNotContain(CLAVE).doesNotContain(CLAVE_PAGINA);
    }

    private static String error(int codigo, Integer subcodigo, String mensaje) {
        return "{\"error\":{\"message\":\"" + mensaje + "\",\"code\":" + codigo
                + (subcodigo == null ? "" : ",\"error_subcode\":" + subcodigo) + "}}";
    }

    private static org.springframework.test.web.client.ResponseCreator conError(int codigo, Integer subcodigo,
                                                                                 String mensaje) {
        return withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
                .body(error(codigo, subcodigo, mensaje));
    }

    @Test
    @DisplayName("un GET con la clave del servidor en la cabecera, los parámetros en la URL y las llaves de fields sin tocar")
    void get() {
        ClienteGraphMeta cliente = cliente();
        esperar("/me/accounts").andExpect(header("Authorization", "Bearer " + CLAVE))
                .andExpect(pedido -> assertThat(URLDecoder.decode(pedido.getURI().getRawQuery(), StandardCharsets.UTF_8))
                        .isEqualTo("fields=id,name,picture{url}"))
                .andRespond(withSuccess("{\"data\":[{\"id\":\"P1\"}]}", MediaType.APPLICATION_JSON));

        assertThat(cliente.get("me/accounts", parametros("fields", "id,name,picture{url}"))
                .path("data").path(0).path("id").asString()).isEqualTo("P1");
        meta.verify();
    }

    @Test
    @DisplayName("la clave de la página se pide con la del servidor, y después va en la cabecera, nunca en la URL")
    void clavePagina() {
        ClienteGraphMeta cliente = cliente();
        esperar("/P1").andExpect(header("Authorization", "Bearer " + CLAVE))
                .andExpect(queryParam("fields", "access_token"))
                .andRespond(withSuccess("{\"access_token\":\"" + CLAVE_PAGINA + "\",\"id\":\"P1\"}",
                        MediaType.APPLICATION_JSON));
        esperar("/P1/posts").andExpect(header("Authorization", "Bearer " + CLAVE_PAGINA))
                .andRespond(withSuccess("{\"data\":[]}", MediaType.APPLICATION_JSON));

        String clavePagina = cliente.clavePagina("P1");
        assertThat(clavePagina).isEqualTo(CLAVE_PAGINA);
        assertThat(cliente.get("P1/posts", parametros("limit", "25"), clavePagina).path("data").isArray()).isTrue();
        meta.verify();
    }

    @Test
    @DisplayName("si Meta no da la clave de la página, Meta no está disponible y no se sigue")
    void sinClavePagina() {
        ClienteGraphMeta cliente = cliente();
        esperar("/P1").andRespond(withSuccess("{\"id\":\"P1\"}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> cliente.clavePagina("P1")).isInstanceOf(FalloMeta.NoDisponible.class)
                .hasMessageContaining("clave de la página P1");
    }

    @Test
    @DisplayName("debug_token es la única llamada con la clave en la URL (input_token), y sigue siendo GET")
    void depurarClave() {
        ClienteGraphMeta cliente = cliente();
        meta.expect(requestTo(startsWith(BASE + "/debug_token"))).andExpect(method(HttpMethod.GET))
                .andExpect(queryParam("input_token", CLAVE))
                .andRespond(withSuccess("{\"data\":{\"is_valid\":true,\"scopes\":[\"read_insights\"]}}",
                        MediaType.APPLICATION_JSON));

        assertThat(cliente.depurarClave().path("is_valid").asBoolean()).isTrue();
        meta.verify();
    }

    @ParameterizedTest(name = "código {0}")
    @ValueSource(ints = {4, 17, 32, 613, 80001})
    @DisplayName("con un límite de uso (también el 80001 de las páginas) reintenta dos veces y sigue")
    void reintenta(int codigo) {
        ClienteGraphMeta cliente = cliente();
        esperar("/P1/insights").andRespond(conError(codigo, null, "limit reached"));
        esperar("/P1/insights").andRespond(conError(codigo, null, "limit reached"));
        esperar("/P1/insights").andRespond(withSuccess("{\"data\":[{\"name\":\"page_media_view\"}]}",
                MediaType.APPLICATION_JSON));

        assertThat(cliente.get("P1/insights", parametros("metric", "page_media_view"), CLAVE_PAGINA)
                .path("data").size()).isEqualTo(1);
        meta.verify();
    }

    @Test
    @DisplayName("tras dos reintentos con el 80001, Meta no está disponible, con su código")
    void sigueLimitado() {
        ClienteGraphMeta cliente = cliente();
        for (int i = 0; i < 3; i++) {
            esperar("/P1/insights").andRespond(conError(80001, null, "There have been too many calls to this Page"));
        }

        assertThatThrownBy(() -> cliente.get("P1/insights", parametros(), CLAVE_PAGINA))
                .isInstanceOfSatisfying(FalloMeta.NoDisponible.class, e -> {
                    assertThat(e.codigoMeta()).isEqualTo(80001);
                    assertThat(e.getMessage()).contains("too many calls");
                });
        meta.verify();
    }

    @Test
    @DisplayName("un corte de conexión se reintenta; un tiempo agotado no")
    void cortesDeRed() {
        ClienteGraphMeta cliente = cliente();
        esperar("/IG1").andRespond(withException(new IOException("Connection reset")));
        esperar("/IG1").andRespond(withSuccess("{\"username\":\"prueba\"}", MediaType.APPLICATION_JSON));
        assertThat(cliente.get("IG1", parametros()).path("username").asString()).isEqualTo("prueba");
        meta.verify();

        ClienteGraphMeta otro = cliente();
        esperar("/IG1").andRespond(withException(new java.net.SocketTimeoutException("Read timed out")));
        assertThatThrownBy(() -> otro.get("IG1", parametros())).isInstanceOfSatisfying(FalloMeta.NoDisponible.class,
                e -> assertThat(e.codigoMeta()).as("no fue un error de Meta").isNull());
        meta.verify();
    }

    @Test
    @DisplayName("el 190 es una clave inválida, sin reintentar")
    void claveInvalida() {
        ClienteGraphMeta cliente = cliente();
        esperar("/me/accounts").andRespond(conError(190, null, "Error validating access token"));

        assertThatThrownBy(() -> cliente.get("me/accounts", parametros())).isInstanceOf(FalloMeta.ClaveInvalida.class);
        meta.verify();
    }

    @Test
    @DisplayName("el 190 con el subcódigo 2069032 pide la clave de la página: no es una clave vencida")
    void pideClaveDePagina() {
        ClienteGraphMeta cliente = cliente();
        esperar("/P1/posts").andRespond(conError(190, 2069032, "must be called with a Page Access Token"));

        assertThatThrownBy(() -> cliente.get("P1/posts", parametros()))
                .isInstanceOfSatisfying(FalloMeta.NoDisponible.class, e -> {
                    assertThat(e.es(190, 2069032)).isTrue();
                    assertThat(e.getMessage()).contains("Page Access Token");
                });
    }

    @Test
    @DisplayName("el 100/33 es PublicacionNoExiste solo al pedir una publicación; en otra llamada es un fallo de Meta")
    void publicacionNoExiste() {
        ClienteGraphMeta cliente = cliente();
        esperar("/M1").andRespond(conError(100, 33, "Unsupported get request. Object with ID 'M1' does not exist"));
        esperar("/P1_9").andExpect(header("Authorization", "Bearer " + CLAVE_PAGINA))
                .andRespond(conError(100, 33, "Object does not exist"));
        esperar("/IG1").andRespond(conError(100, 33, "Object does not exist"));

        assertThatThrownBy(() -> cliente.getPublicacion("M1", parametros("fields", "id")))
                .isInstanceOf(PublicacionNoExiste.class).isNotInstanceOf(FalloMeta.class)
                .hasMessageContaining("ya no existe");
        assertThatThrownBy(() -> cliente.getPublicacion("P1_9", parametros("fields", "id"), CLAVE_PAGINA))
                .isInstanceOf(PublicacionNoExiste.class);
        assertThatThrownBy(() -> cliente.get("IG1", parametros()))
                .isInstanceOfSatisfying(FalloMeta.NoDisponible.class, e -> assertThat(e.es(100, 33)).isTrue());
        meta.verify();
    }

    @Test
    @DisplayName("el «Fatal» de Instagram llega con su código -1 y su subcódigo 2207086, para darle su motivo")
    void fatalDeInstagram() {
        ClienteGraphMeta cliente = cliente();
        esperar("/M1/insights").andRespond(conError(-1, 2207086, "Fatal"));

        assertThatThrownBy(() -> cliente.get("M1/insights", parametros("metric", "facebook_views")))
                .isInstanceOfSatisfying(FalloMeta.NoDisponible.class, e -> assertThat(e.es(-1, 2207086)).isTrue());
    }

    @Test
    @DisplayName("sin clave no se llama a Meta: falta la clave, y sin la de la página tampoco")
    void sinClave() {
        ClienteGraphMeta cliente = cliente("");
        meta.expect(never(), requestTo(startsWith(BASE)));

        assertThat(cliente.tieneClave()).isFalse();
        assertThatThrownBy(() -> cliente.get("me/accounts", parametros())).isInstanceOf(FalloMeta.SinClave.class);
        assertThatThrownBy(() -> cliente.get("P1/posts", parametros(), null)).isInstanceOf(FalloMeta.SinClave.class);
        meta.verify();
    }

    @Test
    @DisplayName("una respuesta que no es JSON es un fallo de Meta, sin repetir el cuerpo")
    void noEsJson() {
        ClienteGraphMeta cliente = cliente();
        esperar("/IG1").andRespond(withSuccess("<html>" + CLAVE + "</html>", MediaType.TEXT_HTML));

        assertThatThrownBy(() -> cliente.get("IG1", parametros())).isInstanceOf(FalloMeta.NoDisponible.class)
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain(CLAVE));
    }

    @Test
    @DisplayName("SC-006: ni la clave del servidor ni la de la página quedan en una excepción ni en la salida")
    void nuncaLasClaves(CapturedOutput salida) {
        ClienteGraphMeta cliente = cliente();
        esperar("/P1/insights").andRespond(conError(100, null,
                "Invalid token " + CLAVE_PAGINA + " and " + CLAVE + " for this field"));
        esperar("/P1/insights").andRespond(withException(
                new java.net.SocketTimeoutException("Read timed out ?access_token=" + CLAVE_PAGINA)));

        assertThatThrownBy(() -> cliente.get("P1/insights", parametros(), CLAVE_PAGINA))
                .isInstanceOf(FalloMeta.NoDisponible.class)
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain(CLAVE).doesNotContain(CLAVE_PAGINA)
                        .contains("***"));
        assertThatThrownBy(() -> cliente.get("P1/insights", parametros(), CLAVE_PAGINA))
                .isInstanceOf(FalloMeta.NoDisponible.class)
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain(CLAVE_PAGINA).contains("conectar con Meta"));
        assertThat(salida.getAll()).doesNotContain(CLAVE).doesNotContain(CLAVE_PAGINA).contains("redes:");
    }

    @Test
    @DisplayName("borrar quita las dos claves y nunca devuelve null")
    void borrar() {
        ClienteGraphMeta cliente = cliente();
        assertThat(cliente.borrar(CLAVE + " y " + CLAVE_PAGINA, CLAVE_PAGINA)).isEqualTo("*** y ***");
        assertThat(cliente.borrar(null, null)).isEmpty();
        assertThat(cliente("").borrar("sin clave", null)).isEqualTo("sin clave");
    }
}
