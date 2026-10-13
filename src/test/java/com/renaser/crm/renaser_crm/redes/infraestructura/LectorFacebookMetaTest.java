package com.renaser.crm.renaser_crm.redes.infraestructura;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;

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
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Cifra;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Desglose;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.FichaFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Motivo;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Parte;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.ReproduccionFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.TipoFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.TipoMedio;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorFacebook.DatosPagina;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorFacebook.Dia;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorFacebook.PaginaFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorFacebook.PublicacionFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorFacebook.Rango;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorFacebook.Serie;
import com.renaser.crm.renaser_crm.redes.aplicacion.PublicacionNoExiste;

import tools.jackson.databind.json.JsonMapper;

/**
 * El lector real de Facebook contra una Graph API simulada (specs/008, T029; la ficha, T036; el resumen, T042): ninguna petición sale a la red
 * y las claves son inventadas. Lo central: todo es GET; la lista de páginas va sin {@code access_token}; las
 * publicaciones y sus cifras, con la clave de la página en la cabecera; y la clave de la página no aparece en
 * ninguna URL, excepción, registro ni resultado (FR-025).
 */
@ExtendWith(OutputCaptureExtension.class)
class LectorFacebookMetaTest {

    private static final String CLAVE = "CLAVE-DE-PRUEBA-123";
    private static final String CLAVE_PAGINA = "CLAVE-DE-PAGINA-456";
    private static final String BASE = "https://graph.prueba/v26.0";

    private static final Instant AHORA = Instant.parse("2026-10-13T15:00:00Z");

    private MockRestServiceServer meta;

    private LectorFacebookMeta lector(boolean enCualquierOrden) {
        RestClient.Builder builder = RestClient.builder();
        meta = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(enCualquierOrden).build();
        return new LectorFacebookMeta(new ClienteGraphMeta(builder.build(), BASE, CLAVE, JsonMapper.builder().build(),
                Duration.ZERO), Clock.fixed(AHORA, ZoneOffset.UTC));
    }

    private static RequestMatcher sinClavesEnLaUrl() {
        return pedido -> assertThat(pedido.getURI().toString()).doesNotContain(CLAVE).doesNotContain(CLAVE_PAGINA);
    }

    /** Una llamada GET con la clave de la página en la cabecera, y ninguna clave en la URL. */
    private ResponseActions conClaveDePagina(String ruta) {
        return meta.expect(requestTo(startsWith(BASE + ruta)))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer " + CLAVE_PAGINA))
                .andExpect(sinClavesEnLaUrl());
    }

    /** La clave de la página, pedida con la del usuario del sistema. */
    private void clavePagina(String paginaId) {
        meta.expect(requestTo(startsWith(BASE + "/" + paginaId + "?")))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer " + CLAVE))
                .andExpect(queryParam("fields", "access_token"))
                .andRespond(withSuccess("{\"access_token\":\"" + CLAVE_PAGINA + "\",\"id\":\"" + paginaId + "\"}",
                        MediaType.APPLICATION_JSON));
    }

    private static String insights(long vistas, long espectadores, long clics) {
        return """
                {"data":[
                  {"name":"post_media_view","period":"lifetime","values":[{"value":%d}]},
                  {"name":"post_total_media_view_unique","period":"day","values":[{"value":0}]},
                  {"name":"post_total_media_view_unique","period":"lifetime","values":[{"value":%d}]},
                  {"name":"post_clicks","period":"lifetime","values":[{"value":%d}]}]}
                """.formatted(vistas, espectadores, clics);
    }

    private static PublicacionFacebook de(List<PublicacionFacebook> lista, String id) {
        return lista.stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("las páginas: me/accounts con la clave del usuario del sistema y SIN access_token; ANALYZE, foto y tasks ausente")
    void paginas() {
        LectorFacebookMeta lector = lector(false);
        meta.expect(requestTo(startsWith(BASE + "/me/accounts")))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer " + CLAVE))
                .andExpect(sinClavesEnLaUrl())
                .andExpect(queryParam("fields", not(containsString("access_token"))))
                .andExpect(queryParam("fields", containsString("tasks")))
                .andExpect(queryParam("limit", "100"))
                .andRespond(withSuccess("""
                        {"data":[
                          {"id":"P1","name":"Página uno","tasks":["ANALYZE","ADVERTISE","CREATE_CONTENT"],
                           "picture":{"data":{"url":"https://cdn.prueba/p1.jpg"}}},
                          {"id":"P2","name":"Página dos","tasks":["MODERATE","CREATE_CONTENT"]},
                          {"id":"P3","name":"Página tres"}]}
                        """, MediaType.APPLICATION_JSON));

        List<PaginaFacebook> paginas = lector.paginas();

        assertThat(paginas).containsExactly(
                new PaginaFacebook("P1", "Página uno", "https://cdn.prueba/p1.jpg", true),
                new PaginaFacebook("P2", "Página dos", null, false),
                new PaginaFacebook("P3", "Página tres", null, null));
        meta.verify();
    }

    @Test
    @DisplayName("las publicaciones: /posts y sus cifras con la clave de la página, period=lifetime y la entrada lifetime; tipos por adjunto")
    void publicaciones() {
        LectorFacebookMeta lector = lector(true);
        clavePagina("P1");
        conClaveDePagina("/P1/posts")
                .andExpect(queryParam("limit", "25"))
                .andExpect(queryParam("fields", containsString("parent_id")))
                .andExpect(queryParam("fields", containsString("reactions.summary(true).limit(0)")))
                .andRespond(withSuccess("""
                        {"data":[
                          {"id":"P1_1","created_time":"2026-10-01T12:00:00+0000","message":"Primera línea\\nsegunda",
                           "permalink_url":"https://www.facebook.com/p1_1","status_type":"added_photos",
                           "attachments":{"data":[{"type":"photo"}]},"shares":{"count":3},
                           "comments":{"summary":{"total_count":4}},"reactions":{"summary":{"total_count":21}}},
                          {"id":"P1_2","status_type":"added_photos","attachments":{"data":[{"type":"album"}]},
                           "comments":{"summary":{"total_count":0}},"reactions":{"summary":{"total_count":0}}},
                          {"id":"P1_3","status_type":"added_video","attachments":{"data":[{"type":"video_inline"}]}},
                          {"id":"P1_4","status_type":"created_event","attachments":{"data":[{"type":"event"}]}},
                          {"id":"P1_5","attachments":{"data":[{"type":"cover_photo"}]}},
                          {"id":"P1_6","attachments":{"data":[{"type":"profile_media"}]}},
                          {"id":"P1_7","status_type":"mobile_status_update","message":"Solo texto"},
                          {"id":"P1_8","attachments":{"data":[{"type":"share"}]}},
                          {"id":"P1_9","attachments":{"data":[{"type":"native_templates"}]}},
                          {"id":"P1_10","status_type":"added_video"}]}
                        """, MediaType.APPLICATION_JSON));
        for (int n = 1; n <= 10; n++) {
            conClaveDePagina("/P1_" + n + "/insights?")
                    .andExpect(queryParam("metric", "post_media_view,post_total_media_view_unique,post_clicks"))
                    .andExpect(queryParam("period", "lifetime"))
                    .andRespond(withSuccess(insights(100L * n, 60L * n, n), MediaType.APPLICATION_JSON));
        }

        List<PublicacionFacebook> lista = lector.publicaciones("P1", true);

        assertThat(lista).extracting(PublicacionFacebook::tipo).containsExactly(TipoFacebook.FOTO, TipoFacebook.FOTO,
                TipoFacebook.VIDEO, TipoFacebook.EVENTO, TipoFacebook.FOTO, TipoFacebook.FOTO, TipoFacebook.TEXTO,
                TipoFacebook.ENLACE, TipoFacebook.OTRO, TipoFacebook.VIDEO);
        assertThat(lista).noneMatch(p -> p.tipo() == TipoFacebook.REEL);

        PublicacionFacebook foto = de(lista, "P1_1");
        assertThat(foto.texto()).isEqualTo("Primera línea");
        assertThat(foto.publicadaEn()).isEqualTo(Instant.parse("2026-10-01T12:00:00Z"));
        assertThat(foto.enlace()).isEqualTo("https://www.facebook.com/p1_1");
        assertThat(foto.compartida()).isFalse();
        assertThat(foto.visualizaciones()).isEqualTo(100L);
        assertThat(foto.espectadores()).as("la entrada lifetime, nunca la day que vale 0").isEqualTo(60L);
        assertThat(foto.clics()).isEqualTo(1L);
        assertThat(foto.reacciones()).isEqualTo(21L);
        assertThat(foto.comentarios()).isEqualTo(4L);
        assertThat(foto.compartidos()).isEqualTo(3L);

        PublicacionFacebook album = de(lista, "P1_2");
        assertThat(album.texto()).as("sin message, texto vacío").isEmpty();
        assertThat(album.reacciones()).isZero();
        assertThat(album.compartidos()).as("sin shares, nadie la compartió (V8)").isZero();
        assertThat(de(lista, "P1_3").reacciones()).as("sin el resumen del objeto: nulo, no 0").isNull();
        assertThat(de(lista, "P1_3").espectadores()).isEqualTo(180L);
        meta.verify();
    }

    @Test
    @DisplayName("la compartida (parent_id) no pide cifras; si las de una publicación fallan, sale sin ellas y las demás siguen")
    void compartidaYFallo() {
        LectorFacebookMeta lector = lector(true);
        clavePagina("P1");
        conClaveDePagina("/P1/posts").andRespond(withSuccess("""
                {"data":[
                  {"id":"P1_1","parent_id":"P9_77","status_type":"shared_story","attachments":{"data":[{"type":"photo"}]},
                   "reactions":{"summary":{"total_count":5}}},
                  {"id":"P1_2","attachments":{"data":[{"type":"photo"}]}},
                  {"id":"P1_3","attachments":{"data":[{"type":"photo"}]}}]}
                """, MediaType.APPLICATION_JSON));
        conClaveDePagina("/P1_2/insights?").andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":{\"message\":\"(#10) Not enough permission\",\"code\":10}}"));
        conClaveDePagina("/P1_3/insights?").andRespond(withSuccess(insights(900, 500, 7), MediaType.APPLICATION_JSON));

