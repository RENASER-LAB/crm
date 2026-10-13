package com.renaser.crm.renaser_crm.redes.infraestructura;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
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
import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.RequestMatcher;
import org.springframework.web.client.RestClient;

import com.renaser.crm.renaser_crm.redes.RedesProperties;
import com.renaser.crm.renaser_crm.redes.aplicacion.FalloMeta;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.Clave;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.Publicacion;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.TipoPublicacion;

import tools.jackson.databind.json.JsonMapper;

/**
 * El lector real contra una Graph API simulada (specs/006, T008): ninguna petición sale a la red y la
 * clave es inventada. Lo central es SC-002: la clave nunca aparece en una URL de lectura, en una
 * excepción ni en la salida.
 */
@ExtendWith(OutputCaptureExtension.class)
class LectorInstagramMetaTest {

    private static final String CLAVE = "CLAVE-DE-PRUEBA-123";
    private static final String CLAVE_PAGINA = "CLAVE-DE-PAGINA-456";
    private static final String BASE = "https://graph.prueba/v26.0";
    private static final Instant DESDE = Instant.parse("2026-09-10T15:00:00Z");
    private static final Instant HASTA = Instant.parse("2026-10-10T15:00:00Z");

    private MockRestServiceServer meta;

    private LectorInstagramMeta lector(String clave, boolean enCualquierOrden) {
        RestClient.Builder builder = RestClient.builder();
        meta = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(enCualquierOrden).build();
        return new LectorInstagramMeta(builder.build(), BASE,
                new RedesProperties.Meta(clave, "v26.0", null, null, null), JsonMapper.builder().build(),
                Duration.ZERO);
    }

    private LectorInstagramMeta lector() {
        return lector(CLAVE, false);
    }

    private static RequestMatcher sinClaveEnLaUrl() {
        return pedido -> assertThat(pedido.getURI().toString()).doesNotContain(CLAVE).doesNotContain(CLAVE_PAGINA);
    }

    private static String errorDeMeta(int codigo, String mensaje) {
        return "{\"error\":{\"message\":\"" + mensaje + "\",\"code\":" + codigo + "}}";
    }

    @Test
    @DisplayName("lee las cuentas con la clave en la cabecera y nunca en la URL; sin Instagram, la página no cuenta")
    void cuentas() {
        LectorInstagramMeta lector = lector();
        meta.expect(requestTo(startsWith(BASE + "/me/accounts")))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer " + CLAVE))
                .andExpect(sinClaveEnLaUrl())
                .andExpect(queryParam("limit", "100"))
                .andRespond(withSuccess("""
                        {"data":[
                          {"id":"P1","name":"Renaser Prueba","instagram_business_account":
                             {"id":"IG1","username":"renaser.prueba","followers_count":2360}},
                          {"id":"P2","name":"Página sin Instagram"}]}
                        """, MediaType.APPLICATION_JSON));

        assertThat(lector.cuentas()).singleElement().satisfies(c -> {
            assertThat(c.igId()).isEqualTo("IG1");
            assertThat(c.paginaId()).isEqualTo("P1");
            assertThat(c.usuario()).isEqualTo("renaser.prueba");
            assertThat(c.seguidores()).isEqualTo(2360L);
        });
        meta.verify();
    }

    @Test
    @DisplayName("los totales traducen los nombres de Meta, y una métrica que Meta no da queda nula, no en cero")
    void totales() {
        LectorInstagramMeta lector = lector();
        meta.expect(requestTo(startsWith(BASE + "/IG1/insights")))
                .andExpect(queryParam("metric", containsString("accounts_engaged")))
                .andExpect(queryParam("since", String.valueOf(DESDE.getEpochSecond())))
                .andExpect(queryParam("until", String.valueOf(HASTA.getEpochSecond())))
                .andRespond(withSuccess("""
                        {"data":[{"name":"reach","total_value":{"value":12300}},
                                 {"name":"profile_views","total_value":{"value":410}}]}
                        """, MediaType.APPLICATION_JSON));

        var totales = lector.totales("IG1", DESDE, HASTA);

        assertThat(totales.alcance()).isEqualTo(12300L);
        assertThat(totales.visitasPerfil()).isEqualTo(410L);
        assertThat(totales.clicsSitio()).isNull();
        assertThat(totales.reposts()).isNull();
    }

    @Test
    @DisplayName("con un límite de uso de Meta reintenta dos veces y, si sale bien, sigue")
    void reintenta() {
        LectorInstagramMeta lector = lector();
        for (int i = 0; i < 2; i++) {
            meta.expect(requestTo(startsWith(BASE + "/IG1"))).andRespond(withStatus(HttpStatus.BAD_REQUEST)
                    .contentType(MediaType.APPLICATION_JSON).body(errorDeMeta(17, "User request limit reached")));
        }
        meta.expect(requestTo(startsWith(BASE + "/IG1"))).andRespond(withSuccess(
                "{\"username\":\"renaser.prueba\",\"followers_count\":74}", MediaType.APPLICATION_JSON));

        assertThat(lector.perfil("IG1").seguidores()).isEqualTo(74L);
        meta.verify();
    }

