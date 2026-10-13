package com.renaser.crm.renaser_crm.redes.infraestructura;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.RequestMatcher;
import org.springframework.web.client.RestClient;

import com.renaser.crm.renaser_crm.redes.aplicacion.FalloTiktok;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * El cliente HTTP de TikTok contra un TikTok simulado (specs/007, T015): ninguna petición sale a la red y
 * todos los valores son inventados. Cada prueba comprueba el método y la URL de lo que se pide, y al final
 * que ningún secreto aparece en una URL, en un mensaje de error ni en la salida (SC-004).
 */
@ExtendWith(OutputCaptureExtension.class)
class ClienteTiktokTest {

    private static final String BASE = "https://tiktok.prueba";
    private static final String CLIENTE = "CLIENTE-DE-PRUEBA";
    private static final String SECRETO = "SECRETO-DE-PRUEBA-123";
    private static final String ACCESO = "ACCESO-DE-PRUEBA-456";
    private static final String RENOVACION = "RENOVACION-DE-PRUEBA-789";
    private static final String CODIGO = "CODIGO-DE-PRUEBA";
    private static final String VUELTA = "https://crm.prueba/api/redes/tiktok/callback";
    private static final List<String> SECRETOS = List.of(CLIENTE, SECRETO, ACCESO, RENOVACION, CODIGO);
    private static final List<String> CAMPOS = List.of("open_id", "username", "follower_count");

    private MockRestServiceServer tiktok;
    private ClienteTiktok cliente;
    private CapturedOutput salida;

    @BeforeEach
    void preparar(CapturedOutput salida) {
        this.salida = salida;
        RestClient.Builder builder = RestClient.builder();
        tiktok = MockRestServiceServer.bindTo(builder).build();
        cliente = new ClienteTiktok(builder.build(), BASE + "/", CLIENTE, SECRETO, JsonMapper.builder().build(),
                Duration.ZERO);
    }

    /** Pase lo que pase, ningún secreto en la salida (SC-004). */
    @AfterEach
    void sinSecretosEnLaSalida() {
        SECRETOS.forEach(s -> assertThat(salida.getAll()).as("salida").doesNotContain(s));
    }

    /** Ni la URL ni la cabecera de un formulario llevan un secreto: van en el cuerpo. */
    private static RequestMatcher sinSecretosEnLaUrl() {
        return pedido -> SECRETOS.forEach(s -> assertThat(pedido.getURI().toString()).doesNotContain(s));
    }

    private static RequestMatcher cuerpoSinAcceso() {
        return pedido -> assertThat(((MockClientHttpRequest) pedido).getBodyAsString(StandardCharsets.UTF_8))
                .doesNotContain(ACCESO);
    }

    private static String sobre(String codigo, String mensaje) {
        return """
                {"data":{},"error":{"code":"%s","message":"%s","log_id":"202610131200000A1B2C3D4E5F"}}
                """.formatted(codigo, mensaje);
    }

    private static void sinSecretos(Throwable e) {
        SECRETOS.forEach(s -> assertThat(e.getMessage()).doesNotContain(s));
    }

    // ------------------------------------------------------------------ los cinco destinos

    @Test
    @DisplayName("solo hay cinco destinos, con su método y su ruta, y ninguno fuera de /v2/oauth, user/info y video/list")
    void cincoDestinos() {
        assertThat(EndpointTiktok.values()).hasSize(5);
        assertThat(EndpointTiktok.CANJE.metodo()).isEqualTo(HttpMethod.POST);
        assertThat(EndpointTiktok.CANJE.ruta()).isEqualTo("/v2/oauth/token/");
        assertThat(EndpointTiktok.RENOVACION.ruta()).isEqualTo("/v2/oauth/token/");
        assertThat(EndpointTiktok.RETIRADA.ruta()).isEqualTo("/v2/oauth/revoke/");
        assertThat(EndpointTiktok.USUARIO.metodo()).isEqualTo(HttpMethod.GET);
        assertThat(EndpointTiktok.USUARIO.ruta()).isEqualTo("/v2/user/info/");
        assertThat(EndpointTiktok.VIDEOS.metodo()).isEqualTo(HttpMethod.POST);
        assertThat(EndpointTiktok.VIDEOS.ruta()).isEqualTo("/v2/video/list/");
        assertThat(EndpointTiktok.API).isEqualTo("https://open.tiktokapis.com");
    }

