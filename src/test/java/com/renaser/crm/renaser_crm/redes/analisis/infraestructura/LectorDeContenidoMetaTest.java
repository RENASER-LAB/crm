package com.renaser.crm.renaser_crm.redes.analisis.infraestructura;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.RequestMatcher;
import org.springframework.test.web.client.ResponseActions;
import org.springframework.web.client.RestClient;

import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.LectorDeContenido.CuentaDeContenido;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.LectorDeContenido.PublicacionLeida;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Formato;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Red;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.TipoDePublicacion;
import com.renaser.crm.renaser_crm.redes.aplicacion.FalloMeta;
import com.renaser.crm.renaser_crm.redes.infraestructura.ClienteGraphMeta;

import tools.jackson.databind.json.JsonMapper;

/**
 * El lector real del análisis contra una Graph API simulada (spec 050, T1): ninguna petición sale a la red y las claves son
 * inventadas. Lo central: todo es GET con la clave en la cabecera, pasa de página, una publicación sin cifras entra con
 * las cifras nulas (nunca cero), un límite de uso hace fallar la cuenta entera, y ni la clave ni el texto de una
 * publicación llegan a un registro.
 */
@ExtendWith(OutputCaptureExtension.class)
class LectorDeContenidoMetaTest {

    private static final String CLAVE = "CLAVE-DE-PRUEBA-123";
    private static final String CLAVE_PAGINA = "CLAVE-DE-PAGINA-456";
    private static final String BASE = "https://graph.prueba/v26.0";
    private static final Instant DESDE = Instant.parse("2025-12-14T00:00:00Z");
    private static final CuentaDeContenido IG = new CuentaDeContenido(Red.INSTAGRAM, "IG1", "@uno", 100L, true);
    private static final CuentaDeContenido PAGINA = new CuentaDeContenido(Red.FACEBOOK, "P1", "Página", 50L, true);

    private MockRestServiceServer meta;

