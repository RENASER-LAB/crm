package com.renaser.crm.renaser_crm.redes;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import com.renaser.crm.renaser_crm.redes.aplicacion.MetricasRetiradas;
import com.renaser.crm.renaser_crm.redes.infraestructura.ClienteGraphMeta;
import com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramMeta;

import tools.jackson.databind.json.JsonMapper;

/**
 * Ningún lector pide a Meta una métrica retirada (specs/008, T015; FR-033 y SC-010): pedirla tumba la
 * llamada entera. Se recorren todas las lecturas de cada lector contra un Meta simulado y se apuntan las
 * métricas que piden, sin mirar el código fuente.
 *
 * <p><b>Excepción escrita</b>: el Resumen de Instagram de la 006 todavía pide {@code profile_views} y
 * {@code website_clicks} (research R13). No se arregla en esta spec; la prueba exige que sigan siendo las
 * únicas, y avisa cuando se quiten para borrar la excepción. Desde T018 recorre también la ficha de una
 * publicación (un reel y una imagen). Las historias 2 a 4 añaden aquí {@code LectorFacebookMeta}.
 */
class MetricasRetiradasTest {

    private static final String BASE = "https://graph.prueba/v26.0";
    private static final Set<String> EXCEPCION_RESUMEN_006 = Set.of("profile_views", "website_clicks");

    /** Lo que se le pidió al Meta simulado. */
    private final List<URI> pedidos = new CopyOnWriteArrayList<>();
    private final List<HttpMethod> metodos = new CopyOnWriteArrayList<>();

    /** Un Meta simulado que responde según la ruta, con lo justo para que cada lectura siga adelante. */
    private RestClient metaSimulado() {
        return RestClient.builder().requestFactory((uri, metodo) -> {
            pedidos.add(uri);
            metodos.add(metodo);
            MockClientHttpRequest pedido = new MockClientHttpRequest(metodo, uri);
            pedido.setResponse(new MockClientHttpResponse(respuesta(uri.getPath()).getBytes(StandardCharsets.UTF_8),
                    HttpStatus.OK));
            return pedido;
        }).build();
    }

    private static String respuesta(String ruta) {
        String r = ruta.substring(ruta.indexOf("/v26.0") + "/v26.0".length());
        return switch (r) {
            case "/me/accounts" -> """
                    {"data":[{"id":"P1","name":"Página","instagram_business_account":
                      {"id":"IG1","username":"cuenta.prueba","followers_count":150}}]}""";
            case "/debug_token" -> "{\"data\":{\"is_valid\":true,\"expires_at\":0}}";
            case "/IG1/media" -> """
                    {"data":[
                      {"id":"M1","media_type":"VIDEO","media_product_type":"REELS","timestamp":"2026-10-01T12:00:00+0000"},
                      {"id":"M2","media_type":"IMAGE","media_product_type":"FEED","timestamp":"2026-10-02T12:00:00+0000"}]}""";
            case "/P1" -> "{\"access_token\":\"CLAVE-DE-PAGINA-456\"}";
            // Los objetos de la ficha (specs/008, T018): un reel y una imagen de la cuenta IG1.
            case "/M1" -> """
                    {"id":"M1","media_type":"VIDEO","media_product_type":"REELS","owner":{"id":"IG1"}}""";
            case "/M2" -> """
                    {"id":"M2","media_type":"IMAGE","media_product_type":"FEED","owner":{"id":"IG1"}}""";
            case "/IG1/insights" -> """
                    {"data":[{"name":"follows_and_unfollows","total_value":{"breakdowns":[{"results":[]}]}}]}""";
            default -> "{\"data\":[]}";
        };
    }

    /** Las métricas pedidas, del parámetro {@code metric} de cada llamada. */
    private Set<String> metricasPedidas() {
        Set<String> metricas = new TreeSet<>();
        for (URI uri : pedidos) {
            List<String> valores = UriComponentsBuilder.fromUri(uri).build().getQueryParams().get("metric");
            if (valores == null) continue;
            for (String valor : valores) {
                for (String m : URLDecoder.decode(valor, StandardCharsets.UTF_8).split(",")) {
                    metricas.add(m.trim());
                }
            }
        }
        return metricas;
    }

