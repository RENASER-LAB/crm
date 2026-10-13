package com.renaser.crm.renaser_crm.redes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequest;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.response.MockRestResponseCreators;
import org.springframework.web.client.RestClient;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.redes.aplicacion.CacheRedes;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorFacebook.Rango;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram;
import com.renaser.crm.renaser_crm.redes.infraestructura.ClienteGraphMeta;
import com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookMeta;
import com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramMeta;

import tools.jackson.databind.ObjectMapper;

/**
 * SC-006 (specs/008, T048): <b>las claves no se filtran</b>. Con los lectores reales ({@code renaser.redes.modo=meta})
 * contra un Meta simulado y dos claves inventadas, la del usuario del sistema y la de la página, se recorren todas las
 * rutas de {@code /api/admin/redes}, primero con Meta bien y después con cada clase de fallo (cifras caídas, Meta
 * caída, clave que no vale, error de Meta). En cada fallo, el Meta simulado <b>repite en su mensaje la clave con la que
 * se le llamó</b>, como el peor caso de un mensaje de error de Meta o de la red.
 *
 * <p>Ninguna de las dos claves puede aparecer en:
 * <ul>
 *   <li>el cuerpo ni las cabeceras de ninguna respuesta de la API, con éxito, con copia o con error;</li>
 *   <li>las copias guardadas en {@code redes_copia} y {@code redes_copia_detalle};</li>
 *   <li>la salida capturada (los registros);</li>
 *   <li>los mensajes (y las causas) de las excepciones de los lectores, ni lo que devuelven;</li>
 *   <li>la URL de ninguna petición a Meta, salvo la del usuario del sistema en {@code debug_token}, que Meta exige en
 *       {@code input_token} (research R3). Y todas las peticiones son GET (research R1).</li>
 * </ul>
 */
@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = {
        "renaser.redes.modo=meta",
        "renaser.redes.meta.token=" + ClavesNoSeFiltranIT.CLAVE})
class ClavesNoSeFiltranIT extends PruebaDeIntegracion {

    static final String CLAVE = "CLAVE-DE-PRUEBA-123";
    static final String CLAVE_PAGINA = "CLAVE-DE-PAGINA-456";

    private static final String API = "/api/admin/redes";
    private static final String GRAPH = "https://graph.prueba/v26.0";

    private static final String PAGINA = "900000000000123";
    private static final String IG = "17841400000000123";
    private static final String REEL = "18000000000000001";
    private static final String POST = "18000000000000002";
    private static final String OTRO_POST = "18000000000000003";

    /** Todas las rutas de redes, con «actualizar» para que cada vuelta pregunte de nuevo a Meta. */
    private static final List<String> RUTAS = List.of(
            "/estado",
            "/cuentas",
            "/cuentas/" + IG + "/resumen?dias=7",
            "/cuentas/" + IG + "/resumen?dias=30",
            "/cuentas/" + IG + "/publicaciones/" + REEL,
            "/cuentas/" + IG + "/publicaciones/" + POST,
            "/paginas",
            "/paginas/" + PAGINA + "/publicaciones",
            "/paginas/" + PAGINA + "/publicaciones/" + PAGINA + "_1",
            "/paginas/" + PAGINA + "/publicaciones/" + PAGINA + "_2",
            "/paginas/" + PAGINA + "/resumen?dias=7",
            "/paginas/" + PAGINA + "/resumen?dias=30");

    /** Claves de caché que no se leyeron con Meta bien: con cifras caídas, su copia es la parcial. */
    private static final List<String> SOLO_CON_FALLOS = List.of(
            "/cuentas/" + IG + "/resumen?dias=14",
            "/cuentas/" + IG + "/publicaciones/" + OTRO_POST,
            "/paginas/" + PAGINA + "/publicaciones/" + PAGINA + "_3",
            "/paginas/" + PAGINA + "/resumen?dias=14",
            // Y las de error del propio CRM: 400 y 404.
            "/cuentas/123/resumen?dias=7",
            "/paginas/abc/resumen?dias=7",
            "/paginas/" + PAGINA + "/publicaciones/999_1");