    @Test
    @DisplayName("tras dos reintentos con el límite de uso, Meta no está disponible")
    void sigueLimitado() {
        LectorInstagramMeta lector = lector();
        for (int i = 0; i < 3; i++) {
            meta.expect(requestTo(startsWith(BASE + "/IG1"))).andRespond(withStatus(HttpStatus.BAD_REQUEST)
                    .contentType(MediaType.APPLICATION_JSON).body(errorDeMeta(4, "Application request limit reached")));
        }

        assertThatThrownBy(() -> lector.perfil("IG1")).isInstanceOf(FalloMeta.NoDisponible.class)
                .hasMessageContaining("limit");
        meta.verify();
    }

    @Test
    @DisplayName("el código 190 es una clave inválida, sin reintentar")
    void claveInvalida() {
        LectorInstagramMeta lector = lector();
        meta.expect(requestTo(startsWith(BASE + "/me/accounts"))).andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON).body(errorDeMeta(190, "Error validating access token")));

        assertThatThrownBy(lector::cuentas).isInstanceOf(FalloMeta.ClaveInvalida.class);
        meta.verify();
    }

    @Test
    @DisplayName("sin clave no se llama a Meta: falta la clave")
    void sinClave() {
        LectorInstagramMeta lector = lector("", false);
        meta.expect(never(), requestTo(startsWith(BASE)));

        assertThat(lector.estadoClave().clave()).isEqualTo(Clave.FALTA);
        assertThatThrownBy(lector::cuentas).isInstanceOf(FalloMeta.SinClave.class);
        meta.verify();
    }

    @Test
    @DisplayName("un corte de conexión de Meta se reintenta; un tiempo agotado no")
    void cortesDeRed() {
        LectorInstagramMeta lector = lector();
        meta.expect(requestTo(startsWith(BASE + "/IG1"))).andRespond(withException(new IOException("Connection reset")));
        meta.expect(requestTo(startsWith(BASE + "/IG1"))).andRespond(withSuccess(
                "{\"username\":\"renaser.prueba\",\"followers_count\":74}", MediaType.APPLICATION_JSON));
        assertThat(lector.perfil("IG1").seguidores()).isEqualTo(74L);
        meta.verify();

        LectorInstagramMeta otro = lector();
        meta.expect(requestTo(startsWith(BASE + "/IG1")))
                .andRespond(withException(new java.net.SocketTimeoutException("Read timed out")));
        assertThatThrownBy(() -> otro.perfil("IG1")).isInstanceOf(FalloMeta.NoDisponible.class)
                .hasMessageContaining("Read timed out");
        meta.verify();
    }

    @Test
    @DisplayName("SC-002: un error de Meta o de red que repite la clave no la deja en la excepción ni en la salida")
    void nuncaLaClave(CapturedOutput salida) {
        LectorInstagramMeta lector = lector();
        meta.expect(requestTo(startsWith(BASE + "/IG1"))).andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body(errorDeMeta(100, "Invalid OAuth access token " + CLAVE + " for this field")));
        meta.expect(requestTo(startsWith(BASE + "/IG1"))).andRespond(
                withException(new java.net.SocketTimeoutException("Read timed out on GET https://graph.prueba?access_token=" + CLAVE)));

        assertThatThrownBy(() -> lector.perfil("IG1")).isInstanceOf(FalloMeta.NoDisponible.class)
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain(CLAVE).contains("***"));
        assertThatThrownBy(() -> lector.perfil("IG1")).isInstanceOf(FalloMeta.NoDisponible.class)
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain(CLAVE).contains("conectar con Meta"));
        assertThat(salida.getAll()).doesNotContain(CLAVE).contains("redes:");
    }

    @Test
    @DisplayName("el estado de la clave: válida sin vencimiento, temporal con su fecha, o inválida")
    void estadoClave() {
        LectorInstagramMeta lector = lector();
        meta.expect(requestTo(startsWith(BASE + "/debug_token"))).andExpect(queryParam("input_token", CLAVE))
                .andRespond(withSuccess("{\"data\":{\"is_valid\":true,\"expires_at\":0}}", MediaType.APPLICATION_JSON));
        meta.expect(requestTo(startsWith(BASE + "/debug_token")))
                .andRespond(withSuccess("{\"data\":{\"is_valid\":true,\"expires_at\":1791900000}}",
                        MediaType.APPLICATION_JSON));
        meta.expect(requestTo(startsWith(BASE + "/debug_token")))
                .andRespond(withSuccess("{\"data\":{\"is_valid\":false}}", MediaType.APPLICATION_JSON));

        assertThat(lector.estadoClave().clave()).isEqualTo(Clave.VALIDA);
        var temporal = lector.estadoClave();
        assertThat(temporal.clave()).isEqualTo(Clave.TEMPORAL);
        assertThat(temporal.venceEn()).isEqualTo(Instant.ofEpochSecond(1791900000L));
        assertThat(lector.estadoClave().clave()).isEqualTo(Clave.INVALIDA);
    }

    @Test
    @DisplayName("specs/008, T027: el estado lee los permisos de data.scopes, solo sus nombres; inválida o sin scopes, nulos")
    void estadoConPermisos(CapturedOutput salida) {
        LectorInstagramMeta lector = lector();
        meta.expect(requestTo(startsWith(BASE + "/debug_token"))).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {"data":{"is_valid":true,"expires_at":0,"type":"SYSTEM_USER",
                          "scopes":["pages_show_list","instagram_basic","pages_read_engagement","public_profile"],
                          "granular_scopes":[{"scope":"pages_show_list"}]}}
                        """, MediaType.APPLICATION_JSON));
        meta.expect(requestTo(startsWith(BASE + "/debug_token")))
                .andRespond(withSuccess("{\"data\":{\"is_valid\":true,\"expires_at\":1791900000,\"scopes\":[]}}",
                        MediaType.APPLICATION_JSON));
        meta.expect(requestTo(startsWith(BASE + "/debug_token")))
                .andRespond(withSuccess("{\"data\":{\"is_valid\":false,\"scopes\":[\"pages_show_list\"]}}",
                        MediaType.APPLICATION_JSON));
        meta.expect(requestTo(startsWith(BASE + "/debug_token")))
                .andRespond(withSuccess("{\"data\":{\"is_valid\":true,\"expires_at\":0}}", MediaType.APPLICATION_JSON));

        var valida = lector.estadoClave();
        assertThat(valida.clave()).isEqualTo(Clave.VALIDA);
        assertThat(valida.permisos())
                .containsExactly("pages_show_list", "instagram_basic", "pages_read_engagement", "public_profile");
        assertThat(valida.toString()).doesNotContain(CLAVE);

        var temporal = lector.estadoClave();
        assertThat(temporal.clave()).isEqualTo(Clave.TEMPORAL);
        assertThat(temporal.permisos()).isEmpty();
        assertThat(lector.estadoClave().permisos()).as("una clave inválida no tiene permisos que valgan").isNull();
        assertThat(lector.estadoClave().permisos()).as("sin scopes no se sabe: nulo, no vacío").isNull();
        assertThat(salida.getAll()).doesNotContain(CLAVE);
        meta.verify();
    }

    @Test
    @DisplayName("publicaciones: tipo, primera línea, fecha de Meta, segundos del reel y, sin estadísticas, los me gusta del objeto")
    void publicaciones() {
        LectorInstagramMeta lector = lector(CLAVE, true);
        meta.expect(requestTo(startsWith(BASE + "/IG1/media"))).andExpect(sinClaveEnLaUrl())
                .andRespond(withSuccess("""
                        {"data":[
                          {"id":"M1","caption":"Primera línea del reel\\nsegunda línea","media_type":"VIDEO",
                           "media_product_type":"REELS","timestamp":"2026-10-01T12:30:00+0000",
                           "permalink":"https://www.instagram.com/reel/M1/","like_count":50,"comments_count":4},
                          {"id":"M2","caption":"Un carrusel","media_type":"CAROUSEL_ALBUM","media_product_type":"FEED",
                           "timestamp":"2025-01-05T08:00:00+0000","permalink":"https://www.instagram.com/p/M2/",
                           "like_count":15,"comments_count":2}]}
                        """, MediaType.APPLICATION_JSON));
        meta.expect(requestTo(startsWith(BASE + "/M1/insights")))
                .andExpect(queryParam("metric", containsString("ig_reels_avg_watch_time")))
                .andRespond(withSuccess("""
                        {"data":[{"name":"reach","values":[{"value":1800}]},
                                 {"name":"likes","values":[{"value":61}]},
                                 {"name":"ig_reels_avg_watch_time","values":[{"value":7350}]}]}
                        """, MediaType.APPLICATION_JSON));
        meta.expect(requestTo(startsWith(BASE + "/M2/insights"))).andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON).body(errorDeMeta(100, "Media posted before business account")));

        var lista = lector.publicaciones("IG1");

        Publicacion reel = lista.get(0);
        assertThat(reel.tipo()).isEqualTo(TipoPublicacion.REEL);
        assertThat(reel.texto()).isEqualTo("Primera línea del reel");
        assertThat(reel.publicadaEn()).isEqualTo(Instant.parse("2026-10-01T12:30:00Z"));
        assertThat(reel.alcance()).isEqualTo(1800L);
        assertThat(reel.meGusta()).isEqualTo(61L);
        assertThat(reel.segundosMedios()).isEqualTo(7.4);

        Publicacion carrusel = lista.get(1);
        assertThat(carrusel.tipo()).isEqualTo(TipoPublicacion.CARRUSEL);
        assertThat(carrusel.alcance()).isNull();
        assertThat(carrusel.meGusta()).isEqualTo(15L);
        assertThat(carrusel.segundosMedios()).isNull();
        meta.verify();
    }

    @Test
    @DisplayName("conversaciones: con la clave de la página, para en la primera antigua, y si falla lo dice sin las claves")
    void conversaciones() {
        LectorInstagramMeta lector = lector();
        meta.expect(requestTo(startsWith(BASE + "/P1"))).andExpect(header("Authorization", "Bearer " + CLAVE))
                .andRespond(withSuccess("{\"access_token\":\"" + CLAVE_PAGINA + "\"}", MediaType.APPLICATION_JSON));
        meta.expect(requestTo(startsWith(BASE + "/P1/conversations")))
                .andExpect(header("Authorization", "Bearer " + CLAVE_PAGINA)).andExpect(sinClaveEnLaUrl())
                .andExpect(queryParam("platform", "instagram"))
                .andRespond(withSuccess("""
                        {"data":[{"updated_time":"2026-10-09T10:00:00+0000"},{"updated_time":"2026-10-01T10:00:00+0000"}],
                         "paging":{"cursors":{"after":"C1"},"next":"https://graph.prueba/siguiente"}}
                        """, MediaType.APPLICATION_JSON));
        meta.expect(requestTo(startsWith(BASE + "/P1/conversations"))).andExpect(queryParam("after", "C1"))
                .andRespond(withSuccess("""
                        {"data":[{"updated_time":"2026-09-20T10:00:00+0000"},{"updated_time":"2026-08-01T10:00:00+0000"}]}
                        """, MediaType.APPLICATION_JSON));

        assertThat(lector.conversaciones("P1", DESDE).cantidad()).isEqualTo(3L);
        meta.verify();

        LectorInstagramMeta otro = lector();
        meta.expect(requestTo(startsWith(BASE + "/P1")))
                .andRespond(withSuccess("{\"access_token\":\"" + CLAVE_PAGINA + "\"}", MediaType.APPLICATION_JSON));
        meta.expect(requestTo(startsWith(BASE + "/P1/conversations"))).andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body(errorDeMeta(1, "Please reduce the amount of data " + CLAVE_PAGINA)));

        var caida = otro.conversaciones("P1", DESDE);
        assertThat(caida.cantidad()).isNull();
        assertThat(caida.motivo()).doesNotContain(CLAVE_PAGINA).contains("reduce the amount");
    }

    @Test
    @DisplayName("el crecimiento: nuevos y los que se fueron; si Meta no lo da (menos de 100 seguidores), vacío")
    void crecimiento() {
        LectorInstagramMeta lector = lector();
        meta.expect(requestTo(startsWith(BASE + "/IG1/insights")))
                .andExpect(queryParam("metric", "follows_and_unfollows"))
                .andRespond(withSuccess("""
                        {"data":[{"total_value":{"breakdowns":[{"results":[
                          {"dimension_values":["FOLLOWER"],"value":48},{"dimension_values":["NON_FOLLOWER"],"value":12}]}]}}]}
                        """, MediaType.APPLICATION_JSON));
        meta.expect(requestTo(startsWith(BASE + "/IG1/insights"))).andExpect(queryParam("metric", "follower_count"))
                .andRespond(withSuccess("""
                        {"data":[{"values":[{"value":3,"end_time":"2026-10-09T07:00:00+0000"},
                                            {"value":5,"end_time":"2026-10-10T07:00:00+0000"}]}]}
                        """, MediaType.APPLICATION_JSON));
        meta.expect(requestTo(startsWith(BASE + "/IG2/insights"))).andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON).body(errorDeMeta(100, "Not enough followers")));

        var crecimiento = lector.crecimientoSeguidores("IG1", DESDE, HASTA).orElseThrow();
        assertThat(crecimiento.neto()).isEqualTo(36L);
        assertThat(crecimiento.nuevosPorDia()).extracting(p -> p.valor()).containsExactly(3L, 5L);
        assertThat(lector.crecimientoSeguidores("IG2", DESDE, HASTA)).isEmpty();
    }
}
