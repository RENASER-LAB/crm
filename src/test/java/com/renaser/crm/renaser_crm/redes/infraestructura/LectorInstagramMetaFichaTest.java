package com.renaser.crm.renaser_crm.redes.infraestructura;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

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
import org.springframework.test.web.client.ResponseActions;
import org.springframework.web.client.RestClient;

import com.renaser.crm.renaser_crm.redes.aplicacion.FalloMeta;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.AvisoFicha;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.FichaInstagram;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Motivo;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Parte;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.TipoMedio;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.TipoPublicacion;
import com.renaser.crm.renaser_crm.redes.aplicacion.PublicacionNoExiste;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;

import tools.jackson.databind.json.JsonMapper;

/**
 * La ficha de Instagram del lector real contra una Graph API simulada (specs/008, T018; research R6 y R7),
 * con las formas de respuesta vistas en el sondeo (V9, V10). Ninguna petición sale a la red y la clave es
 * inventada. Los grupos van a la vez, así que las peticiones se esperan en cualquier orden y se distinguen
 * por su {@code metric}. Cada una tiene que ser un GET, con la clave en la cabecera y nunca en la URL.
 */
@ExtendWith(OutputCaptureExtension.class)
class LectorInstagramMetaFichaTest {

    private static final String CLAVE = "CLAVE-DE-PRUEBA-123";
    private static final String BASE = "https://graph.prueba/v26.0";
    private static final Instant AHORA = Instant.parse("2026-10-12T15:00:00Z");

    private static final String BASE_METRICAS = "views,reach,total_interactions,likes,comments,shares,saved";
    private static final String PERFIL = "follows,profile_visits";
    private static final String PROMOCION = "total_views,total_likes,total_comments";
    private static final String REPRODUCCION = "ig_reels_avg_watch_time,ig_reels_video_view_total_time";

    /** El «Fatal» de {@code facebook_views} cuando no se publicó también en Facebook (sondeo V9). */
    private static final String FATAL = """
            {"error":{"message":"Fatal","type":"OAuthException","code":-1,"error_subcode":2207086,"is_transient":false}}""";

    private MockRestServiceServer meta;