        List<PublicacionFacebook> lista = lector.publicaciones("P1", true);

        PublicacionFacebook compartida = de(lista, "P1_1");
        assertThat(compartida.compartida()).isTrue();
        assertThat(compartida.visualizaciones()).isNull();
        assertThat(compartida.espectadores()).isNull();
        assertThat(compartida.clics()).isNull();
        assertThat(compartida.reacciones()).isEqualTo(5L);
        assertThat(de(lista, "P1_2").espectadores()).isNull();
        assertThat(de(lista, "P1_2").compartidos()).isZero();
        assertThat(de(lista, "P1_3").espectadores()).isEqualTo(500L);
        meta.verify();
    }

    @Test
    @DisplayName("sin ANALYZE no se pide ninguna estadística: solo la clave de la página y /posts")
    void sinEstadisticas() {
        LectorFacebookMeta lector = lector(false);
        clavePagina("P2");
        conClaveDePagina("/P2/posts").andRespond(withSuccess("""
                {"data":[{"id":"P2_1","attachments":{"data":[{"type":"photo"}]},"comments":{"summary":{"total_count":2}}}]}
                """, MediaType.APPLICATION_JSON));

        assertThat(lector.publicaciones("P2", false)).singleElement().satisfies(p -> {
            assertThat(p.espectadores()).isNull();
            assertThat(p.visualizaciones()).isNull();
            assertThat(p.clics()).isNull();
            assertThat(p.comentarios()).isEqualTo(2L);
        });
        meta.verify();
    }

    @Test
    @DisplayName("FR-025: la clave de la página no queda en la excepción, en la salida ni en el resultado")
    void nuncaLaClaveDePagina(CapturedOutput salida) {
        LectorFacebookMeta lector = lector(true);
        clavePagina("P1");
        conClaveDePagina("/P1/posts").andRespond(withSuccess("""
                {"data":[{"id":"P1_1","message":"Hola","attachments":{"data":[{"type":"photo"}]}}]}
                """, MediaType.APPLICATION_JSON));
        conClaveDePagina("/P1_1/insights?").andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":{\"message\":\"Bad token " + CLAVE_PAGINA + " or " + CLAVE + "\",\"code\":100}}"));

        List<PublicacionFacebook> lista = lector.publicaciones("P1", true);
        String json = JsonMapper.builder().build().writeValueAsString(lista);
        assertThat(json).doesNotContain(CLAVE_PAGINA).doesNotContain(CLAVE);
        assertThat(lista.toString()).doesNotContain(CLAVE_PAGINA);
        meta.verify();

        // Y si falla /posts con un mensaje que repite la clave de la página, la excepción no la lleva.
        LectorFacebookMeta otro = lector(false);
        clavePagina("P1");
        conClaveDePagina("/P1/posts").andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":{\"message\":\"Malformed access token " + CLAVE_PAGINA + "\",\"code\":100}}"));
        assertThatThrownBy(() -> otro.publicaciones("P1", true)).isInstanceOf(FalloMeta.NoDisponible.class)
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain(CLAVE_PAGINA).contains("***"));
        meta.verify();

        assertThat(salida.getAll()).doesNotContain(CLAVE_PAGINA).doesNotContain(CLAVE).contains("redes:");
    }

    @Test
    @DisplayName("una clave que Meta dice vencida (190) tumba la lista; el 190/2069032 (pide la clave de la página) no es clave vencida")
    void claves() {
        LectorFacebookMeta lector = lector(false);
        clavePagina("P1");
        conClaveDePagina("/P1/posts").andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":{\"message\":\"Session has expired\",\"code\":190}}"));
        assertThatThrownBy(() -> lector.publicaciones("P1", true)).isInstanceOf(FalloMeta.ClaveInvalida.class);
        meta.verify();

        LectorFacebookMeta otro = lector(false);
        clavePagina("P1");
        conClaveDePagina("/P1/posts").andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":{\"message\":\"must be called with a Page Access Token\",\"code\":190,"
                        + "\"error_subcode\":2069032}}"));
        assertThatThrownBy(() -> otro.publicaciones("P1", true)).isInstanceOf(FalloMeta.NoDisponible.class);
        meta.verify();
    }

    @Test
    @DisplayName("el tipo por adjunto y status_type (research R9): los seis adjuntos del sondeo, share, sin adjunto y otro")
    void tipos() {
        assertThat(LectorFacebookMeta.tipo("photo", "added_photos")).isEqualTo(TipoFacebook.FOTO);
        assertThat(LectorFacebookMeta.tipo("album", null)).isEqualTo(TipoFacebook.FOTO);
        assertThat(LectorFacebookMeta.tipo("cover_photo", null)).isEqualTo(TipoFacebook.FOTO);
        assertThat(LectorFacebookMeta.tipo("profile_media", null)).isEqualTo(TipoFacebook.FOTO);
        assertThat(LectorFacebookMeta.tipo("video_inline", null)).isEqualTo(TipoFacebook.VIDEO);
        assertThat(LectorFacebookMeta.tipo("video", null)).isEqualTo(TipoFacebook.VIDEO);
        assertThat(LectorFacebookMeta.tipo(null, "added_video")).isEqualTo(TipoFacebook.VIDEO);
        assertThat(LectorFacebookMeta.tipo("event", "created_event")).isEqualTo(TipoFacebook.EVENTO);
        assertThat(LectorFacebookMeta.tipo("share", "shared_story")).isEqualTo(TipoFacebook.ENLACE);
        assertThat(LectorFacebookMeta.tipo(null, "mobile_status_update")).isEqualTo(TipoFacebook.TEXTO);
        assertThat(LectorFacebookMeta.tipo("", null)).isEqualTo(TipoFacebook.TEXTO);
        assertThat(LectorFacebookMeta.tipo("native_templates", null)).isEqualTo(TipoFacebook.OTRO);
    }

    // ------------------------------------------------------------------ la ficha (T036)

    private static final String FOTO_JSON = """
            {"id":"P1_1","created_time":"2026-10-01T12:00:00+0000","message":"Primera línea\\nsegunda línea",
             "permalink_url":"https://www.facebook.com/p1_1","full_picture":"https://cdn.prueba/full.jpg",
             "status_type":"added_photos",
             "attachments":{"data":[{"type":"photo","media":{"image":{"src":"https://cdn.prueba/foto.jpg"}}}]},
             "shares":{"count":3},"comments":{"summary":{"total_count":4}},"reactions":{"summary":{"total_count":21}}}
            """;

    /** El objeto de la ficha, con la clave de la página y los campos de research R9. */
    private void objeto(String postId, String json) {
        conClaveDePagina("/" + postId + "?")
                .andExpect(queryParam("fields", containsString("full_picture")))
                .andExpect(queryParam("fields", containsString("parent_id")))
                .andExpect(queryParam("fields", containsString("comments.summary(true).limit(0)")))
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
    }

    /** El grupo base, con period=lifetime y sin desglose. */
    private ResponseActions base(String postId) {
        return conClaveDePagina("/" + postId + "/insights?")
                .andExpect(queryParam("metric", "post_media_view,post_total_media_view_unique,post_clicks,"
                        + "post_clicks_by_type,post_reactions_by_type_total"))
                .andExpect(queryParam("period", "lifetime"));
    }

    private ResponseActions publico(String postId, String desglose) {
        return conClaveDePagina("/" + postId + "/insights?")
                .andExpect(queryParam("metric", "post_media_view"))
                .andExpect(queryParam("breakdown", desglose));
    }

    private static String baseJson(String reacciones) {
        return """
                {"data":[
                  {"name":"post_media_view","period":"lifetime","values":[{"value":900}]},
                  {"name":"post_total_media_view_unique","period":"day","values":[{"value":0}]},
                  {"name":"post_total_media_view_unique","period":"lifetime","values":[{"value":500}]},
                  {"name":"post_clicks","period":"lifetime","values":[{"value":12}]},
                  {"name":"post_clicks_by_type","period":"lifetime","values":[{"value":{"other clicks":7,"photo view":5}}]},
                  {"name":"post_reactions_by_type_total","period":"lifetime","values":[{"value":%s}]}]}
                """.formatted(reacciones);
    }

    private static void sinValor(Cifra c, Motivo motivo) {
        assertThat(c.valor()).isNull();
        assertThat(c.motivo()).isEqualTo(motivo);
    }

    @Test
    @DisplayName("ficha de una foto: objeto y tres grupos con la clave de la página; lifetime; público con \"1\"/\"0\"; interacciones = suma")
    void fichaFoto() {
        LectorFacebookMeta lector = lector(true);
        clavePagina("P1");
        objeto("P1_1", FOTO_JSON);
        base("P1_1").andRespond(withSuccess(baseJson("{\"like\":15,\"love\":4,\"haha\":2}"), MediaType.APPLICATION_JSON));
        // La forma real que dio Meta en el sondeo (V4, 13/10): una entrada por parte, con la parte en su campo.
        publico("P1_1", "is_from_followers").andRespond(withSuccess("""
                {"data":[{"name":"post_media_view","period":"lifetime","values":[
                  {"value":300,"is_from_followers":"1"},{"value":600,"is_from_followers":"0"}]}]}
                """, MediaType.APPLICATION_JSON));
        // La otra forma en que Meta da un desglose (total_value.breakdowns), y sin la parte de anuncios.
        publico("P1_1", "is_from_ads").andRespond(withSuccess("""
                {"data":[{"name":"post_media_view","period":"lifetime","total_value":{"value":900,"breakdowns":[
                  {"dimension_keys":["is_from_ads"],"results":[{"dimension_values":["0"],"value":900}]}]}}]}
                """, MediaType.APPLICATION_JSON));

        FichaFacebook ficha = lector.ficha("P1", "P1_1", true);

        assertThat(ficha.id()).isEqualTo("P1_1");
        assertThat(ficha.paginaId()).isEqualTo("P1");
        assertThat(ficha.tipo()).isEqualTo(TipoFacebook.FOTO);
        assertThat(ficha.generadoEn()).isEqualTo(AHORA);
        assertThat(ficha.publicadaEn()).isEqualTo(Instant.parse("2026-10-01T12:00:00Z"));
        assertThat(ficha.texto()).as("el texto completo").isEqualTo("Primera línea\nsegunda línea");
        assertThat(ficha.enlace()).isEqualTo("https://www.facebook.com/p1_1");
        assertThat(ficha.compartida()).isFalse();
        assertThat(ficha.medios()).singleElement().satisfies(m -> {
            assertThat(m.tipo()).isEqualTo(TipoMedio.IMAGEN);
            assertThat(m.url()).isEqualTo("https://cdn.prueba/foto.jpg");
        });

        assertThat(ficha.resumen().visualizaciones().valor()).isEqualTo(900L);
        assertThat(ficha.resumen().espectadores().valor()).as("la entrada lifetime, nunca la day").isEqualTo(500L);
        assertThat(ficha.resumen().clicsTotal().valor()).as("post_clicks").isEqualTo(12L);
        sinValor(ficha.resumen().clicsEnlace(), Motivo.SIN_CONFIRMAR);
        assertThat(ficha.resumen().interacciones().valor()).as("21 + 4 + 3").isEqualTo(28L);

        assertThat(ficha.interacciones().reacciones().partes())
                .containsExactly(new Parte("like", 15), new Parte("love", 4), new Parte("haha", 2));
        assertThat(ficha.interacciones().comentarios().valor()).isEqualTo(4L);
        assertThat(ficha.interacciones().compartidos().valor()).isEqualTo(3L);
        sinValor(ficha.interacciones().guardados(), Motivo.RED);
        sinValor(ficha.interacciones().seguidores(), Motivo.RED);

        assertThat(ficha.publico().seguidoresFrenteAOtros().partes())
                .containsExactly(new Parte("otros", 600), new Parte("seguidores", 300));
        assertThat(ficha.publico().organicoFrenteAAnuncios().partes())
                .as("con la orgánica y sin la de anuncios, anuncios es 0 (decisión del 13/10, como V8)")
                .containsExactly(new Parte("organico", 900), new Parte("anuncios", 0));
        assertThat(ficha.reproduccion()).as("una foto no pide los grupos de video").isNull();
        assertThat(ficha.avisos()).isEmpty();
        assertThat(ficha.tieneFalloMeta()).isFalse();
        meta.verify();
    }

    @Test
    @DisplayName("ficha de un video: VIDEO (nunca REEL, sin video_insights), reproducción y «tiempo visto» por edad y sexo y por país (su código)")
    void fichaVideo() {
        LectorFacebookMeta lector = lector(true);
        clavePagina("P1");
        objeto("P1_3", """
                {"id":"P1_3","status_type":"added_video","message":"Un video",
                 "attachments":{"data":[{"type":"video_inline","media":{"image":{"src":"https://cdn.prueba/mini.jpg"},
                   "source":"https://cdn.prueba/video.mp4"}}]},
                 "comments":{"summary":{"total_count":2}},"reactions":{"summary":{"total_count":0}}}
                """);
        base("P1_3").andRespond(withSuccess(baseJson("{}"), MediaType.APPLICATION_JSON));
        publico("P1_3", "is_from_followers").andRespond(withSuccess("{\"data\":[]}", MediaType.APPLICATION_JSON));
        publico("P1_3", "is_from_ads").andRespond(withSuccess("""
                {"data":[{"name":"post_media_view","period":"lifetime","values":[{"value":{"0":800,"1":100}}]}]}
                """, MediaType.APPLICATION_JSON));
        conClaveDePagina("/P1_3/insights?")
                .andExpect(queryParam("metric", "post_video_avg_time_watched,post_video_views,post_video_view_time"))
                .andExpect(queryParam("period", "lifetime"))
                .andRespond(withSuccess("""
                        {"data":[
                          {"name":"post_video_avg_time_watched","period":"lifetime","values":[{"value":14200}]},
                          {"name":"post_video_views","period":"day","values":[{"value":3}]},
                          {"name":"post_video_views","period":"lifetime","values":[{"value":350}]},
                          {"name":"post_video_view_time","period":"lifetime","values":[{"value":4970000}]}]}
                        """, MediaType.APPLICATION_JSON));
        conClaveDePagina("/P1_3/insights?")
                .andExpect(queryParam("metric",
                        "post_video_view_time_by_age_bucket_and_gender,post_video_view_time_by_country_id"))
                .andExpect(queryParam("period", "lifetime"))
                .andRespond(withSuccess("""
                        {"data":[
                          {"name":"post_video_view_time_by_age_bucket_and_gender","period":"lifetime",
                           "values":[{"value":{"F.25-34":2100000,"M.25-34":1500000,"U.55-64":30000}}]},
                          {"name":"post_video_view_time_by_country_id","period":"lifetime",
                           "values":[{"value":{"Peru (PE)":4000000,"Mexico (MX)":900000,"Colombia (CO)":70000}}]}]}
                        """, MediaType.APPLICATION_JSON));

        FichaFacebook ficha = lector.ficha("P1", "P1_3", true);

        assertThat(ficha.tipo()).isEqualTo(TipoFacebook.VIDEO);
        assertThat(ficha.medios()).singleElement().satisfies(m -> {
            assertThat(m.tipo()).isEqualTo(TipoMedio.VIDEO);
            assertThat(m.url()).isEqualTo("https://cdn.prueba/video.mp4");
            assertThat(m.miniatura()).isEqualTo("https://cdn.prueba/mini.jpg");
        });
        ReproduccionFacebook r = ficha.reproduccion();
        assertThat(r.tiempoMedio().valor()).isEqualTo(14_200L);
        assertThat(r.reproducciones3s().valor()).as("la entrada lifetime").isEqualTo(350L);
        assertThat(r.tiempoTotal().valor()).isEqualTo(4_970_000L);
        assertThat(r.tiempoPorEdadYSexo().partes()).containsExactly(new Parte("F.25-34", 2_100_000),
                new Parte("M.25-34", 1_500_000), new Parte("U.55-64", 30_000));
        assertThat(r.tiempoPorPais().partes()).containsExactly(new Parte("PE", 4_000_000), new Parte("MX", 900_000),
                new Parte("CO", 70_000));

        assertThat(ficha.interacciones().reacciones().partes()).as("{} es que no hubo ninguna").isEmpty();
        assertThat(ficha.interacciones().reacciones().motivo()).isNull();
        assertThat(ficha.interacciones().compartidos().valor()).as("sin shares, 0 (V8)").isEqualTo(0L);
        assertThat(ficha.resumen().interacciones().valor()).isEqualTo(2L);
        sinValor(ficha.resumen().clicsEnlace(), Motivo.SIN_CONFIRMAR);
        assertThat(ficha.publico().seguidoresFrenteAOtros().motivo())
                .as("Meta respondió sin el desglose: no se inventa").isEqualTo(Motivo.FALLO_META);
        assertThat(ficha.publico().organicoFrenteAAnuncios().partes())
                .containsExactly(new Parte("organico", 800), new Parte("anuncios", 100));
        meta.verify();
    }

    @Test
    @DisplayName("ficha de un video con menos de 100 personas: los desgloses vacíos son MINIMO_PERSONAS; la reproducción sí")
    void fichaVideoPocasPersonas() {
        LectorFacebookMeta lector = lector(true);
        clavePagina("P1");
        objeto("P1_4", """
                {"id":"P1_4","status_type":"added_video","attachments":{"data":[{"type":"video_inline"}]},
                 "comments":{"summary":{"total_count":0}},"reactions":{"summary":{"total_count":1}}}
                """);
        base("P1_4").andRespond(withSuccess(baseJson("{\"like\":1}"), MediaType.APPLICATION_JSON));
        publico("P1_4", "is_from_followers").andRespond(withSuccess("{\"data\":[]}", MediaType.APPLICATION_JSON));
        publico("P1_4", "is_from_ads").andRespond(withSuccess("{\"data\":[]}", MediaType.APPLICATION_JSON));
        conClaveDePagina("/P1_4/insights?").andExpect(queryParam("metric", containsString("avg_time_watched")))
                .andRespond(withSuccess("""
                        {"data":[{"name":"post_video_avg_time_watched","period":"lifetime","values":[{"value":9800}]},
                          {"name":"post_video_views","period":"lifetime","values":[{"value":40}]},
                          {"name":"post_video_view_time","period":"lifetime","values":[{"value":392000}]}]}
                        """, MediaType.APPLICATION_JSON));
        conClaveDePagina("/P1_4/insights?").andExpect(queryParam("metric", containsString("by_age_bucket")))
                .andRespond(withSuccess("""
                        {"data":[
                          {"name":"post_video_view_time_by_age_bucket_and_gender","period":"lifetime","values":[{"value":{}}]},
                          {"name":"post_video_view_time_by_country_id","period":"lifetime","values":[{"value":{}}]}]}
                        """, MediaType.APPLICATION_JSON));

        FichaFacebook ficha = lector.ficha("P1", "P1_4", true);

        assertThat(ficha.reproduccion().tiempoMedio().valor()).isEqualTo(9_800L);
        assertThat(ficha.reproduccion().tiempoPorEdadYSexo().motivo()).isEqualTo(Motivo.MINIMO_PERSONAS);
        assertThat(ficha.reproduccion().tiempoPorPais().motivo()).isEqualTo(Motivo.MINIMO_PERSONAS);
        assertThat(ficha.avisos()).as("sin imagen en el video").containsExactly(AvisoFicha.IMAGEN_NO_DISPONIBLE);
        meta.verify();
    }

    @Test
    @DisplayName("ficha de la compartida (parent_id): ningún grupo de métricas; todas sus cifras COMPARTIDA y el aviso (FR-023)")
    void fichaCompartida() {
        LectorFacebookMeta lector = lector(false);
        clavePagina("P1");
        objeto("P1_8", """
                {"id":"P1_8","parent_id":"P9_77","status_type":"shared_story",
                 "attachments":{"data":[{"type":"photo","media":{"image":{"src":"https://cdn.prueba/c.jpg"}}}]},
                 "comments":{"summary":{"total_count":0}},"reactions":{"summary":{"total_count":0}}}
                """);

        FichaFacebook ficha = lector.ficha("P1", "P1_8", true);

        assertThat(ficha.compartida()).isTrue();
        assertThat(ficha.avisos()).containsExactly(AvisoFicha.COMPARTIDA);
        assertThat(List.of(ficha.resumen().visualizaciones(), ficha.resumen().espectadores(),
                ficha.resumen().interacciones(), ficha.resumen().clicsEnlace(), ficha.resumen().clicsTotal(),
                ficha.interacciones().comentarios(), ficha.interacciones().compartidos()))
                .as("nunca los ceros que devuelve Meta").allSatisfy(c -> sinValor(c, Motivo.COMPARTIDA));
        assertThat(ficha.interacciones().reacciones().motivo()).isEqualTo(Motivo.COMPARTIDA);
        assertThat(ficha.publico().seguidoresFrenteAOtros().motivo()).isEqualTo(Motivo.COMPARTIDA);
        sinValor(ficha.interacciones().guardados(), Motivo.RED);
        assertThat(ficha.medios()).hasSize(1);
        meta.verify();
    }

    @Test
    @DisplayName("ficha sin ANALYZE: ningún grupo; PERMISO en lo de Meta Insights, las del objeto y la vista previa sí; sin imagen, el aviso")
    void fichaSinAnalyze() {
        LectorFacebookMeta lector = lector(false);
        clavePagina("P2");
        objeto("P2_1", """
                {"id":"P2_1","status_type":"added_video","message":"Hola",
                 "attachments":{"data":[{"type":"video_inline"}]},
                 "comments":{"summary":{"total_count":2}},"reactions":{"summary":{"total_count":5}}}
                """);

        FichaFacebook ficha = lector.ficha("P2", "P2_1", false);

        assertThat(ficha.avisos()).containsExactly(AvisoFicha.SIN_PERMISO_ESTADISTICAS, AvisoFicha.IMAGEN_NO_DISPONIBLE);
        assertThat(List.of(ficha.resumen().visualizaciones(), ficha.resumen().espectadores(),
                ficha.resumen().clicsTotal(), ficha.resumen().clicsEnlace(), ficha.reproduccion().tiempoMedio(),
                ficha.reproduccion().reproducciones3s(), ficha.reproduccion().tiempoTotal()))
                .allSatisfy(c -> sinValor(c, Motivo.PERMISO));
        assertThat(ficha.resumen().espectadores().detalle()).contains("ANALYZE");
        assertThat(ficha.reproduccion().tiempoPorEdadYSexo().motivo()).isEqualTo(Motivo.PERMISO);
        assertThat(ficha.interacciones().reacciones().motivo()).isEqualTo(Motivo.PERMISO);
        assertThat(ficha.resumen().interacciones().valor()).as("5 + 2 + 0, del objeto").isEqualTo(7L);
        assertThat(ficha.interacciones().comentarios().valor()).isEqualTo(2L);
        assertThat(ficha.texto()).isEqualTo("Hola");
        meta.verify();
    }

    @Test
    @DisplayName("ficha: un grupo que falla solo apaga sus cifras (FALLO_META con el mensaje de Meta); sin reacciones del objeto, la suma dice cuál falta")
    void fichaGrupoQueFalla() {
        LectorFacebookMeta lector = lector(true);
        clavePagina("P1");
        objeto("P1_1", """
                {"id":"P1_1","attachments":{"data":[{"type":"photo"}]},"full_picture":"https://cdn.prueba/full.jpg",
                 "comments":{"summary":{"total_count":4}}}
                """);
        base("P1_1").andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":{\"message\":\"(#100) Una métrica no vale\",\"code\":100}}"));
        publico("P1_1", "is_from_followers").andRespond(withSuccess("""
                {"data":[{"name":"post_media_view","period":"lifetime","values":[{"value":{"1":30,"0":60}}]}]}
                """, MediaType.APPLICATION_JSON));
        publico("P1_1", "is_from_ads").andRespond(withSuccess("""
                {"data":[{"name":"post_media_view","period":"lifetime","values":[{"value":{"0":90}}]}]}
                """, MediaType.APPLICATION_JSON));

        FichaFacebook ficha = lector.ficha("P1", "P1_1", true);

        sinValor(ficha.resumen().visualizaciones(), Motivo.FALLO_META);
        assertThat(ficha.resumen().visualizaciones().detalle()).isEqualTo("(#100) Una métrica no vale");
        sinValor(ficha.resumen().espectadores(), Motivo.FALLO_META);
        sinValor(ficha.resumen().clicsTotal(), Motivo.FALLO_META);
        assertThat(ficha.interacciones().reacciones().motivo()).isEqualTo(Motivo.FALLO_META);
        sinValor(ficha.resumen().interacciones(), Motivo.FALLO_META);
        assertThat(ficha.resumen().interacciones().detalle()).contains("las reacciones");
        assertThat(ficha.publico().seguidoresFrenteAOtros().partes()).hasSize(2);
        assertThat(ficha.medios()).singleElement().satisfies(m -> assertThat(m.url()).isEqualTo("https://cdn.prueba/full.jpg"));
        assertThat(ficha.tieneFalloMeta()).as("no pisa una copia completa").isTrue();
        meta.verify();
    }

    @Test
    @DisplayName("ficha: la borrada (100/33) es PublicacionNoExiste; un 190 en un grupo tumba la ficha (clave vencida)")
    void fichaBorradaYClaveVencida() {
        LectorFacebookMeta lector = lector(false);
        clavePagina("P1");
        conClaveDePagina("/P1_9?").andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":{\"message\":\"Object does not exist\",\"code\":100,\"error_subcode\":33}}"));
        assertThatThrownBy(() -> lector.ficha("P1", "P1_9", true)).isInstanceOf(PublicacionNoExiste.class);
        meta.verify();

        LectorFacebookMeta otro = lector(true);
        clavePagina("P1");
        objeto("P1_1", FOTO_JSON);
        base("P1_1").andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":{\"message\":\"Session has expired\",\"code\":190}}"));
        publico("P1_1", "is_from_followers").andRespond(withSuccess("{\"data\":[]}", MediaType.APPLICATION_JSON));
        publico("P1_1", "is_from_ads").andRespond(withSuccess("{\"data\":[]}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> otro.ficha("P1", "P1_1", true)).isInstanceOf(FalloMeta.ClaveInvalida.class);
    }

    @Test
    @DisplayName("FR-025 en la ficha: la clave de la página no queda en el detalle, el JSON, el registro ni la excepción")
    void fichaNuncaLaClave(CapturedOutput salida) {
        LectorFacebookMeta lector = lector(true);
        clavePagina("P1");
        objeto("P1_1", FOTO_JSON);
        base("P1_1").andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":{\"message\":\"Bad token " + CLAVE_PAGINA + " or " + CLAVE + "\",\"code\":100}}"));
        publico("P1_1", "is_from_followers").andRespond(withSuccess("{\"data\":[]}", MediaType.APPLICATION_JSON));
        publico("P1_1", "is_from_ads").andRespond(withSuccess("{\"data\":[]}", MediaType.APPLICATION_JSON));

        FichaFacebook ficha = lector.ficha("P1", "P1_1", true);
        assertThat(ficha.resumen().espectadores().detalle()).doesNotContain(CLAVE_PAGINA).doesNotContain(CLAVE)
                .contains("***");
        String json = JsonMapper.builder().build().writeValueAsString(ficha);
        assertThat(json).doesNotContain(CLAVE_PAGINA).doesNotContain(CLAVE);
        meta.verify();

        LectorFacebookMeta otro = lector(false);
        clavePagina("P1");
        conClaveDePagina("/P1_1?").andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":{\"message\":\"Malformed access token " + CLAVE_PAGINA + "\",\"code\":100}}"));
        assertThatThrownBy(() -> otro.ficha("P1", "P1_1", true)).isInstanceOf(FalloMeta.NoDisponible.class)
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain(CLAVE_PAGINA));
        meta.verify();

        assertThat(salida.getAll()).doesNotContain(CLAVE_PAGINA).doesNotContain(CLAVE).contains("redes:");
    }

    @Test
    @DisplayName("ficha: un tipo de clic que el sondeo no vio se apunta en el registro (V3), sin que cambien los clics en el enlace")
    void fichaTipoDeClicNuevo(CapturedOutput salida) {
        LectorFacebookMeta lector = lector(true);
        clavePagina("P1");
        objeto("P1_5", """
                {"id":"P1_5","attachments":{"data":[{"type":"share","media":{"image":{"src":"https://cdn.prueba/e.jpg"}}}]},
                 "comments":{"summary":{"total_count":0}},"reactions":{"summary":{"total_count":0}}}
                """);
        base("P1_5").andRespond(withSuccess("""
                {"data":[{"name":"post_clicks","period":"lifetime","values":[{"value":9}]},
                  {"name":"post_clicks_by_type","period":"lifetime","values":[{"value":{"link clicks":6,"other clicks":3}}]}]}
                """, MediaType.APPLICATION_JSON));
        publico("P1_5", "is_from_followers").andRespond(withSuccess("{\"data\":[]}", MediaType.APPLICATION_JSON));
        publico("P1_5", "is_from_ads").andRespond(withSuccess("{\"data\":[]}", MediaType.APPLICATION_JSON));

        FichaFacebook ficha = lector.ficha("P1", "P1_5", true);

        assertThat(ficha.tipo()).isEqualTo(TipoFacebook.ENLACE);
        sinValor(ficha.resumen().clicsEnlace(), Motivo.SIN_CONFIRMAR);
        assertThat(ficha.resumen().clicsTotal().valor()).isEqualTo(9L);
        assertThat(salida.getAll()).contains("[link clicks]");
        meta.verify();
    }

    // ------------------------------------------------------------------ el resumen de la página (T042)

    private static final Rango SIETE = new Rango(AHORA.minus(Duration.ofDays(14)), AHORA.minus(Duration.ofDays(7)),
            AHORA);
    private static final Rango TREINTA = new Rango(AHORA.minus(Duration.ofDays(60)), AHORA.minus(Duration.ofDays(30)),
            AHORA);
    private static final String DIARIAS = "page_media_view,page_post_engagements,page_views_total,page_total_actions,"
            + "page_actions_post_reactions_total";
    private static final String VIDEO_PAGINA = "page_video_views,page_video_view_time";
    private static final String SEGUIDORES_PAGINA = "page_daily_follows_unique,page_daily_unfollows_unique";

    /** Los {@code values} de una métrica, un día cada uno: el primero acaba {@code primerFin} a las 07:00 UTC. */
    private static String valores(String primerFin, Object... valores) {
        LocalDate dia = LocalDate.parse(primerFin);
        StringJoiner lista = new StringJoiner(",", "[", "]");
        for (int i = 0; i < valores.length; i++) {
            lista.add("{\"value\":" + valores[i] + ",\"end_time\":\"" + dia.plusDays(i) + "T07:00:00+0000\"}");
        }
        return lista.toString();
    }

    private static String metrica(String nombre, String periodo, String valores) {
        return "{\"name\":\"" + nombre + "\",\"period\":\"" + periodo + "\",\"values\":" + valores + "}";
    }

    private static String data(String... metricas) {
        return "{\"data\":[" + String.join(",", metricas) + "]}";
    }

    private static String segundos(Instant instante) {
        return Long.toString(instante.getEpochSecond());
    }

    /** Un grupo del resumen: {@code /{pagina}/insights} con sus métricas y su periodo, con la clave de la página. */
    private ResponseActions grupoPagina(String metricas, String periodo) {
        return conClaveDePagina("/P1/insights?").andExpect(queryParam("metric", metricas))
                .andExpect(queryParam("period", periodo));
    }

    private ResponseActions seguidoresDeHoy() {
        return conClaveDePagina("/P1?").andExpect(queryParam("fields", "followers_count"));
    }

    private static RequestMatcher sinRango() {
        return pedido -> assertThat(pedido.getURI().getQuery()).doesNotContain("since").doesNotContain("until");
    }

    private static ResponseCreatorConError error(String mensaje, int codigo) {
        return new ResponseCreatorConError(mensaje, codigo);
    }

    /** Una respuesta de error de Meta, como la da la Graph API. */
    private record ResponseCreatorConError(String mensaje, int codigo)
            implements org.springframework.test.web.client.ResponseCreator {
        @Override
        public org.springframework.http.client.ClientHttpResponse createResponse(
                org.springframework.http.client.ClientHttpRequest pedido) throws java.io.IOException {
            return withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
                    .body("{\"error\":{\"message\":\"" + mensaje + "\",\"code\":" + codigo + "}}").createResponse(pedido);
        }
    }

    @Test
    @DisplayName("resumen con 7 días: la clave de la página, followers_count y los grupos (day de desdeAnterior a hasta, week, público del periodo, países sin rango)")
    void resumenSieteDias() {
        LectorFacebookMeta lector = lector(true);
        clavePagina("P1");
        seguidoresDeHoy().andRespond(withSuccess("{\"followers_count\":23,\"id\":\"P1\"}", MediaType.APPLICATION_JSON));
        grupoPagina(DIARIAS, "day")
                .andExpect(queryParam("since", segundos(SIETE.desdeAnterior())))
                .andExpect(queryParam("until", segundos(AHORA)))
                .andRespond(withSuccess(data(
                        metrica("page_media_view", "day", valores("2026-09-30", 10, 20, 30, 40, 50, 60, 70, 80, 90, 100,
                                110, 120, 130, 140)),
                        metrica("page_post_engagements", "day", valores("2026-09-30", 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11,
                                12, 13, 14)),
                        metrica("page_views_total", "day", valores("2026-10-07", 5, 5, 5, 5, 5, 5, 5)),
                        metrica("page_total_actions", "day", valores("2026-10-12", 2, "null")),
                        metrica("page_actions_post_reactions_total", "day", valores("2026-10-11",
                                "{\"like\":3,\"love\":1}", "{}", "{\"wow\":2}"))), MediaType.APPLICATION_JSON));
        grupoPagina(VIDEO_PAGINA, "day").andExpect(queryParam("since", segundos(SIETE.desdeAnterior())))
                .andRespond(withSuccess(data(
                        metrica("page_video_views", "day", valores("2026-10-13", 7)),
                        metrica("page_video_view_time", "day", valores("2026-10-13", 63000))), MediaType.APPLICATION_JSON));
        grupoPagina(SEGUIDORES_PAGINA, "day").andExpect(queryParam("since", segundos(SIETE.desdeAnterior())))
                .andRespond(withSuccess(data(
                        metrica("page_daily_follows_unique", "day", valores("2026-10-12", 1, 0)),
                        metrica("page_daily_unfollows_unique", "day", valores("2026-10-12", 0, 1))),
                        MediaType.APPLICATION_JSON));
        grupoPagina("page_total_media_view_unique", "week")
                .andExpect(queryParam("since", segundos(SIETE.desdeAnterior())))
                .andExpect(queryParam("until", segundos(AHORA)))
                .andRespond(withSuccess(data(metrica("page_total_media_view_unique", "week",
                        valores("2026-10-12", 310, 325))), MediaType.APPLICATION_JSON));
        grupoPagina("page_media_view", "day").andExpect(queryParam("breakdown", "is_from_followers"))
                .andExpect(queryParam("since", segundos(SIETE.desde())))
                .andExpect(queryParam("until", segundos(AHORA)))
                // La forma real de la página (V13, 13/10): por día, una entrada por parte con la parte en su campo.
                .andRespond(withSuccess("""
                        {"data":[{"name":"page_media_view","period":"day","values":[
                          {"value":5,"end_time":"2026-10-12T07:00:00+0000","is_from_followers":"1"},
                          {"value":3,"end_time":"2026-10-12T07:00:00+0000","is_from_followers":"0"},
                          {"value":2,"end_time":"2026-10-13T07:00:00+0000","is_from_followers":"1"},
                          {"value":10,"end_time":"2026-10-13T07:00:00+0000","is_from_followers":"0"}]}]}
                        """, MediaType.APPLICATION_JSON));
        grupoPagina("page_media_view", "day").andExpect(queryParam("breakdown", "is_from_ads"))
                .andExpect(queryParam("since", segundos(SIETE.desde())))
                .andRespond(withSuccess("""
                        {"data":[{"name":"page_media_view","period":"day","total_value":{"value":80,"breakdowns":[
                          {"dimension_keys":["is_from_ads"],"results":[{"dimension_values":["0"],"value":70},
                           {"dimension_values":["1"],"value":10}]}]}}]}
                        """, MediaType.APPLICATION_JSON));
        grupoPagina("page_follows_country", "lifetime").andExpect(sinRango())
                .andRespond(withSuccess(data(metrica("page_follows_country", "lifetime",
                        valores("2026-10-12", "{\"Peru (PE)\":12,\"MX\":3}", "{\"PE\":15,\"MX\":4,\"US\":1}"))),
                        MediaType.APPLICATION_JSON));

        DatosPagina datos = lector.datosPagina("P1", SIETE, true, true);

        assertThat(datos.seguidores()).isEqualTo(23L);
        assertThat(datos.visualizaciones().dias()).hasSize(14);
        assertThat(datos.visualizaciones().dias().getFirst())
                .isEqualTo(new Dia<>(Instant.parse("2026-09-30T07:00:00Z"), 10L));
        assertThat(datos.visualizaciones().dias().getLast())
                .isEqualTo(new Dia<>(Instant.parse("2026-10-13T07:00:00Z"), 140L));
        assertThat(datos.visitas().dias()).hasSize(7);
        assertThat(datos.clicsAcciones().dias()).as("un día sin número no cuenta, ni como 0")
                .containsExactly(new Dia<>(Instant.parse("2026-10-12T07:00:00Z"), 2L));
        assertThat(datos.tiempoVideo().dias()).extracting(Dia::valor).containsExactly(63_000L);
        assertThat(datos.seguidoresGanados().dias()).extracting(Dia::valor).containsExactly(1L, 0L);
        assertThat(datos.seguidoresPerdidos().dias()).extracting(Dia::valor).containsExactly(0L, 1L);
        assertThat(datos.espectadoresSemana().dias()).as("los de cada semana, tal cual: nunca una suma")
                .extracting(Dia::valor).containsExactly(310L, 325L);
        assertThat(datos.reacciones().dias()).extracting(Dia::valor)
                .containsExactly(Map.of("like", 3L, "love", 1L), Map.of(), Map.of("wow", 2L));
        assertThat(datos.publico().seguidoresFrenteAOtros().partes())
                .containsExactly(new Parte("otros", 13L), new Parte("seguidores", 7L));
        assertThat(datos.publico().organicoFrenteAAnuncios().partes())
                .containsExactly(new Parte("organico", 70L), new Parte("anuncios", 10L));
        assertThat(datos.seguidoresPorPais().partes()).as("el último valor, por código de país")
                .containsExactly(new Parte("PE", 15L), new Parte("MX", 4L), new Parte("US", 1L));
        meta.verify();
    }

    @Test
    @DisplayName("resumen con 30 días: sin pedir espectadores; un grupo que falla deja sus cifras en FALLO_META y el resto sigue; países vacíos SIN_DATO")
    void resumenGrupoQueFalla() {
        LectorFacebookMeta lector = lector(true);
        clavePagina("P1");
        seguidoresDeHoy().andRespond(error("(#100) Tried accessing nonexisting field", 100));
        grupoPagina(DIARIAS, "day").andExpect(queryParam("since", segundos(TREINTA.desdeAnterior())))
                .andRespond(error("(#100) Invalid metric", 100));
        grupoPagina(VIDEO_PAGINA, "day").andRespond(withSuccess(data(
                metrica("page_video_views", "day", valores("2026-10-13", 7))), MediaType.APPLICATION_JSON));
        grupoPagina(SEGUIDORES_PAGINA, "day").andRespond(withSuccess(data(
                metrica("page_daily_follows_unique", "day", valores("2026-10-13", 2)),
                metrica("page_daily_unfollows_unique", "day", valores("2026-10-13", 0))), MediaType.APPLICATION_JSON));
        grupoPagina("page_media_view", "day").andExpect(queryParam("breakdown", "is_from_followers"))
                .andExpect(queryParam("since", segundos(TREINTA.desde())))
                .andRespond(withSuccess(data(metrica("page_media_view", "day", valores("2026-10-13", 40))),
                        MediaType.APPLICATION_JSON));
        grupoPagina("page_media_view", "day").andExpect(queryParam("breakdown", "is_from_ads"))
                .andRespond(error("(#10) Not enough permission", 10));
        grupoPagina("page_follows_country", "lifetime").andRespond(withSuccess("{\"data\":[]}", MediaType.APPLICATION_JSON));

        DatosPagina datos = lector.datosPagina("P1", TREINTA, false, true);

        assertThat(datos.seguidores()).as("sin followers_count: nulo, nunca 0").isNull();
        for (Serie<?> serie : List.of(datos.visualizaciones(), datos.interacciones(), datos.visitas(),
                datos.clicsAcciones(), datos.reacciones())) {
            assertThat(serie.motivo()).isEqualTo(Motivo.FALLO_META);
            assertThat(serie.detalle()).contains("Invalid metric");
            assertThat(serie.dias()).isEmpty();
        }
        assertThat(datos.reproducciones3s().dias()).extracting(Dia::valor).containsExactly(7L);
        assertThat(datos.tiempoVideo().motivo()).as("Meta respondió sin ella").isEqualTo(Motivo.FALLO_META);
        assertThat(datos.seguidoresGanados().dias()).extracting(Dia::valor).containsExactly(2L);
        assertThat(datos.espectadoresSemana()).as("con 30 días no se piden").isNull();
        assertThat(datos.publico().seguidoresFrenteAOtros().motivo()).as("sin el desglose").isEqualTo(Motivo.FALLO_META);
        assertThat(datos.publico().organicoFrenteAAnuncios().motivo()).isEqualTo(Motivo.FALLO_META);
        assertThat(datos.publico().organicoFrenteAAnuncios().detalle()).contains("Not enough permission");
        assertThat(datos.seguidoresPorPais().motivo()).isEqualTo(Motivo.SIN_DATO);
        assertThat(datos.seguidoresPorPais().detalle()).isEqualTo(LectorFacebookMeta.SIN_PAISES);
        meta.verify();

        // Los países que llegan sin valores o con {} también son SIN_DATO.
        for (String vacio : List.of(data(metrica("page_follows_country", "lifetime", "[]")),
                data(metrica("page_follows_country", "lifetime", valores("2026-10-13", "{}"))))) {
            LectorFacebookMeta otro = lector(true);
            clavePagina("P1");
            seguidoresDeHoy().andRespond(withSuccess("{\"followers_count\":23}", MediaType.APPLICATION_JSON));
            grupoPagina(DIARIAS, "day").andRespond(withSuccess("{\"data\":[]}", MediaType.APPLICATION_JSON));
            grupoPagina(VIDEO_PAGINA, "day").andRespond(withSuccess("{\"data\":[]}", MediaType.APPLICATION_JSON));
            grupoPagina(SEGUIDORES_PAGINA, "day").andRespond(withSuccess("{\"data\":[]}", MediaType.APPLICATION_JSON));
            grupoPagina("page_media_view", "day").andExpect(queryParam("breakdown", "is_from_followers"))
                    .andRespond(withSuccess("{\"data\":[]}", MediaType.APPLICATION_JSON));
            grupoPagina("page_media_view", "day").andExpect(queryParam("breakdown", "is_from_ads"))
                    .andRespond(withSuccess("{\"data\":[]}", MediaType.APPLICATION_JSON));
            grupoPagina("page_follows_country", "lifetime").andRespond(withSuccess(vacio, MediaType.APPLICATION_JSON));
            assertThat(otro.datosPagina("P1", TREINTA, false, true).seguidoresPorPais().motivo())
                    .isEqualTo(Motivo.SIN_DATO);
            meta.verify();
        }
    }

    @Test
    @DisplayName("resumen: si ningún grupo responde, falla (para la copia); un 190 lo tumba; sin ANALYZE solo la clave y followers_count")
    void resumenFallosYSinAnalyze() {
        LectorFacebookMeta lector = lector(true);
        clavePagina("P1");
        seguidoresDeHoy().andRespond(withSuccess("{\"followers_count\":23}", MediaType.APPLICATION_JSON));
        grupoPagina(DIARIAS, "day").andRespond(error("Service temporarily unavailable", 2));
        grupoPagina(VIDEO_PAGINA, "day").andRespond(error("Service temporarily unavailable", 2));
        grupoPagina(SEGUIDORES_PAGINA, "day").andRespond(error("Service temporarily unavailable", 2));
        grupoPagina("page_total_media_view_unique", "week").andRespond(error("Service temporarily unavailable", 2));
        grupoPagina("page_media_view", "day").andExpect(queryParam("breakdown", "is_from_followers"))
                .andRespond(error("Service temporarily unavailable", 2));
        grupoPagina("page_media_view", "day").andExpect(queryParam("breakdown", "is_from_ads"))
                .andRespond(error("Service temporarily unavailable", 2));
        grupoPagina("page_follows_country", "lifetime").andRespond(error("Service temporarily unavailable", 2));
        assertThatThrownBy(() -> lector.datosPagina("P1", SIETE, true, true)).isInstanceOf(FalloMeta.NoDisponible.class)
                .hasMessageContaining("temporarily unavailable");

        LectorFacebookMeta vencida = lector(true);
        clavePagina("P1");
        seguidoresDeHoy().andRespond(withSuccess("{\"followers_count\":23}", MediaType.APPLICATION_JSON));
        grupoPagina(DIARIAS, "day").andRespond(error("Session has expired", 190));
        grupoPagina(VIDEO_PAGINA, "day").andRespond(withSuccess("{\"data\":[]}", MediaType.APPLICATION_JSON));
        grupoPagina(SEGUIDORES_PAGINA, "day").andRespond(withSuccess("{\"data\":[]}", MediaType.APPLICATION_JSON));
        grupoPagina("page_media_view", "day").andExpect(queryParam("breakdown", "is_from_followers"))
                .andRespond(withSuccess("{\"data\":[]}", MediaType.APPLICATION_JSON));
        grupoPagina("page_media_view", "day").andExpect(queryParam("breakdown", "is_from_ads"))
                .andRespond(withSuccess("{\"data\":[]}", MediaType.APPLICATION_JSON));
        grupoPagina("page_follows_country", "lifetime").andRespond(withSuccess("{\"data\":[]}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> vencida.datosPagina("P1", TREINTA, false, true))
                .isInstanceOf(FalloMeta.ClaveInvalida.class);

        LectorFacebookMeta sinAnalyze = lector(false);
        clavePagina("P2");
        conClaveDePagina("/P2?").andExpect(queryParam("fields", "followers_count"))
                .andRespond(withSuccess("{\"followers_count\":58}", MediaType.APPLICATION_JSON));
        DatosPagina dos = sinAnalyze.datosPagina("P2", TREINTA, false, false);
        assertThat(dos.conEstadisticas()).isFalse();
        assertThat(dos.seguidores()).isEqualTo(58L);
        meta.verify();
    }

    @Test
    @DisplayName("FR-025 en el resumen: la clave de la página no queda en el detalle, el JSON, el registro ni la excepción")
    void resumenNuncaLaClave(CapturedOutput salida) {
        LectorFacebookMeta lector = lector(true);
        clavePagina("P1");
        seguidoresDeHoy().andRespond(error("Bad token " + CLAVE_PAGINA, 100));
        grupoPagina(DIARIAS, "day").andRespond(error("Bad token " + CLAVE_PAGINA + " or " + CLAVE, 100));
        grupoPagina(VIDEO_PAGINA, "day").andRespond(withSuccess("{\"data\":[]}", MediaType.APPLICATION_JSON));
        grupoPagina(SEGUIDORES_PAGINA, "day").andRespond(withSuccess("{\"data\":[]}", MediaType.APPLICATION_JSON));
        grupoPagina("page_media_view", "day").andExpect(queryParam("breakdown", "is_from_followers"))
                .andRespond(withSuccess("{\"data\":[]}", MediaType.APPLICATION_JSON));
        grupoPagina("page_media_view", "day").andExpect(queryParam("breakdown", "is_from_ads"))
                .andRespond(withSuccess("{\"data\":[]}", MediaType.APPLICATION_JSON));
        grupoPagina("page_follows_country", "lifetime").andRespond(withSuccess("{\"data\":[]}", MediaType.APPLICATION_JSON));

        DatosPagina datos = lector.datosPagina("P1", TREINTA, false, true);
        assertThat(datos.visualizaciones().detalle()).doesNotContain(CLAVE_PAGINA).doesNotContain(CLAVE).contains("***");
        assertThat(JsonMapper.builder().build().writeValueAsString(datos)).doesNotContain(CLAVE_PAGINA)
                .doesNotContain(CLAVE);
        assertThat(datos.toString()).doesNotContain(CLAVE_PAGINA);
        meta.verify();

        LectorFacebookMeta otro = lector(true);
        clavePagina("P1");
        seguidoresDeHoy().andRespond(withSuccess("{\"followers_count\":23}", MediaType.APPLICATION_JSON));
        for (String[] g : List.of(new String[] {DIARIAS, "day"}, new String[] {VIDEO_PAGINA, "day"},
                new String[] {SEGUIDORES_PAGINA, "day"}, new String[] {"page_follows_country", "lifetime"})) {
            grupoPagina(g[0], g[1]).andRespond(error("Malformed access token " + CLAVE_PAGINA, 100));
        }
        for (String desglose : List.of("is_from_followers", "is_from_ads")) {
            grupoPagina("page_media_view", "day").andExpect(queryParam("breakdown", desglose))
                    .andRespond(error("Malformed access token " + CLAVE_PAGINA, 100));
        }
        assertThatThrownBy(() -> otro.datosPagina("P1", TREINTA, false, true)).isInstanceOf(FalloMeta.NoDisponible.class)
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain(CLAVE_PAGINA).contains("***"));
        meta.verify();

        assertThat(salida.getAll()).doesNotContain(CLAVE_PAGINA).doesNotContain(CLAVE).contains("redes:");
    }

    @Test
    @DisplayName("anuncios en 0 solo con la parte orgánica: sin ninguna de las dos, o con un motivo, no se toca")
    void anunciosEnCero() {
        assertThat(LectorFacebookMeta.anunciosEnCero(Desglose.de(Map.of("organico", 40L))).partes())
                .containsExactly(new Parte("organico", 40L), new Parte("anuncios", 0L));
        assertThat(LectorFacebookMeta.anunciosEnCero(Desglose.de(Map.of("organico", 40L, "anuncios", 5L))).partes())
                .containsExactly(new Parte("organico", 40L), new Parte("anuncios", 5L));
        assertThat(LectorFacebookMeta.anunciosEnCero(Desglose.de(List.of())).partes()).isEmpty();
        assertThat(LectorFacebookMeta.anunciosEnCero(Desglose.noDisponible(Motivo.FALLO_META, "x")).motivo())
                .isEqualTo(Motivo.FALLO_META);
    }
}