    @Test
    @DisplayName("canjear: POST de formulario con el secreto y el código en el cuerpo, nunca en la URL ni en una cabecera")
    void canjear() {
        tiktok.expect(once(), requestTo(BASE + "/v2/oauth/token/"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_FORM_URLENCODED))
                .andExpect(content().formDataContains(Map.of(
                        "client_key", CLIENTE,
                        "client_secret", SECRETO,
                        "code", CODIGO,
                        "grant_type", "authorization_code",
                        "redirect_uri", VUELTA)))
                .andExpect(headerDoesNotExist("Authorization"))
                .andExpect(sinSecretosEnLaUrl())
                .andRespond(withSuccess("""
                        {"access_token":"%s","expires_in":86400,"open_id":"open-id-de-prueba",
                         "refresh_expires_in":31536000,"refresh_token":"%s",
                         "scope":"user.info.basic,video.list","token_type":"Bearer"}
                        """.formatted(ACCESO, RENOVACION), MediaType.APPLICATION_JSON));

        JsonNode res = cliente.canjear(CODIGO, VUELTA);

        assertThat(res.path("access_token").asString()).isEqualTo(ACCESO);
        assertThat(res.path("expires_in").asLong()).isEqualTo(86_400L);
        tiktok.verify();
    }

    @Test
    @DisplayName("renovar: POST de formulario con el permiso de renovación en el cuerpo")
    void renovar() {
        tiktok.expect(once(), requestTo(BASE + "/v2/oauth/token/"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().formDataContains(Map.of(
                        "client_key", CLIENTE,
                        "client_secret", SECRETO,
                        "grant_type", "refresh_token",
                        "refresh_token", RENOVACION)))
                .andExpect(headerDoesNotExist("Authorization"))
                .andExpect(sinSecretosEnLaUrl())
                .andRespond(withSuccess("{\"access_token\":\"OTRO\",\"refresh_token\":\"OTRA\"}", MediaType.APPLICATION_JSON));

        assertThat(cliente.renovar(RENOVACION).path("refresh_token").asString()).isEqualTo("OTRA");
        tiktok.verify();
    }

    @Test
    @DisplayName("retirar: POST de formulario a /v2/oauth/revoke/; TikTok responde vacío y vale")
    void retirar() {
        tiktok.expect(once(), requestTo(BASE + "/v2/oauth/revoke/"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().formDataContains(Map.of("client_key", CLIENTE, "client_secret", SECRETO,
                        "token", ACCESO)))
                .andExpect(headerDoesNotExist("Authorization"))
                .andExpect(sinSecretosEnLaUrl())
                .andRespond(withSuccess());

        cliente.retirar(ACCESO);
        tiktok.verify();
    }

    @Test
    @DisplayName("el perfil: GET con los campos en la URL y el permiso solo en Authorization: Bearer")
    void usuario() {
        tiktok.expect(once(), requestTo(BASE + "/v2/user/info/?fields=open_id,username,follower_count"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer " + ACCESO))
                .andExpect(sinSecretosEnLaUrl())
                .andRespond(withSuccess("""
                        {"data":{"user":{"username":"renaser_demo","follower_count":12000}},
                         "error":{"code":"ok","message":"","log_id":"202610131200000A1B2C3D4E5F"}}
                        """, MediaType.APPLICATION_JSON));

        JsonNode res = cliente.usuario(ACCESO, CAMPOS);

        assertThat(res.path("data").path("user").path("follower_count").asLong()).isEqualTo(12_000L);
        tiktok.verify();
    }

    @Test
    @DisplayName("los vídeos: POST con JSON, como mucho 20 por página, el cursor solo si lo hay y el permiso en la cabecera")
    void videos() {
        tiktok.expect(once(), requestTo(BASE + "/v2/video/list/?fields=id,view_count"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().json("{\"max_count\":20}", JsonCompareMode.STRICT))
                .andExpect(header("Authorization", "Bearer " + ACCESO))
                .andExpect(cuerpoSinAcceso())
                .andExpect(sinSecretosEnLaUrl())
                .andRespond(withSuccess("""
                        {"data":{"videos":[{"id":"7000000000000000001","view_count":10}],
                                 "cursor":1760000000000,"has_more":true},
                         "error":{"code":"ok","message":"","log_id":"202610131200000A1B2C3D4E5F"}}
                        """, MediaType.APPLICATION_JSON));
        tiktok.expect(once(), requestTo(BASE + "/v2/video/list/?fields=id,view_count"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().json("{\"max_count\":5,\"cursor\":1760000000000}", JsonCompareMode.STRICT))
                .andRespond(withSuccess("{\"data\":{\"videos\":[],\"has_more\":false},\"error\":{\"code\":\"ok\"}}",
                        MediaType.APPLICATION_JSON));

        JsonNode primera = cliente.videos(ACCESO, List.of("id", "view_count"), null, 50);
        JsonNode segunda = cliente.videos(ACCESO, List.of("id", "view_count"),
                primera.path("data").path("cursor").asLong(), 5);

        assertThat(primera.path("data").path("has_more").asBoolean()).isTrue();
        assertThat(segunda.path("data").path("has_more").asBoolean()).isFalse();
        tiktok.verify();
    }

    // ------------------------------------------------------------------ los errores

    @Test
    @DisplayName("un permiso que ya no vale (401 access_token_invalid) es Reconectar, con el código y el log_id de TikTok")
    void permisoInvalido() {
        tiktok.expect(once(), requestTo(BASE + "/v2/user/info/?fields=open_id,username,follower_count"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED).contentType(MediaType.APPLICATION_JSON)
                        .body(sobre("access_token_invalid", "The access token " + ACCESO + " is invalid")));

        assertThatThrownBy(() -> cliente.usuario(ACCESO, CAMPOS))
                .isInstanceOfSatisfying(FalloTiktok.Reconectar.class, e -> {
                    assertThat(e.codigoTiktok()).isEqualTo("access_token_invalid");
                    assertThat(e.logId()).isEqualTo("202610131200000A1B2C3D4E5F");
                    sinSecretos(e);
                });
        tiktok.verify();
        assertThat(salida.getAll()).contains("code=access_token_invalid").contains("log_id=202610131200000A1B2C3D4E5F");
    }

    @Test
    @DisplayName("la renovación rechazada (invalid_grant, plano) es Reconectar, sin el texto de TikTok")
    void renovacionRechazada() {
        tiktok.expect(once(), requestTo(BASE + "/v2/oauth/token/"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON).body("""
                        {"error":"invalid_grant","error_description":"Refresh token %s is expired.","log_id":"20261013ABC"}
                        """.formatted(RENOVACION)));

        assertThatThrownBy(() -> cliente.renovar(RENOVACION))
                .isInstanceOfSatisfying(FalloTiktok.Reconectar.class, e -> {
                    assertThat(e.codigoTiktok()).isEqualTo("invalid_grant");
                    assertThat(e.logId()).isEqualTo("20261013ABC");
                    sinSecretos(e);
                });
        tiktok.verify();
    }

    @Test
    @DisplayName("un error de TikTok con 200 y el código en el sobre también cuenta como error")
    void errorEnElSobreCon200() {
        tiktok.expect(once(), requestTo(BASE + "/v2/user/info/?fields=open_id,username,follower_count"))
                .andRespond(withSuccess(sobre("scope_not_authorized", "falta un permiso"), MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> cliente.usuario(ACCESO, CAMPOS)).isInstanceOf(FalloTiktok.Reconectar.class);
        tiktok.verify();
    }

    @Test
    @DisplayName("un 429 se reintenta una vez y, si vuelve, es LimiteDeLlamadas")
    void limiteDosVeces() {
        tiktok.expect(times(2), requestTo(BASE + "/v2/user/info/?fields=open_id,username,follower_count"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).contentType(MediaType.APPLICATION_JSON)
                        .body(sobre("rate_limit_exceeded", "despacio")));

        assertThatThrownBy(() -> cliente.usuario(ACCESO, CAMPOS)).isInstanceOf(FalloTiktok.LimiteDeLlamadas.class);
        tiktok.verify();
        assertThat(salida.getAll()).contains("se reintenta");
    }

    @Test
    @DisplayName("un 429 seguido de una respuesta buena: el reintento la devuelve")
    void limiteUnaVez() {
        tiktok.expect(once(), requestTo(BASE + "/v2/video/list/?fields=id"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        tiktok.expect(once(), requestTo(BASE + "/v2/video/list/?fields=id"))
                .andRespond(withSuccess("{\"data\":{\"videos\":[]},\"error\":{\"code\":\"ok\"}}", MediaType.APPLICATION_JSON));

        assertThat(cliente.videos(ACCESO, List.of("id"), null, 20).path("data").path("videos").isArray()).isTrue();
        tiktok.verify();
    }

    @Test
    @DisplayName("un 5xx se reintenta una vez: si sigue, NoDisponible; si no, la respuesta buena")
    void errorDelServidor() {
        tiktok.expect(times(2), requestTo(BASE + "/v2/oauth/token/"))
                .andExpect(content().formDataContains(Map.of("grant_type", "refresh_token")))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE).body("<html>caído</html>"));

        assertThatThrownBy(() -> cliente.renovar(RENOVACION))
                .isInstanceOf(FalloTiktok.NoDisponible.class).satisfies(ClienteTiktokTest::sinSecretos);
        tiktok.verify();

        tiktok.reset();
        tiktok.expect(once(), requestTo(BASE + "/v2/oauth/token/")).andRespond(withStatus(HttpStatus.BAD_GATEWAY));
        tiktok.expect(once(), requestTo(BASE + "/v2/oauth/token/"))
                .andRespond(withSuccess("{\"access_token\":\"OTRO\"}", MediaType.APPLICATION_JSON));
        assertThat(cliente.renovar(RENOVACION).path("access_token").asString()).isEqualTo("OTRO");
        tiktok.verify();
    }

    @Test
    @DisplayName("el canje con un 5xx se pide una sola vez: el código es de un solo uso y no se reintenta")
    void canjeSinReintentoCon5xx() {
        tiktok.expect(once(), requestTo(BASE + "/v2/oauth/token/"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().formDataContains(Map.of("grant_type", "authorization_code", "code", CODIGO)))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"error\":\"server_error\",\"log_id\":\"20261013ABC\"}"));

        assertThatThrownBy(() -> cliente.canjear(CODIGO, VUELTA))
                .isInstanceOf(FalloTiktok.NoDisponible.class).satisfies(ClienteTiktokTest::sinSecretos);
        // once() no admite una segunda petición: un reintento haría fallar aquí con «no further requests expected».
        tiktok.verify();
        assertThat(salida.getAll()).doesNotContain("se reintenta");
    }

    @Test
    @DisplayName("el canje con un 429 tampoco se reintenta: LimiteDeLlamadas a la primera")
    void canjeSinReintentoCon429() {
        tiktok.expect(once(), requestTo(BASE + "/v2/oauth/token/"))
                .andExpect(content().formDataContains(Map.of("grant_type", "authorization_code")))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));

        assertThatThrownBy(() -> cliente.canjear(CODIGO, VUELTA)).isInstanceOf(FalloTiktok.LimiteDeLlamadas.class);
        tiktok.verify();
        assertThat(salida.getAll()).doesNotContain("se reintenta");
    }

    @Test
    @DisplayName("otro error de TikTok (400 invalid_params) no se reintenta y es NoDisponible")
    void otroError() {
        tiktok.expect(once(), requestTo(BASE + "/v2/video/list/?fields=id"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
                        .body(sobre("invalid_params", "max_count")));

        assertThatThrownBy(() -> cliente.videos(ACCESO, List.of("id"), null, 20))
                .isInstanceOfSatisfying(FalloTiktok.NoDisponible.class,
                        e -> assertThat(e.codigoTiktok()).isEqualTo("invalid_params"));
        tiktok.verify();
    }

    @Test
    @DisplayName("sin conexión con TikTok: NoDisponible, sin reintentar ni repetir el mensaje de la red")
    void sinRed() {
        tiktok.expect(once(), requestTo(BASE + "/v2/oauth/revoke/"))
                .andRespond(withException(new IOException("Connection refused " + ACCESO)));

        assertThatThrownBy(() -> cliente.retirar(ACCESO))
                .isInstanceOf(FalloTiktok.NoDisponible.class).satisfies(ClienteTiktokTest::sinSecretos);
        tiktok.verify();
    }

    @Test
    @DisplayName("una respuesta buena que no es JSON es NoDisponible, sin copiarla en el registro")
    void noEsJson() {
        tiktok.expect(once(), requestTo(BASE + "/v2/user/info/?fields=open_id,username,follower_count"))
                .andRespond(withSuccess("hola " + ACCESO, MediaType.TEXT_PLAIN));

        assertThatThrownBy(() -> cliente.usuario(ACCESO, CAMPOS)).isInstanceOf(FalloTiktok.NoDisponible.class);
        tiktok.verify();
    }

    @Test
    @DisplayName("un código o un log_id con forma rara no llega al registro tal cual")
    void codigoRaro() {
        tiktok.expect(once(), requestTo(BASE + "/v2/user/info/?fields=open_id,username,follower_count"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON).body("""
                        {"error":{"code":"Token %s no vale","log_id":"x y z"}}
                        """.formatted(ACCESO)));

        assertThatThrownBy(() -> cliente.usuario(ACCESO, CAMPOS))
                .isInstanceOfSatisfying(FalloTiktok.NoDisponible.class, e -> {
                    assertThat(e.codigoTiktok()).isEqualTo("(otro)");
                    assertThat(e.logId()).isEqualTo("(otro)");
                });
        assertThat(salida.getAll()).contains("code=(otro)");
    }

    @Test
    @DisplayName("sin la clave de cliente o el secreto, /v2/oauth no se llama: SinApp")
    void sinApp() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer nadie = MockRestServiceServer.bindTo(builder).build();
        ClienteTiktok sinSecreto = new ClienteTiktok(builder.build(), BASE, CLIENTE, "", JsonMapper.builder().build(),
                Duration.ZERO);

        assertThatThrownBy(() -> sinSecreto.canjear(CODIGO, VUELTA)).isInstanceOf(FalloTiktok.SinApp.class);
        nadie.verify();
        assertThat(sinSecreto.toString()).doesNotContain(CLIENTE);
        assertThat(cliente.toString()).doesNotContain(CLIENTE).doesNotContain(SECRETO);
    }
}