    private LectorInstagramMeta lector() {
        RestClient.Builder builder = RestClient.builder();
        meta = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true).build();
        return new LectorInstagramMeta(new ClienteGraphMeta(builder.build(), BASE, CLAVE, JsonMapper.builder().build(),
                Duration.ZERO), Clock.fixed(AHORA, ZoneOffset.UTC));
    }

    private static RequestMatcher sinClaveEnLaUrl() {
        return pedido -> assertThat(pedido.getURI().toString()).doesNotContain(CLAVE);
    }

    /** Toda petición: GET, con la clave en la cabecera y nunca en la URL. */
    private ResponseActions pide(String ruta) {
        return meta.expect(requestTo(startsWith(BASE + "/" + ruta)))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer " + CLAVE))
                .andExpect(sinClaveEnLaUrl());
    }

    private void objeto(String mediaId, String json) {
        pide(mediaId + "?").andExpect(pedido -> assertThat(URLDecoder.decode(pedido.getURI().getRawQuery(),
                        StandardCharsets.UTF_8)).isEqualTo("fields=" + LectorInstagramMeta.CAMPOS_FICHA))
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
    }

    private void grupo(String mediaId, String metricas, String json) {
        pide(mediaId + "/insights").andExpect(queryParam("metric", metricas))
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
    }

    private void grupoFalla(String mediaId, String metricas, String error) {
        pide(mediaId + "/insights").andExpect(queryParam("metric", metricas))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON).body(error));
    }

    private void acciones(String mediaId, String json) {
        pide(mediaId + "/insights").andExpect(queryParam("metric", "profile_activity"))
                .andExpect(queryParam("breakdown", "action_type"))
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
    }

    /** {@code {"data":[{"name":…,"period":"lifetime","values":[{"value":…}]}, …]}}, como lo da Meta. */
    private static String metricas(Object... pares) {
        StringBuilder json = new StringBuilder("{\"data\":[");
        for (int i = 0; i < pares.length; i += 2) {
            if (i > 0) json.append(',');
            json.append("{\"name\":\"").append(pares[i]).append("\",\"period\":\"lifetime\",\"values\":[{\"value\":")
                    .append(pares[i + 1]).append("}]}");
        }
        return json.append("]}").toString();
    }

    private static String error(int codigo, Integer subcodigo, String mensaje) {
        return "{\"error\":{\"message\":\"" + mensaje + "\",\"code\":" + codigo
                + (subcodigo == null ? "" : ",\"error_subcode\":" + subcodigo) + "}}";
    }

    private static final String ACCIONES = """
            {"data":[{"name":"profile_activity","period":"lifetime","values":[{"value":12}],
              "total_value":{"value":12,"breakdowns":[{"dimension_keys":["action_type"],"results":[
                {"dimension_values":["DIRECTION"],"value":3},{"dimension_values":["BIO_LINK_CLICKED"],"value":7},
                {"dimension_values":["CALL"],"value":2}]}]}}]}""";

    @Test
    @DisplayName("un post: objeto y cinco grupos, acciones por tipo, promoción, y vistas en Facebook SIN_DATO con el «Fatal»")
    void post() {
        LectorInstagramMeta lector = lector();
        objeto("M1", """
                {"id":"M1","caption":"Primera línea\\n<b>segunda</b>","media_type":"IMAGE","media_product_type":"FEED",
                 "media_url":"https://cdn.prueba/m1.jpg","permalink":"https://www.instagram.com/p/M1/",
                 "timestamp":"2026-10-01T12:30:00+0000","like_count":61,"comments_count":4,"owner":{"id":"IG1"}}""");
        grupo("M1", BASE_METRICAS, metricas("views", 5400, "reach", 1800, "total_interactions", 90, "likes", 61,
                "comments", 4, "shares", 12, "saved", 9));
        grupo("M1", "reposts", metricas("reposts", 0));
        grupo("M1", PERFIL, metricas("follows", 3, "profile_visits", 40));
        acciones("M1", ACCIONES);
        grupoFalla("M1", "facebook_views", FATAL);
        grupo("M1", PROMOCION, metricas("total_views", 6100, "total_likes", 61, "total_comments", 4));

        FichaInstagram ficha = lector.ficha("IG1", "M1");

        assertThat(ficha.tipo()).isEqualTo(TipoPublicacion.POST);
        assertThat(ficha.id()).isEqualTo("M1");
        assertThat(ficha.igId()).isEqualTo("IG1");
        assertThat(ficha.usuario()).as("lo pone el servicio").isNull();
        assertThat(ficha.texto()).isEqualTo("Primera línea\n<b>segunda</b>");
        assertThat(ficha.publicadaEn()).isEqualTo(Instant.parse("2026-10-01T12:30:00Z"));
        assertThat(ficha.enlace()).isEqualTo("https://www.instagram.com/p/M1/");
        assertThat(ficha.generadoEn()).isEqualTo(AHORA);
        assertThat(ficha.medios()).singleElement().satisfies(m -> {
            assertThat(m.tipo()).isEqualTo(TipoMedio.IMAGEN);
            assertThat(m.url()).isEqualTo("https://cdn.prueba/m1.jpg");
        });

        assertThat(ficha.resumen().visualizaciones().valor()).isEqualTo(5400L);
        assertThat(ficha.resumen().visualizaciones().conPromocion()).as("FR-015").isEqualTo(6100L);
        assertThat(ficha.interacciones().meGusta().valor()).isEqualTo(61L);
        assertThat(ficha.interacciones().meGusta().conPromocion()).as("igual al orgánico").isNull();
        assertThat(ficha.resumen().alcance().valor()).isEqualTo(1800L);
        assertThat(ficha.resumen().interacciones().valor()).isEqualTo(90L);
        assertThat(ficha.resumen().seguidores().valor()).isEqualTo(3L);
        assertThat(ficha.resumen().toquesEnlaceBio().valor()).isEqualTo(7L);
        assertThat(ficha.resumen().vistasEnFacebook().motivo()).isEqualTo(Motivo.SIN_DATO);
        assertThat(ficha.resumen().vistasEnFacebook().detalle()).contains("también en Facebook");
        assertThat(ficha.interacciones().reposts().valor()).as("un 0 que Meta sí dio").isEqualTo(0L);
        assertThat(ficha.interacciones().guardados().valor()).isEqualTo(9L);
        assertThat(ficha.perfil().visitas().valor()).isEqualTo(40L);
        assertThat(ficha.perfil().acciones().partes()).extracting(Parte::clave)
                .containsExactly("bio_link_clicked", "direction", "call");
        assertThat(ficha.reproduccion()).isNull();
        assertThat(ficha.avisos()).isEmpty();
        assertThat(ficha.tieneFalloMeta()).as("el «Fatal» no es un fallo de Meta").isFalse();
        meta.verify();
    }

    @Test
    @DisplayName("un carrusel: sus imágenes en orden, las vistas en Facebook si se publicó allí, y los me gusta ocultos")
    void carrusel() {
        LectorInstagramMeta lector = lector();
        objeto("C1", """
                {"id":"C1","caption":"Un carrusel","media_type":"CAROUSEL_ALBUM","media_product_type":"FEED",
                 "permalink":"https://www.instagram.com/p/C1/","timestamp":"2026-10-03T10:00:00+0000",
                 "comments_count":4,"owner":{"id":"IG1"},
                 "children":{"data":[{"id":"h1","media_type":"IMAGE","media_url":"https://cdn.prueba/1.jpg"},
                                     {"id":"h2","media_type":"VIDEO","media_url":"https://cdn.prueba/2.mp4",
                                      "thumbnail_url":"https://cdn.prueba/2.jpg"},
                                     {"id":"h3","media_type":"IMAGE","media_url":"https://cdn.prueba/3.jpg"}]}}""");
        grupo("C1", BASE_METRICAS, metricas("views", 900, "reach", 700, "total_interactions", 40, "likes", 30,
                "comments", 4, "shares", 1, "saved", 5));
        grupo("C1", "reposts", metricas("reposts", 2));
        grupo("C1", PERFIL, metricas("follows", 1, "profile_visits", 8));
        acciones("C1", ACCIONES);
        grupo("C1", "facebook_views", metricas("facebook_views", 120));
        grupo("C1", PROMOCION, metricas("total_views", 900, "total_likes", 30, "total_comments", 4));

        FichaInstagram ficha = lector.ficha("IG1", "C1");

        assertThat(ficha.tipo()).isEqualTo(TipoPublicacion.CARRUSEL);
        assertThat(ficha.medios()).extracting(m -> m.tipo() + " " + m.url() + " " + m.miniatura()).containsExactly(
                "IMAGEN https://cdn.prueba/1.jpg null",
                "VIDEO https://cdn.prueba/2.mp4 https://cdn.prueba/2.jpg",
                "IMAGEN https://cdn.prueba/3.jpg null");
        assertThat(ficha.resumen().vistasEnFacebook().valor()).as("decisión del dueño del 12/10").isEqualTo(120L);
        assertThat(ficha.interacciones().meGusta().valor()).isEqualTo(30L);
        assertThat(ficha.avisos()).containsExactly(AvisoFicha.ME_GUSTA_OCULTOS);
        meta.verify();
    }

    @Test
    @DisplayName("un reel: no pide perfil ni acciones (TIPO), y da la reproducción en ms y el saltado en porcentaje")
    void reel() {
        LectorInstagramMeta lector = lector();
        objeto("R1", """
                {"id":"R1","caption":"Un reel","media_type":"VIDEO","media_product_type":"REELS",
                 "media_url":"https://cdn.prueba/r1.mp4","thumbnail_url":"https://cdn.prueba/r1.jpg",
                 "permalink":"https://www.instagram.com/reel/R1/","timestamp":"2026-10-05T18:00:00+0000",
                 "like_count":80,"comments_count":6,"owner":{"id":"IG1"}}""");
        grupo("R1", BASE_METRICAS, metricas("views", 3000, "reach", 2100, "total_interactions", 120, "likes", 80,
                "comments", 6, "shares", 20, "saved", 14));
        grupo("R1", "reposts", metricas("reposts", 3));
        grupo("R1", REPRODUCCION, metricas("ig_reels_avg_watch_time", 7350, "ig_reels_video_view_total_time", 22050000));
        grupo("R1", "reels_skip_rate", metricas("reels_skip_rate", 83.3));
        grupoFalla("R1", "facebook_views", FATAL);
        grupo("R1", PROMOCION, metricas("total_views", 3000, "total_likes", 95, "total_comments", 6));

        FichaInstagram ficha = lector.ficha("IG1", "R1");

        assertThat(ficha.tipo()).isEqualTo(TipoPublicacion.REEL);
        assertThat(ficha.medios()).singleElement().satisfies(m -> {
            assertThat(m.tipo()).isEqualTo(TipoMedio.VIDEO);
            assertThat(m.miniatura()).isEqualTo("https://cdn.prueba/r1.jpg");
        });
        assertThat(ficha.reproduccion().tiempoMedio().valor()).isEqualTo(7350L);
        assertThat(ficha.reproduccion().tiempoTotal().valor()).isEqualTo(22050000L);
        assertThat(ficha.reproduccion().saltadoEn3s().valor()).isEqualTo(83.3);
        assertThat(ficha.resumen().vistasEnFacebook().motivo()).isEqualTo(Motivo.SIN_DATO);
        assertThat(ficha.resumen().toquesEnlaceBio().motivo()).isEqualTo(Motivo.TIPO);
        assertThat(ficha.resumen().seguidores().motivo()).isEqualTo(Motivo.TIPO);
        assertThat(ficha.perfil().visitas().motivo()).isEqualTo(Motivo.TIPO);
        assertThat(ficha.perfil().acciones().motivo()).isEqualTo(Motivo.TIPO);
        assertThat(ficha.interacciones().meGusta().conPromocion()).isEqualTo(95L);
        assertThat(ficha.resumen().visualizaciones().conPromocion()).isNull();
        meta.verify();
    }

    @Test
    @DisplayName("un grupo que falla deja sus cifras en FALLO_META, sin la clave; otro error de Facebook no es SIN_DATO")
    void grupoQueFalla(CapturedOutput salida) {
        LectorInstagramMeta lector = lector();
        objeto("M1", """
                {"id":"M1","media_type":"IMAGE","media_product_type":"FEED","timestamp":"2026-10-01T12:30:00+0000",
                 "like_count":61,"comments_count":4,"owner":{"id":"IG1"}}""");
        grupo("M1", BASE_METRICAS, metricas("views", 5400, "reach", 1800, "likes", 61, "comments", 4,
                "shares", 12, "saved", 9));
        grupoFalla("M1", "reposts", error(1, null, "An unknown error occurred " + CLAVE));
        grupoFalla("M1", PERFIL, error(2, null, "Service temporarily unavailable"));
        acciones("M1", ACCIONES);
        grupoFalla("M1", "facebook_views", error(100, null, "Invalid parameter"));
        grupoFalla("M1", PROMOCION, error(2, null, "Service temporarily unavailable"));

        FichaInstagram ficha = lector.ficha("IG1", "M1");

        assertThat(ficha.interacciones().reposts().motivo()).isEqualTo(Motivo.FALLO_META);
        assertThat(ficha.interacciones().reposts().detalle()).contains("unknown error").doesNotContain(CLAVE);
        assertThat(ficha.perfil().visitas().motivo()).isEqualTo(Motivo.FALLO_META);
        assertThat(ficha.resumen().seguidores().motivo()).isEqualTo(Motivo.FALLO_META);
        assertThat(ficha.resumen().vistasEnFacebook().motivo()).isEqualTo(Motivo.FALLO_META);
        assertThat(ficha.resumen().interacciones().motivo()).as("Meta respondió sin esa métrica")
                .isEqualTo(Motivo.FALLO_META);
        assertThat(ficha.resumen().alcance().valor()).as("el resto se ve").isEqualTo(1800L);
        assertThat(ficha.resumen().visualizaciones().conPromocion()).as("sin promoción, solo el orgánico").isNull();
        assertThat(ficha.resumen().toquesEnlaceBio().valor()).isEqualTo(7L);
        assertThat(ficha.tieneFalloMeta()).isTrue();
        assertThat(salida.getAll()).doesNotContain(CLAVE);
        meta.verify();
    }

    @Test
    @DisplayName("la antigua: sin estadísticas, todo ANTIGUEDAD salvo me gusta y comentarios del objeto, y su aviso")
    void antigua() {
        LectorInstagramMeta lector = lector();
        objeto("V1", """
                {"id":"V1","media_type":"IMAGE","media_product_type":"FEED","timestamp":"2019-05-01T12:00:00+0000",
                 "media_url":"https://cdn.prueba/v1.jpg","like_count":15,"comments_count":2,"owner":{"id":"IG1"}}""");
        String sinEstadisticas = error(100, 2108006, "Media Posted Before Business Account Conversion");
        grupoFalla("V1", BASE_METRICAS, sinEstadisticas);
        grupoFalla("V1", "reposts", sinEstadisticas);
        grupoFalla("V1", PERFIL, sinEstadisticas);
        pide("V1/insights").andExpect(queryParam("metric", "profile_activity"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON).body(sinEstadisticas));
        grupoFalla("V1", "facebook_views", FATAL);
        grupoFalla("V1", PROMOCION, sinEstadisticas);

        FichaInstagram ficha = lector.ficha("IG1", "V1");

        assertThat(ficha.avisos()).containsExactly(AvisoFicha.ANTIGUA_SIN_ESTADISTICAS);
        assertThat(ficha.interacciones().meGusta().valor()).isEqualTo(15L);
        assertThat(ficha.interacciones().comentarios().valor()).isEqualTo(2L);
        assertThat(ficha.resumen().alcance().motivo()).isEqualTo(Motivo.ANTIGUEDAD);
        assertThat(ficha.resumen().vistasEnFacebook().motivo()).isEqualTo(Motivo.ANTIGUEDAD);
        assertThat(ficha.perfil().acciones().motivo()).isEqualTo(Motivo.ANTIGUEDAD);
        assertThat(ficha.resumen().toquesEnlaceBio().motivo()).isEqualTo(Motivo.ANTIGUEDAD);
        assertThat(ficha.tieneFalloMeta()).isFalse();
        assertThat(ficha.medios()).singleElement().extracting(m -> m.url()).isEqualTo("https://cdn.prueba/v1.jpg");
        meta.verify();
    }

    @Test
    @DisplayName("la de otra cuenta es 404 y la borrada es PublicacionNoExiste, las dos sin pedir ninguna métrica")
    void otraCuentaYBorrada() {
        LectorInstagramMeta lector = lector();
        objeto("M9", """
                {"id":"M9","media_type":"IMAGE","media_product_type":"FEED","owner":{"id":"IG2"}}""");
        assertThatThrownBy(() -> lector.ficha("IG1", "M9")).isInstanceOf(RecursoNoEncontradoException.class);
        meta.verify();

        LectorInstagramMeta otro = lector();
        pide("M8?").andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
                .body(error(100, 33, "Unsupported get request. Object with ID 'M8' does not exist")));
        assertThatThrownBy(() -> otro.ficha("IG1", "M8")).isInstanceOf(PublicacionNoExiste.class);
        meta.verify();
    }

    @Test
    @DisplayName("si un grupo dice que la clave no vale, falla la ficha entera (no es un fallo de un grupo)")
    void claveInvalida(CapturedOutput salida) {
        LectorInstagramMeta lector = lector();
        objeto("M1", """
                {"id":"M1","media_type":"IMAGE","media_product_type":"FEED","owner":{"id":"IG1"}}""");
        for (String metricas : new String[] {BASE_METRICAS, "reposts", PERFIL, "facebook_views", PROMOCION}) {
            grupoFalla("M1", metricas, error(190, null, "Error validating access token " + CLAVE));
        }
        pide("M1/insights").andExpect(queryParam("metric", "profile_activity"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
                        .body(error(190, null, "Error validating access token")));

        assertThatThrownBy(() -> lector.ficha("IG1", "M1")).isInstanceOf(FalloMeta.ClaveInvalida.class)
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain(CLAVE));
        assertThat(salida.getAll()).doesNotContain(CLAVE);
    }
}