    @Test
    @DisplayName("LectorInstagramMeta no pide ninguna retirada, salvo la excepción escrita del Resumen de la 006")
    void instagram() {
        LectorInstagramMeta lector = new LectorInstagramMeta(new ClienteGraphMeta(metaSimulado(), BASE,
                "CLAVE-DE-PRUEBA-123", JsonMapper.builder().build(), Duration.ZERO));
        Instant hasta = Instant.parse("2026-10-12T05:00:00Z");
        Instant desde = hasta.minus(Duration.ofDays(30));

        lector.cuentas();
        lector.estadoClave();
        lector.perfil("IG1");
        lector.totales("IG1", desde, hasta);
        lector.alcancePorFormato("IG1", desde, hasta);
        lector.serieAlcance("IG1", desde, hasta);
        lector.crecimientoSeguidores("IG1", desde, hasta);
        lector.publicaciones("IG1");
        lector.conversaciones("P1", desde);
        lector.ficha("IG1", "M1");
        lector.ficha("IG1", "M2");

        Set<String> pedidas = metricasPedidas();
        assertThat(pedidas).as("el recorrido llegó a todas las lecturas")
                .contains("reach", "accounts_engaged", "follows_and_unfollows", "follower_count", "ig_reels_avg_watch_time");
        assertThat(pedidas).as("y a todos los grupos de la ficha, en reel y en imagen")
                .contains("reposts", "follows", "profile_visits", "profile_activity", "ig_reels_video_view_total_time",
                        "reels_skip_rate", "facebook_views", "total_views", "total_likes", "total_comments")
                .doesNotContain("crossposted_views");
        assertThat(metodos).as("y todo fue GET").containsOnly(HttpMethod.GET);

        Set<String> retiradas = new TreeSet<>(pedidas.stream().filter(MetricasRetiradas::retirada).toList());
        assertThat(retiradas)
                .as("solo la excepción de la 006 (research R13); si ya no se piden, borra la excepción")
                .isEqualTo(EXCEPCION_RESUMEN_006);
    }

    @Test
    @DisplayName("la lista tiene las retiradas del anexo y deja pasar las que la 008 va a pedir")
    void lista() {
        assertThat(List.of("impressions", "plays", "video_views", "clips_replays_count",
                "ig_reels_aggregated_all_plays_count", "post_impressions", "post_impressions_unique",
                "post_impressions_paid_unique", "post_video_views_unique", "page_fans", "page_fans_country",
                "page_impressions", "page_impressions_unique", "page_impressions_organic_unique_v2",
                "page_positive_feedback_by_type", "page_posts_impressions_paid", "page_fan_adds_unique",
                "page_fan_removes", "page_engaged_users", "page_follows_gender_age"))
                .allMatch(MetricasRetiradas::retirada);

        assertThat(List.of("views", "reach", "total_interactions", "reposts", "follows", "profile_visits",
                "profile_activity", "ig_reels_avg_watch_time", "ig_reels_video_view_total_time", "reels_skip_rate",
                "facebook_views", "total_views", "post_media_view", "post_total_media_view_unique", "post_clicks",
                "post_clicks_by_type", "post_reactions_by_type_total", "post_video_avg_time_watched",
                "post_video_views", "post_video_view_time", "post_video_view_time_by_age_bucket_and_gender",
                "post_video_view_time_by_country_id", "page_media_view", "page_total_media_view_unique",
                "page_post_engagements", "page_views_total", "page_video_views", "page_video_view_time",
                "page_total_actions", "page_daily_follows_unique", "page_daily_unfollows_unique",
                "page_actions_post_reactions_total", "page_follows_country"))
                .noneMatch(MetricasRetiradas::retirada);
        assertThat(MetricasRetiradas.retirada(null)).isFalse();
    }
}