    @TestConfiguration
    static class ConMetaSimulado {

        @Bean
        MetaSimulado metaSimulado() {
            return new MetaSimulado();
        }

        /** El único cliente de Meta del módulo, apuntando al simulado. Sin esperas entre reintentos. */
        @Bean
        @Primary
        ClienteGraphMeta clienteGraphMetaSimulado(MetaSimulado simulado, RedesProperties propiedades, ObjectMapper json) {
            RestClient.Builder builder = RestClient.builder();
            MockRestServiceServer servidor = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true).build();
            servidor.expect(ExpectedCount.manyTimes(), pedido -> { }).andRespond(simulado::responder);
            return new ClienteGraphMeta(builder.build(), GRAPH, propiedades.meta().token(), json, Duration.ZERO);
        }
    }

    @Autowired
    private MetaSimulado meta;

    @Autowired
    private CacheRedes cache;

    @Autowired
    private LectorInstagram instagram;

    @Autowired
    private LectorFacebook facebook;

    @BeforeEach
    void empezarLimpio() {
        meta.comportamiento = Comportamiento.BIEN;
        meta.pedidos.clear();
        cache.olvidar();
    }

    @Test
    @DisplayName("con los lectores reales: ninguna clave en las respuestas, las copias, los registros ni las URL; todo GET")
    void todasLasRutas(CapturedOutput salida) throws Exception {
        assertThat(instagram).isInstanceOf(LectorInstagramMeta.class);
        assertThat(facebook).isInstanceOf(LectorFacebookMeta.class);

        List<Respuesta> respuestas = new ArrayList<>();
        for (String ruta : RUTAS) {
            Respuesta r = pedir(ruta);
            assertThat(r.estado()).as("con Meta bien, %s responde", ruta).isEqualTo(200);
            respuestas.add(r);
        }
        assertThat(respuestas.get(6).cuerpo()).as("las páginas se leyeron").contains("Página simulada");
        assertThat(respuestas.get(8).cuerpo()).as("la ficha de Facebook se leyó").contains("Una foto simulada");

        for (Comportamiento fallo : List.of(Comportamiento.CIFRAS_CAIDAS, Comportamiento.CAIDA,
                Comportamiento.CLAVE_INVALIDA, Comportamiento.ERROR_DE_META)) {
            meta.comportamiento = fallo;
            for (String ruta : RUTAS) respuestas.add(pedir(ruta));
            for (String ruta : SOLO_CON_FALLOS) respuestas.add(pedir(ruta));
        }

        // Los fallos se recorrieron de verdad: copias, 502, 503 y cifras caídas.
        assertThat(respuestas).extracting(Respuesta::estado).contains(200, 400, 404, 502, 503);
        assertThat(respuestas).anyMatch(r -> r.cuerpo().contains("\"copia\":true"));
        assertThat(respuestas).anyMatch(r -> r.cuerpo().contains("FALLO_META") && r.cuerpo().contains("***"));

        for (Respuesta r : respuestas) {
            assertThat(r.cuerpo() + r.cabeceras()).as("%s con %d", r.ruta(), r.estado())
                    .doesNotContain(CLAVE).doesNotContain(CLAVE_PAGINA);
        }

        List<String> copias = jdbc.sql("select clave || ' ' || datos from crm.redes_copia").query(String.class).list();
        List<String> detalle = jdbc.sql("select clave || ' ' || datos from crm.redes_copia_detalle").query(String.class).list();
        assertThat(copias).as("redes_copia").isNotEmpty()
                .allSatisfy(c -> assertThat(c).doesNotContain(CLAVE).doesNotContain(CLAVE_PAGINA));
        assertThat(detalle).as("redes_copia_detalle").hasSizeGreaterThanOrEqualTo(8)
                .anyMatch(c -> c.contains("FALLO_META"))
                .allSatisfy(c -> assertThat(c).doesNotContain(CLAVE).doesNotContain(CLAVE_PAGINA));

        comprobarPedidos();
        assertThat(salida.getAll()).as("los registros").contains("redes:")
                .doesNotContain(CLAVE).doesNotContain(CLAVE_PAGINA);
    }

    @Test
    @DisplayName("los lectores reales, con cada fallo: ni sus excepciones (con las causas) ni lo que devuelven llevan una clave")
    void excepcionesDeLosLectores(CapturedOutput salida) {
        Instant hasta = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Instant desde = hasta.minus(Duration.ofDays(7));
        Rango rango = new Rango(desde.minus(Duration.ofDays(7)), desde, hasta);
        Map<String, Supplier<Object>> lecturas = new LinkedHashMap<>();
        lecturas.put("cuentas", instagram::cuentas);
        lecturas.put("estadoClave", instagram::estadoClave);
        lecturas.put("perfil", () -> instagram.perfil(IG));
        lecturas.put("totales", () -> instagram.totales(IG, desde, hasta));
        lecturas.put("alcancePorFormato", () -> instagram.alcancePorFormato(IG, desde, hasta));
        lecturas.put("serieAlcance", () -> instagram.serieAlcance(IG, desde, hasta));
        lecturas.put("crecimientoSeguidores", () -> instagram.crecimientoSeguidores(IG, desde, hasta));
        lecturas.put("publicaciones", () -> instagram.publicaciones(IG));
        lecturas.put("conversaciones", () -> instagram.conversaciones(PAGINA, desde));
        lecturas.put("ficha de Instagram", () -> instagram.ficha(IG, REEL));
        lecturas.put("paginas", facebook::paginas);
        lecturas.put("publicaciones de la página", () -> facebook.publicaciones(PAGINA, true));
        lecturas.put("ficha de Facebook", () -> facebook.ficha(PAGINA, PAGINA + "_2", true));
        lecturas.put("resumen de la página", () -> facebook.datosPagina(PAGINA, rango, true, true));

        int excepciones = 0;
        for (Comportamiento comportamiento : Comportamiento.values()) {
            meta.comportamiento = comportamiento;
            for (var lectura : lecturas.entrySet()) {
                String visto;
                try {
                    visto = String.valueOf(lectura.getValue().get());
                } catch (RuntimeException e) {
                    excepciones++;
                    StringWriter traza = new StringWriter();
                    e.printStackTrace(new PrintWriter(traza));
                    visto = traza.toString();
                }
                assertThat(visto).as("%s con %s", lectura.getKey(), comportamiento)
                        .doesNotContain(CLAVE).doesNotContain(CLAVE_PAGINA);
            }
        }
        assertThat(excepciones).as("los fallos llegaron a los lectores").isGreaterThan(20);
        comprobarPedidos();
        assertThat(salida.getAll()).doesNotContain(CLAVE).doesNotContain(CLAVE_PAGINA);
    }

    // ------------------------------------------------------------------ ayudas

    private record Respuesta(String ruta, int estado, String cuerpo, String cabeceras) {
    }

    private Respuesta pedir(String ruta) throws Exception {
        String url = API + ruta + (ruta.contains("?") ? "&" : "?") + "actualizar=true";
        MockHttpServletResponse res = mvc.perform(get(url)).andReturn().getResponse();
        StringBuilder cabeceras = new StringBuilder();
        for (String nombre : res.getHeaderNames()) cabeceras.append(nombre).append('=').append(res.getHeaders(nombre));
        return new Respuesta(ruta, res.getStatus(), res.getContentAsString(), cabeceras.toString());
    }

    /** Todo GET; la clave de la página nunca en una URL; la del usuario del sistema solo en debug_token. */
    private void comprobarPedidos() {
        List<Pedido> pedidos = List.copyOf(meta.pedidos);
        assertThat(pedidos).isNotEmpty().allSatisfy(p -> assertThat(p.metodo()).isEqualTo(HttpMethod.GET));
        assertThat(pedidos).as("la clave de la página se usó, en la cabecera")
                .anyMatch(p -> p.autorizacion().equals("Bearer " + CLAVE_PAGINA));
        for (Pedido p : pedidos) {
            String url = p.uri().toString();
            assertThat(url).doesNotContain(CLAVE_PAGINA);
            if (!p.uri().getPath().endsWith("/debug_token")) assertThat(url).doesNotContain(CLAVE);
        }
    }

    // ------------------------------------------------------------------ el Meta simulado

    /** Cómo responde el Meta simulado. En los fallos, el mensaje repite la clave con la que se le llamó. */
    enum Comportamiento {
        /** Responde todo, como Meta (y además manda {@code access_token} en {@code me/accounts}, sin pedirlo). */
        BIEN,
        /** Los objetos sí, pero las estadísticas, los seguidores y las conversaciones dan un error 100. */
        CIFRAS_CAIDAS,
        /** Cada petición corta la conexión. */
        CAIDA,
        /** Un 190 en cada petición: la clave venció. */
        CLAVE_INVALIDA,
        /** Un 500 con un error de Meta en cada petición. */
        ERROR_DE_META
    }

    record Pedido(HttpMethod metodo, URI uri, String autorizacion) {
    }

    /** La Graph API, con lo justo para que los dos lectores reales lean una cuenta, una página y sus publicaciones. */
    static final class MetaSimulado {

        private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssZ")
                .withZone(ZoneOffset.UTC);

        volatile Comportamiento comportamiento = Comportamiento.BIEN;
        final List<Pedido> pedidos = new CopyOnWriteArrayList<>();

        ClientHttpResponse responder(ClientHttpRequest pedido) throws IOException {
            String autorizacion = String.valueOf(pedido.getHeaders().getFirst(HttpHeaders.AUTHORIZATION));
            pedidos.add(new Pedido(pedido.getMethod(), pedido.getURI(), autorizacion));
            String usada = autorizacion.replaceFirst("^Bearer ", "");
            String ruta = pedido.getURI().getPath().replaceFirst("^/v26\\.0/", "");
            Map<String, String> q = consulta(pedido.getURI());

            switch (comportamiento) {
                case CAIDA -> throw new IOException("Connection reset by peer on GET " + pedido.getURI()
                        + " with access_token=" + usada);
                case CLAVE_INVALIDA -> {
                    return error(HttpStatus.BAD_REQUEST, 190, null, "Error validating access token " + usada
                            + ": Session has expired.", pedido);
                }
                case ERROR_DE_META -> {
                    return error(HttpStatus.INTERNAL_SERVER_ERROR, 2, null, "An unexpected error has occurred with "
                            + usada + ". Please retry your request later.", pedido);
                }
                case CIFRAS_CAIDAS -> {
                    if (ruta.endsWith("/insights") || ruta.endsWith("/conversations")
                            || "followers_count".equals(q.get("fields"))) {
                        return error(HttpStatus.BAD_REQUEST, 100, null, "(#100) Invalid metric for token " + usada,
                                pedido);
                    }
                }
                case BIEN -> {
                    // sigue abajo
                }
            }
            return bien(ruta, q, usada, pedido);
        }

        private ClientHttpResponse bien(String ruta, Map<String, String> q, String usada, ClientHttpRequest pedido)
                throws IOException {
            if (ruta.equals("debug_token")) {
                return ok("""
                        {"data":{"is_valid":true,"expires_at":0,"type":"SYSTEM_USER","scopes":["pages_show_list",
                          "pages_read_engagement","read_insights","pages_read_user_content","instagram_basic",
                          "instagram_manage_insights","business_management"]}}""", pedido);
            }
            if (ruta.equals("me/accounts")) {
                return conClave(CLAVE, usada, pedido, () -> """
                        {"data":[{"id":"%s","name":"Página simulada","access_token":"%s","tasks":["ANALYZE","CREATE_CONTENT"],
                          "picture":{"data":{"url":"https://cdn.prueba/pagina.jpg"}},
                          "instagram_business_account":{"id":"%s","username":"cuenta.simulada","followers_count":2360}}]}
                        """.formatted(PAGINA, CLAVE_PAGINA, IG));
            }
            if (ruta.equals(PAGINA) && "access_token".equals(q.get("fields"))) {
                return conClave(CLAVE, usada, pedido,
                        () -> "{\"access_token\":\"" + CLAVE_PAGINA + "\",\"id\":\"" + PAGINA + "\"}");
            }
            if (ruta.startsWith(PAGINA)) {
                // Lo de la página solo responde con su clave, como en el sondeo (V6).
                return conClave(CLAVE_PAGINA, usada, pedido, () -> deLaPagina(ruta, q));
            }
            if (ruta.startsWith(IG) || ruta.startsWith("1800")) {
                return conClave(CLAVE, usada, pedido, () -> deInstagram(ruta, q));
            }
            return error(HttpStatus.BAD_REQUEST, 100, null, "Unknown path components: " + ruta, pedido);
        }

        private String deLaPagina(String ruta, Map<String, String> q) {
            if (ruta.equals(PAGINA)) return "{\"id\":\"" + PAGINA + "\",\"followers_count\":1860}";
            if (ruta.equals(PAGINA + "/posts")) {
                return """
                        {"data":[{"id":"%1$s_1","created_time":"%2$s","message":"Una foto simulada",
                          "permalink_url":"https://www.facebook.com/%1$s_1","status_type":"added_photos",
                          "attachments":{"data":[{"type":"photo"}]},"shares":{"count":2},
                          "comments":{"summary":{"total_count":3}},"reactions":{"summary":{"total_count":9}}},
                         {"id":"%1$s_2","created_time":"%2$s","message":"Un video simulado","status_type":"added_video",
                          "attachments":{"data":[{"type":"video_inline"}]},
                          "comments":{"summary":{"total_count":1}},"reactions":{"summary":{"total_count":4}}}]}
                        """.formatted(PAGINA, fecha(Instant.now().minus(Duration.ofDays(3))));
            }
            if (ruta.endsWith("/conversations")) return "{\"data\":[]}";
            if (ruta.endsWith("/insights")) return insights(q);
            String id = ruta;
            boolean video = id.endsWith("_2");
            return """
                    {"id":"%s","created_time":"%s","message":"%s","permalink_url":"https://www.facebook.com/%s",
                     "full_picture":"https://cdn.prueba/foto.jpg","status_type":"%s",
                     "attachments":{"data":[{"type":"%s","media_type":"%s",
                       "media":{"image":{"src":"https://cdn.prueba/foto.jpg"},"source":"https://cdn.prueba/video.mp4"}}]},
                     "comments":{"summary":{"total_count":3}},"reactions":{"summary":{"total_count":9}}}
                    """.formatted(id, fecha(Instant.now().minus(Duration.ofDays(3))),
                    video ? "Un video simulado" : "Una foto simulada", id, video ? "added_video" : "added_photos",
                    video ? "video_inline" : "photo", video ? "video" : "photo");
        }

        private String deInstagram(String ruta, Map<String, String> q) {
            if (ruta.endsWith("/insights")) return insights(q);
            if (ruta.equals(IG)) {
                return """
                        {"username":"cuenta.simulada","name":"Cuenta simulada","followers_count":2360,"media_count":12,
                         "profile_picture_url":"https://cdn.prueba/perfil.jpg"}""";
            }
            if (ruta.equals(IG + "/media")) {
                return """
                        {"data":[{"id":"%s","caption":"Un reel simulado","media_type":"VIDEO","media_product_type":"REELS",
                          "timestamp":"%s","permalink":"https://www.instagram.com/reel/r/","like_count":50,"comments_count":4},
                         {"id":"%s","caption":"Un post simulado","media_type":"IMAGE","media_product_type":"FEED",
                          "timestamp":"%s","permalink":"https://www.instagram.com/p/p/","like_count":15,"comments_count":2}]}
                        """.formatted(REEL, fecha(Instant.now().minus(Duration.ofDays(2))), POST,
                        fecha(Instant.now().minus(Duration.ofDays(5))));
            }
            boolean reel = ruta.equals(REEL);
            return """
                    {"id":"%s","caption":"Una publicación simulada","media_type":"%s","media_product_type":"%s",
                     "media_url":"https://cdn.prueba/m.jpg","thumbnail_url":"https://cdn.prueba/m.jpg",
                     "permalink":"https://www.instagram.com/p/%s/","timestamp":"%s","like_count":50,"comments_count":4,
                     "owner":{"id":"%s"}}
                    """.formatted(ruta, reel ? "VIDEO" : "IMAGE", reel ? "REELS" : "FEED", ruta,
                    fecha(Instant.now().minus(Duration.ofDays(2))), IG);
        }

        /** Cada métrica pedida, con dos días de valores y un total: la forma que leen los dos lectores. */
        private static String insights(Map<String, String> q) {
            String periodo = q.getOrDefault("period", "lifetime");
            boolean conDesglose = q.containsKey("breakdown");
            StringBuilder data = new StringBuilder();
            for (String metrica : q.getOrDefault("metric", "").split(",")) {
                String valor = conDesglose ? "{\"1\":30,\"0\":70}"
                        : metrica.contains("country") ? "{\"Peru (PE)\":120}"
                        : metrica.contains("reactions") || metrica.contains("_by_") ? "{\"like\":3}" : "5";
                if (!data.isEmpty()) data.append(',');
                data.append("""
                        {"name":"%s","period":"%s","values":[{"value":%s,"end_time":"%s"},{"value":%s,"end_time":"%s"}],
                         "total_value":{"value":5,"breakdowns":[{"results":[{"dimension_values":["BIO_LINK_CLICKED"],"value":2}]}]}}
                        """.formatted(metrica, periodo, valor, fecha(Instant.now().minus(Duration.ofDays(2))), valor,
                        fecha(Instant.now().minus(Duration.ofDays(1)))));
            }
            return "{\"data\":[" + data + "]}";
        }

        private ClientHttpResponse conClave(String esperada, String usada, ClientHttpRequest pedido,
                                            Supplier<String> cuerpo) throws IOException {
            if (!esperada.equals(usada)) {
                // Lo que da Meta cuando la llamada pide la clave de la página (190/2069032), repitiendo la usada.
                return error(HttpStatus.BAD_REQUEST, 190, 2069032, "(#190) This method must be called with a Page "
                        + "Access Token, not " + usada, pedido);
            }
            return ok(cuerpo.get(), pedido);
        }

        private static ClientHttpResponse ok(String cuerpo, ClientHttpRequest pedido) throws IOException {
            return MockRestResponseCreators.withSuccess(cuerpo, MediaType.APPLICATION_JSON).createResponse(pedido);
        }

        private static ClientHttpResponse error(HttpStatus estado, int codigo, Integer subcodigo, String mensaje,
                                                ClientHttpRequest pedido) throws IOException {
            String cuerpo = "{\"error\":{\"message\":\"" + mensaje + "\",\"type\":\"OAuthException\",\"code\":" + codigo
                    + (subcodigo == null ? "" : ",\"error_subcode\":" + subcodigo)
                    + ",\"error_user_msg\":\"" + mensaje + "\",\"fbtrace_id\":\"Aprueba\"}}";
            return MockRestResponseCreators.withStatus(estado).contentType(MediaType.APPLICATION_JSON).body(cuerpo)
                    .createResponse(pedido);
        }

        private static Map<String, String> consulta(URI uri) {
            Map<String, String> q = new LinkedHashMap<>();
            if (uri.getQuery() == null) return q;
            for (String par : uri.getQuery().split("&")) {
                int igual = par.indexOf('=');
                if (igual > 0) q.put(par.substring(0, igual), par.substring(igual + 1));
            }
            return q;
        }

        private static String fecha(Instant instante) {
            return FECHA.format(instante);
        }
    }
}