    private LectorDeContenidoMeta lector() {
        RestClient.Builder builder = RestClient.builder();
        meta = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true).build();
        return new LectorDeContenidoMeta(new ClienteGraphMeta(builder.build(), BASE, CLAVE, JsonMapper.builder().build(),
                Duration.ZERO));
    }

    private static RequestMatcher sinClavesEnLaUrl() {
        return pedido -> assertThat(pedido.getURI().toString()).doesNotContain(CLAVE).doesNotContain(CLAVE_PAGINA);
    }

    private ResponseActions get(String ruta, String clave) {
        return meta.expect(requestTo(startsWith(BASE + ruta))).andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer " + clave)).andExpect(sinClavesEnLaUrl());
    }

    private static String json(String cuerpo) {
        return cuerpo;
    }

    @Test
    @DisplayName("las cuentas: una sola llamada a me/accounts da las de Instagram y las páginas de Facebook")
    void cuentas() {
        LectorDeContenidoMeta lector = lector();
        get("/me/accounts", CLAVE).andExpect(queryParam("fields", containsString("followers_count"))).andRespond(
                withSuccess(json("""
                        {"data":[
                          {"id":"P1","name":"Página uno","tasks":["ANALYZE"],"followers_count":50,
                           "instagram_business_account":{"id":"IG1","username":"uno","followers_count":100}},
                          {"id":"P2","name":"Página dos","tasks":["CREATE_CONTENT"]}]}
                        """), MediaType.APPLICATION_JSON));

        List<CuentaDeContenido> cuentas = lector.cuentas();

        assertThat(cuentas).containsExactly(
                new CuentaDeContenido(Red.INSTAGRAM, "IG1", "@uno", 100L, true),
                new CuentaDeContenido(Red.FACEBOOK, "P1", "Página uno", 50L, true),
                new CuentaDeContenido(Red.FACEBOOK, "P2", "Página dos", null, false));
        meta.verify();
    }

    @Test
    @DisplayName("Instagram pasa de página con after hasta la que trae algo anterior al periodo, y lee las cifras de cada tipo")
    void instagramConPaginas() {
        LectorDeContenidoMeta lector = lector();
        get("/IG1/media", CLAVE).andExpect(queryParam("limit", "50")).andExpect(r -> assertThat(r.getURI().getQuery()).doesNotContain("after="))
                .andRespond(withSuccess(json("""
                        {"data":[
                          {"id":"R1","media_type":"VIDEO","media_product_type":"REELS","timestamp":"2026-12-01T12:00:00+0000",
                           "caption":"Un reel","permalink":"https://ig/R1","thumbnail_url":"https://scontent.cdninstagram.com/r1.jpg","comments_count":9},
                          {"id":"C1","media_type":"CAROUSEL_ALBUM","media_product_type":"FEED","timestamp":"2026-11-01T12:00:00+0000",
                           "children":{"data":[{"media_type":"IMAGE","media_url":"https://scontent.cdninstagram.com/c1a.jpg"}]}}],
                         "paging":{"cursors":{"after":"CURSOR2"},"next":"https://graph.prueba/siguiente"}}
                        """), MediaType.APPLICATION_JSON));
        get("/IG1/media", CLAVE).andExpect(queryParam("after", "CURSOR2")).andRespond(withSuccess(json("""
                {"data":[
                  {"id":"I1","media_type":"IMAGE","media_product_type":"FEED","timestamp":"2026-01-01T12:00:00+0000",
                   "media_url":"https://scontent.cdninstagram.com/i1.jpg"},
                  {"id":"VIEJA","media_type":"IMAGE","timestamp":"2025-10-01T12:00:00+0000"}],
                 "paging":{"cursors":{"after":"CURSOR3"},"next":"https://graph.prueba/siguiente2"}}
                """), MediaType.APPLICATION_JSON));
        get("/R1/insights", CLAVE).andExpect(queryParam("metric", LectorDeContenidoMeta.METRICAS_INSTAGRAM)).andRespond(withSuccess(json("""
                {"data":[{"name":"reach","values":[{"value":500}]},{"name":"views","values":[{"value":900}]},
                  {"name":"saved","values":[{"value":7}]},{"name":"shares","values":[{"value":3}]},
                  {"name":"comments","values":[{"value":2}]}]}
                """), MediaType.APPLICATION_JSON));
        get("/R1/insights", CLAVE).andExpect(queryParam("metric", LectorDeContenidoMeta.METRICAS_REEL)).andRespond(withSuccess(json("""
                {"data":[{"name":"ig_reels_avg_watch_time","values":[{"value":6500}]},{"name":"reels_skip_rate","values":[{"value":41.256}]}]}
                """), MediaType.APPLICATION_JSON));
        for (String id : List.of("C1", "I1")) {
            get("/" + id + "/insights", CLAVE).andExpect(queryParam("metric", LectorDeContenidoMeta.METRICAS_INSTAGRAM))
                    .andRespond(withSuccess(json("""
                            {"data":[{"name":"reach","values":[{"value":120}]},{"name":"views","values":[{"value":150}]},
                              {"name":"saved","values":[{"value":4}]},{"name":"shares","values":[{"value":0}]}]}
                            """), MediaType.APPLICATION_JSON));
        }

        List<PublicacionLeida> lista = lector.publicaciones(IG, DESDE);

        assertThat(lista).extracting(PublicacionLeida::id).containsExactlyInAnyOrder("R1", "C1", "I1");
        PublicacionLeida reel = de(lista, "R1");
        assertThat(reel.tipo()).isEqualTo(TipoDePublicacion.REEL);
        assertThat(reel.cifras().alcance()).isEqualTo(500L);
        assertThat(reel.cifras().vistas()).isEqualTo(900L);
        assertThat(reel.cifras().guardados()).isEqualTo(7L);
        assertThat(reel.cifras().compartidos()).isEqualTo(3L);
        assertThat(reel.cifras().comentarios()).isEqualTo(2L);
        assertThat(reel.cifras().segundosVistos()).isEqualTo(6.5);
        assertThat(reel.cifras().salida3s()).isEqualTo(41.26);
        assertThat(reel.imagen()).isEqualTo("https://scontent.cdninstagram.com/r1.jpg");
        PublicacionLeida carrusel = de(lista, "C1");
        assertThat(carrusel.tipo().formato()).isEqualTo(Formato.FLYER);
        assertThat(carrusel.imagen()).isEqualTo("https://scontent.cdninstagram.com/c1a.jpg");
        assertThat(carrusel.cifras().segundosVistos()).isNull();
        // Los comentarios que Meta no dio en las estadísticas quedan nulos: nunca un cero inventado.
        assertThat(carrusel.cifras().comentarios()).isNull();
        meta.verify();
    }

    @Test
    @DisplayName("una publicación a la que Meta no da cifras (error 100) entra con las cifras nulas")
    void publicacionSinCifras() {
        LectorDeContenidoMeta lector = lector();
        get("/IG1/media", CLAVE).andRespond(withSuccess(json("""
                {"data":[{"id":"V1","media_type":"IMAGE","timestamp":"2026-01-01T12:00:00+0000","comments_count":4}]}
                """), MediaType.APPLICATION_JSON));
        get("/V1/insights", CLAVE).andRespond(withSuccess(json("""
                {"error":{"message":"Media posted before business account conversion","code":100,"error_subcode":2108006}}
                """), MediaType.APPLICATION_JSON));

        PublicacionLeida p = lector.publicaciones(IG, DESDE).getFirst();

        assertThat(p.cifras().alcance()).isNull();
        assertThat(p.cifras().guardados()).isNull();
        assertThat(p.cifras().comentarios()).isEqualTo(4L);
    }

    @Test
    @DisplayName("un límite de uso de Meta hace fallar la cuenta entera: no se devuelve una lectura a medias")
    void limiteDeUsoFallaLaCuenta() {
        LectorDeContenidoMeta lector = lector();
        get("/IG1/media", CLAVE).andRespond(withSuccess(json("""
                {"data":[{"id":"V1","media_type":"IMAGE","timestamp":"2026-01-01T12:00:00+0000"}]}
                """), MediaType.APPLICATION_JSON));
        // Con los dos reintentos del cliente, tres respuestas de límite.
        for (int i = 0; i < 3; i++) {
            get("/V1/insights", CLAVE).andRespond(withSuccess(json("""
                    {"error":{"message":"Application request limit reached","code":4}}
                    """), MediaType.APPLICATION_JSON));
        }

        assertThatThrownBy(() -> lector.publicaciones(IG, DESDE)).isInstanceOf(FalloMeta.NoDisponible.class)
                .satisfies(e -> assertThat(((FalloMeta.NoDisponible) e).esLimiteDeUso()).isTrue());
    }

    @Test
    @DisplayName("un corte de Meta a mitad de la lectura hace fallar la cuenta: no se guardan cifras vacías sobre las buenas")
    void corteDeMetaFallaLaCuenta() {
        LectorDeContenidoMeta lector = lector();
        get("/IG1/media", CLAVE).andRespond(withSuccess(json("""
                {"data":[{"id":"V1","media_type":"IMAGE","timestamp":"2026-01-01T12:00:00+0000"}]}
                """), MediaType.APPLICATION_JSON));
        get("/V1/insights", CLAVE).andRespond(withSuccess("esto no es JSON", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> lector.publicaciones(IG, DESDE)).isInstanceOf(FalloMeta.NoDisponible.class);
    }

    @Test
    @DisplayName("si Meta no da el tiempo visto de un reel, el reel conserva sus demás cifras")
    void reelSinReproduccion() {
        LectorDeContenidoMeta lector = lector();
        get("/IG1/media", CLAVE).andRespond(withSuccess(json("""
                {"data":[{"id":"R9","media_type":"VIDEO","media_product_type":"REELS","timestamp":"2026-01-01T12:00:00+0000"}]}
                """), MediaType.APPLICATION_JSON));
        get("/R9/insights", CLAVE).andExpect(queryParam("metric", LectorDeContenidoMeta.METRICAS_INSTAGRAM)).andRespond(withSuccess(json("""
                {"data":[{"name":"reach","values":[{"value":500}]},{"name":"saved","values":[{"value":7}]}]}
                """), MediaType.APPLICATION_JSON));
        get("/R9/insights", CLAVE).andExpect(queryParam("metric", LectorDeContenidoMeta.METRICAS_REEL)).andRespond(withSuccess(json("""
                {"error":{"message":"metric not supported","code":100}}
                """), MediaType.APPLICATION_JSON));

        var cifras = lector.publicaciones(IG, DESDE).getFirst().cifras();

        assertThat(cifras.alcance()).isEqualTo(500L);
        assertThat(cifras.guardados()).isEqualTo(7L);
        assertThat(cifras.segundosVistos()).isNull();
    }

    @Test
    @DisplayName("Facebook: con la clave de la página, desde la fecha, sin compartidas de otra página ni textos; compartidos ausentes son 0")
    void facebook(CapturedOutput salida) {
        LectorDeContenidoMeta lector = lector();
        meta.expect(requestTo(startsWith(BASE + "/P1?"))).andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer " + CLAVE)).andExpect(queryParam("fields", "access_token"))
                .andRespond(withSuccess("{\"access_token\":\"" + CLAVE_PAGINA + "\",\"id\":\"P1\"}", MediaType.APPLICATION_JSON));
        get("/P1/posts", CLAVE_PAGINA).andExpect(queryParam("since", String.valueOf(DESDE.getEpochSecond())))
                .andExpect(queryParam("fields", containsString("full_picture"))).andRespond(withSuccess(json("""
                        {"data":[
                          {"id":"P1_1","created_time":"2026-12-01T12:00:00+0000","message":"Texto privado del video","permalink_url":"https://fb/1",
                           "status_type":"added_video","attachments":{"data":[{"type":"video_inline"}]},"full_picture":"https://scontent.fbcdn.net/1.jpg",
                           "comments":{"summary":{"total_count":4}},"reactions":{"summary":{"total_count":21}}},
                          {"id":"P1_2","created_time":"2026-11-01T12:00:00+0000","status_type":"added_photos","attachments":{"data":[{"type":"photo"}]},
                           "shares":{"count":3},"comments":{"summary":{"total_count":1}},"reactions":{"summary":{"total_count":2}}},
                          {"id":"P1_3","created_time":"2026-10-01T12:00:00+0000","parent_id":"OTRA_1","attachments":{"data":[{"type":"photo"}]}},
                          {"id":"P1_4","created_time":"2026-09-01T12:00:00+0000","status_type":"mobile_status_update"}]}
                        """), MediaType.APPLICATION_JSON));
        get("/P1_1/insights", CLAVE_PAGINA).andExpect(queryParam("period", "lifetime")).andRespond(withSuccess(json("""
                {"data":[{"name":"post_media_view","period":"lifetime","values":[{"value":900}]},
                  {"name":"post_total_media_view_unique","period":"day","values":[{"value":0}]},
                  {"name":"post_total_media_view_unique","period":"lifetime","values":[{"value":400}]}]}
                """), MediaType.APPLICATION_JSON));
        get("/P1_2/insights", CLAVE_PAGINA).andRespond(withSuccess(json("""
                {"data":[{"name":"post_total_media_view_unique","period":"lifetime","values":[{"value":250}]}]}
                """), MediaType.APPLICATION_JSON));

        List<PublicacionLeida> lista = lector.publicaciones(PAGINA, DESDE);

        assertThat(lista).extracting(PublicacionLeida::id).containsExactlyInAnyOrder("P1_1", "P1_2");
        PublicacionLeida video = de(lista, "P1_1");
        assertThat(video.tipo()).isEqualTo(TipoDePublicacion.VIDEO);
        assertThat(video.cifras().alcance()).isEqualTo(400L);
        assertThat(video.cifras().vistas()).isEqualTo(900L);
        assertThat(video.cifras().compartidos()).isZero();
        assertThat(video.cifras().guardados()).isNull();
        PublicacionLeida foto = de(lista, "P1_2");
        assertThat(foto.tipo()).isEqualTo(TipoDePublicacion.IMAGEN);
        assertThat(foto.cifras().vistas()).isNull();
        assertThat(foto.cifras().compartidos()).isEqualTo(3L);
        assertThat(salida.getAll()).doesNotContain(CLAVE).doesNotContain(CLAVE_PAGINA).doesNotContain("Texto privado");
        meta.verify();
    }

    @Test
    @DisplayName("una página sin la tarea ANALYZE no pide cifras de Meta Insights, pero lee sus publicaciones")
    void paginaSinAnalyze() {
        LectorDeContenidoMeta lector = lector();
        meta.expect(requestTo(startsWith(BASE + "/P1?"))).andRespond(withSuccess(
                "{\"access_token\":\"" + CLAVE_PAGINA + "\"}", MediaType.APPLICATION_JSON));
        get("/P1/posts", CLAVE_PAGINA).andRespond(withSuccess(json("""
                {"data":[{"id":"P1_1","created_time":"2026-12-01T12:00:00+0000","status_type":"added_photos",
                  "attachments":{"data":[{"type":"photo"}]},"comments":{"summary":{"total_count":1}}}]}
                """), MediaType.APPLICATION_JSON));

        List<PublicacionLeida> lista = lector.publicaciones(new CuentaDeContenido(Red.FACEBOOK, "P1", "Página", 50L, false), DESDE);

        assertThat(lista).singleElement().satisfies(p -> {
            assertThat(p.cifras().alcance()).isNull();
            assertThat(p.cifras().comentarios()).isEqualTo(1L);
        });
        meta.verify();
    }

    private static PublicacionLeida de(List<PublicacionLeida> lista, String id) {
        return lista.stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("FR-011: al primer límite de uso las publicaciones que faltan no llaman a Meta: con 50 y fallo en la primera, pocas llamadas")
    void alPrimerLimiteNoSeSigueLlamando() {
        LectorDeContenidoMeta lector = lector();
        StringBuilder medios = new StringBuilder();
        for (int i = 0; i < 50; i++) {
            medios.append(i == 0 ? "" : ",").append("{\"id\":\"V").append(i)
                    .append("\",\"media_type\":\"IMAGE\",\"timestamp\":\"2026-01-01T12:00:00+0000\"}");
        }
        get("/IG1/media", CLAVE).andRespond(withSuccess("{\"data\":[" + medios + "]}", MediaType.APPLICATION_JSON));
        java.util.concurrent.atomic.AtomicInteger llamadas = new java.util.concurrent.atomic.AtomicInteger();
        meta.expect(org.springframework.test.web.client.ExpectedCount.manyTimes(), requestTo(containsString("/insights")))
                .andExpect(r -> llamadas.incrementAndGet())
                .andRespond(withSuccess("{\"error\":{\"message\":\"Application request limit reached\",\"code\":4}}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> lector.publicaciones(IG, DESDE)).isInstanceOf(FalloMeta.NoDisponible.class);

        // Cinco a la vez, con tres intentos cada una como mucho; sin el corte serían 150.
        assertThat(llamadas.get()).isBetween(3, 15);
    }
}
