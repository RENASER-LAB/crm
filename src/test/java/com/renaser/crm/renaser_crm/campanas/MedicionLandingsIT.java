package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.ResultActions;

import com.renaser.crm.renaser_crm.campanas.medicion.LecturasMeta;
import com.renaser.crm.renaser_crm.campanas.medicion.TareaLecturaMeta;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;

/**
 * Etapas y Pixel de Meta en landings publicadas fuera del CRM (specs/025), contra la API y con una Graph API simulada
 * que devuelve conteos por hora y los errores 190 y 10.
 */
class MedicionLandingsIT extends PruebaDeCampanas {

    static final String TOKEN = "token-meta-de-prueba-que-nunca-sale";
    static final String ALTO = "778440021931735";
    static final String ALQUIMIA = "1556298582507183";
    private static final String V16 = "Riqueza — Miércoles 16";
    private static final DateTimeFormatter FECHA_META = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssZ")
            .withZone(ZoneOffset.UTC);

    /** Lo que la Graph API simulada sabe de cada Pixel. */
    record PixelSimulado(String nombre, Integer error, Map<Instant, Map<String, Long>> conteos) {
    }

    static final Map<String, PixelSimulado> PIXELES = new ConcurrentHashMap<>();
    static final Map<String, AtomicInteger> LECTURAS = new ConcurrentHashMap<>();
    static final HttpServer GRAPH = iniciar();

    @Autowired
    LecturasMeta lecturas;

    @Autowired
    TareaLecturaMeta tarea;

    static HttpServer iniciar() {
        try {
            HttpServer s = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            s.createContext("/", e -> {
                String ruta = e.getRequestURI().getPath();
                int estado = 200;
                String cuerpo;
                if (!("Bearer " + TOKEN).equals(e.getRequestHeaders().getFirst("Authorization"))) {
                    estado = 401;
                    cuerpo = error(190);
                } else if (ruta.equals("/v26.0/me/adaccounts")) {
                    cuerpo = "{\"data\":[{\"id\":\"act_1486541799973971\",\"name\":\"Renaser\"}]}";
                } else if (ruta.equals("/v26.0/act_1486541799973971/adspixels")) {
                    StringBuilder b = new StringBuilder("{\"data\":[");
                    PIXELES.forEach((id, p) -> {
                        if (p.error() == null || p.error() != 10) {
                            b.append(b.length() > 10 ? "," : "").append("{\"id\":\"").append(id).append("\",\"name\":\"")
                                    .append(p.nombre()).append("\"}");
                        }
                    });
                    cuerpo = b.append("]}").toString();
                } else if (ruta.endsWith("/stats")) {
                    String pixel = ruta.split("/")[2];
                    LECTURAS.computeIfAbsent(pixel, x -> new AtomicInteger()).incrementAndGet();
                    PixelSimulado p = PIXELES.get(pixel);
                    if (p == null || p.error() != null) {
                        int codigo = p == null ? 10 : p.error();
                        estado = codigo == 190 ? 401 : codigo == 10 ? 403 : 500;
                        cuerpo = error(codigo);
                    } else {
                        StringBuilder b = new StringBuilder("{\"data\":[");
                        List<String> bloques = new ArrayList<>();
                        p.conteos().forEach((hora, eventos) -> {
                            StringBuilder x = new StringBuilder("{\"aggregation\":\"event\",\"start_time\":\"")
                                    .append(FECHA_META.format(hora)).append("\",\"data\":[");
                            List<String> ev = new ArrayList<>();
                            eventos.forEach((n, c) -> ev.add("{\"value\":\"" + n + "\",\"count\":" + c + "}"));
                            bloques.add(x.append(String.join(",", ev)).append("]}").toString());
                        });
                        cuerpo = b.append(String.join(",", bloques)).append("]}").toString();
                    }
                } else {
                    estado = 404;
                    cuerpo = error(100);
                }
                byte[] bytes = cuerpo.getBytes(StandardCharsets.UTF_8);
                e.getResponseHeaders().add("Content-Type", "application/json");
                e.sendResponseHeaders(estado, bytes.length);
                e.getResponseBody().write(bytes);
                e.close();
            });
            s.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
            s.start();
            return s;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static String error(int codigo) {
        return "{\"error\":{\"message\":\"respuesta cruda de Meta " + codigo + "\",\"type\":\"OAuthException\",\"code\":"
                + codigo + ",\"fbtrace_id\":\"crudo\"}}";
    }

    @DynamicPropertySource
    static void graph(DynamicPropertyRegistry r) {
        r.add("renaser.meta-anuncios.base-url", () -> "http://127.0.0.1:" + GRAPH.getAddress().getPort());
        r.add("renaser.meta-anuncios.token", () -> TOKEN);
        r.add("renaser.meta-anuncios.graph-version", () -> "v26.0");
    }

    @BeforeEach
    void simulacion() {
        PIXELES.clear();
        LECTURAS.clear();
        PIXELES.put(ALTO, new PixelSimulado("Pixel de Alto Rendimiento", null, new ConcurrentHashMap<>()));
        PIXELES.put(ALQUIMIA, new PixelSimulado("Pixel de Alquimia y Experience", null, new ConcurrentHashMap<>()));
        lecturas.olvidarLista();
        jdbc.sql("delete from crm.shedlock").update();
    }

    // ------------------------------------------------------------------ landings de prueba

    static String pagina(boolean conPixel, boolean conPago) {
        String pixel = conPixel ? "<script>!function(f,b,e,v,n,t,s){}(window,document,'script',"
                + "'https://connect.facebook.net/en_US/fbevents.js');fbq('init', '" + ALTO + "');fbq('track', 'PageView');"
                + "</script>" : "";
        return "<!doctype html><html><head><meta name=\"viewport\" content=\"width=device-width\">" + pixel + "</head><body>"
                + "<section id=\"inicio\"><h1>RENASER WEEK · Miércoles 16</h1><a href=\"#registro\">Reservar</a></section>"
                + "<section id=\"ponentes\"><h2>Ponentes</h2><p>Kelin</p></section>"
                + (conPago ? "<a href=\"https://pay.hotmart.com/X1\">Pagar</a>" : "")
                + "<section id=\"registro\"><form><input id=\"fullname\"><input id=\"email\"><input id=\"phone\">"
                + "<select id=\"session\"><option>Selecciona una fecha</option><option>" + V16 + "</option></select>"
                + "<button>Enviar</button></form></section>"
                + "<a href=\"https://wa.me/51999000111\">Escríbenos</a></body></html>";
    }

    private UUID campana;

    private UUID varianteCon(String html) throws Exception {
        if (campana == null) {
            crearSemana("renaser-week");
            campana = crearCampana(semana.getId(), "Riqueza · Mié 16", dia(16).getId());
        }
        UUID variante = crearVariante(campana, "Landing " + UUID.randomUUID().toString().substring(0, 6));
        subir(variante, "landing.html", html).andExpect(status().isCreated());
        return variante;
    }

    private void aprobar(UUID variante) throws Exception {
        putJson("/api/admin/variantes/" + variante + "/mapeo", "{\"opciones\":[{\"etiqueta\":\"" + V16
                + "\",\"diaEventoId\":\"" + dia(16).getId() + "\"}]}").andExpect(status().isOk());
        postJson("/api/admin/variantes/" + variante + "/aprobar", "{\"confirmoRevisionManual\":true}")
                .andExpect(status().isOk());
    }

    private ResultActions medir(UUID variante, String pixel, String prefijo, String... etapas) throws Exception {
        StringBuilder lista = new StringBuilder();
        for (int i = 0; i < etapas.length; i += 2) {
            lista.append(i == 0 ? "" : ",").append("{\"nombre\":\"").append(etapas[i]).append("\",\"disparador\":\"")
                    .append(etapas[i + 1]).append("\"}");
        }
        return putJson("/api/admin/variantes/" + variante + "/medicion", "{\"pixelId\":"
                + (pixel == null ? "null" : "\"" + pixel + "\"") + ",\"prefijo\":\"" + prefijo + "\",\"etapas\":["
                + lista + "]}");
    }

    private String texto(ResultActions r) throws Exception {
        return r.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private ResultActions etapa(String codigo, int v, String visita, String evento, String disparador, String pagina)
            throws Exception {
        String cuerpo = "{\"v\":" + v + ",\"visita\":\"" + visita + "\",\"evento\":\"" + evento + "\",\"nombre\":\"x\","
                + "\"orden\":1,\"disparador\":\"" + disparador + "\",\"utm\":{\"source\":\"facebook\"}"
                + (pagina == null ? "" : ",\"pagina\":" + pagina) + "}";
        return mvc.perform(post("/l/" + codigo + "/etapas").contentType("text/plain;charset=UTF-8").content(cuerpo));
    }

    private byte[] descargar(UUID variante) throws Exception {
        return mvc.perform(get("/api/admin/variantes/" + variante + "/html-final")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
    }

    // ------------------------------------------------------------------ landing subida

    @Test
    @DisplayName("AC-01/05/10: el Pixel del HTML se detecta y queda fijo; la página final lleva un solo guion y las marcas")
    void conPixelSeDetectaSeConfiguraYSeDescarga() throws Exception {
        UUID variante = varianteCon(pagina(true, false));
        JsonNode m = leer("/api/admin/variantes/" + variante).get("medicion");
        assertThat(m.get("tipo").asString()).isEqualTo("SUBIDA");
        assertThat(m.get("configurada").asBoolean()).isFalse();
        assertThat(m.get("pixelDelHtml").asBoolean()).isTrue();
        assertThat(m.get("pixelId").asString()).isEqualTo(ALTO);
        assertThat(m.get("eventosEstandar").toString()).contains("PageView");
        assertThat(m.get("prefijo").asString()).isEqualTo("Evento_Week");
        assertThat(m.get("etapas").findValues("disparador")).extracting(JsonNode::asString)
                .containsExactly("entro", "seccion:ponentes", "formulario", "registro");

        // El nombre sale de Meta si el CRM lo ve.
        mvc.perform(get("/api/admin/meta/pixeles")).andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("OK"))
                .andExpect(jsonPath("$.pixeles[?(@.id=='" + ALTO + "')].nombre").value("Pixel de Alto Rendimiento"));
        assertThat(leer("/api/admin/variantes/" + variante).get("medicion").get("pixelNombre").asString())
                .isEqualTo("Pixel de Alto Rendimiento");

        // Con Pixel en el HTML, el que se pida se ignora: queda el del diseño.
        JsonNode guardada = json(medir(variante, ALQUIMIA, "Week_Prueba", "Entró", "entro", "Bajó a la mitad", "bajo:50",
                "Tocó WhatsApp", "clic:whatsapp", "Se registró", "registro").andExpect(status().isOk())).get("medicion");
        assertThat(guardada.get("configurada").asBoolean()).isTrue();
        assertThat(guardada.get("pixelId").asString()).isEqualTo(ALTO);
        assertThat(guardada.get("etapas").findValues("evento")).extracting(JsonNode::asString).containsExactly(
                "Etapa_Week_Prueba_Entro", "Etapa_Week_Prueba_Bajo_A_La_Mitad", "Etapa_Week_Prueba_Toco_WhatsApp",
                "Etapa_Week_Prueba_Se_Registro");

        aprobar(variante);
        byte[] a = descargar(variante);
        byte[] b = descargar(variante);
        assertThat(a).isEqualTo(b);
        String html = new String(a, StandardCharsets.UTF_8);
        String codigo = leer("/api/admin/variantes/" + variante).get("codigo").asString();
        assertThat(html.split("medicion\\.js", -1)).hasSize(2);
        assertThat(html).contains("<script src=\"https://crm.prueba/l/" + codigo + "/medicion.js?v=1\" async></script>",
                "data-seccion=\"inicio\"", "data-seccion=\"ponentes\"", "data-rn-clic=\"whatsapp\"",
                "data-rn-clic=\"registro\"").doesNotContain("Etapa_", TOKEN);

        String js = texto(mvc.perform(get("/l/" + codigo + "/medicion.js").param("v", "1"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "public, max-age=60"))
                .andExpect(header().string("Content-Type", org.hamcrest.Matchers.startsWith("text/javascript"))));
        assertThat(js).contains("\"pixel\":\"" + ALTO + "\"", "\"agregar\":false", "Etapa_Week_Prueba_Bajo_A_La_Mitad",
                "\"d\":\"clic:whatsapp\"").doesNotContain(TOKEN);

        // AC-10: cambiar el nombre de una etapa se aplica en la próxima visita, sin cambiar la página descargada.
        medir(variante, null, "Week_Prueba", "Entró", "entro", "Llegó a la mitad", "bajo:50", "Tocó WhatsApp",
                "clic:whatsapp", "Se registró", "registro").andExpect(status().isOk());
        assertThat(texto(mvc.perform(get("/l/" + codigo + "/medicion.js").param("v", "1"))))
                .contains("Etapa_Week_Prueba_Llego_A_La_Mitad").doesNotContain("Bajo_A_La_Mitad");
        assertThat(descargar(variante)).isEqualTo(a);
    }

    @Test
    @DisplayName("La página final lleva la medición aunque no se haya guardado: elegir el Pixel después no pide volver a copiarla")
    void laPaginaFinalLlevaLaMedicionAunqueNoEsteGuardada() throws Exception {
        UUID variante = varianteCon(pagina(false, false));
        String codigo = leer("/api/admin/variantes/" + variante).get("codigo").asString();
        assertThat(leer("/api/admin/variantes/" + variante).get("medicion").get("configurada").asBoolean()).isFalse();

        // La vista previa ya muestra las marcas, con el guion en modo que no mide.
        String previa = texto(mvc.perform(get("/api/admin/variantes/" + variante + "/versiones/1/vista-previa"))
                .andExpect(status().isOk()));
        assertThat(previa).contains("/l/" + codigo + "/medicion.js?v=1&amp;rn_vista=1", "data-seccion=\"inicio\"");

        aprobar(variante);
        byte[] antes = descargar(variante);
        String html = new String(antes, StandardCharsets.UTF_8);
        assertThat(html.split("medicion\\.js", -1)).hasSize(2);
        assertThat(html).contains("<script src=\"https://crm.prueba/l/" + codigo + "/medicion.js?v=1\" async></script>",
                "data-seccion=\"inicio\"", "data-rn-clic=\"whatsapp\"");

        // Sin medición guardada, el guion responde 200 y no hace nada.
        String vacio = texto(mvc.perform(get("/l/" + codigo + "/medicion.js").param("v", "1"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", org.hamcrest.Matchers.startsWith("text/javascript"))));
        assertThat(vacio).isEqualTo(com.renaser.crm.renaser_crm.campanas.medicion.GuionMedicion.VACIO);

        // Se elige el Pixel y las etapas después de copiar la página: la misma página ya mide.
        medir(variante, ALQUIMIA, "Despues", "Entró", "entro", "Tocó WhatsApp", "clic:whatsapp").andExpect(status().isOk());
        assertThat(texto(mvc.perform(get("/l/" + codigo + "/medicion.js").param("v", "1"))))
                .contains("\"pixel\":\"" + ALQUIMIA + "\"", "Etapa_Despues_Entro");
        assertThat(descargar(variante)).isEqualTo(antes);
    }

    @Test
    @DisplayName("AC-02/03/04/12: sin Pixel se elige uno; los momentos que la página no cumple y los nombres largos no se guardan")
    void sinPixelSeEligeYSeValida() throws Exception {
        UUID variante = varianteCon(pagina(false, false));
        JsonNode m = leer("/api/admin/variantes/" + variante).get("medicion");
        assertThat(m.get("pixelDelHtml").asBoolean()).isFalse();
        assertThat(nulo(m, "pixelId")).isTrue();
        JsonNode disparadores = m.get("disparadores");
        assertThat(disponible(disparadores, "seccion:inicio")).isTrue();
        assertThat(disponible(disparadores, "clic:whatsapp")).isTrue();
        assertThat(disponible(disparadores, "clic:pago")).isFalse();
        assertThat(texto(mvc.perform(get("/api/admin/meta/pixeles")))).contains(ALTO, ALQUIMIA, "Pixel de Alquimia y Experience");

        medir(variante, "12ab", "Prueba", "Entró", "entro", "Vio planes", "seccion:planes", "Tocó pagar", "clic:pago")
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.campos['pixelId']").value("Escribe el número del Pixel: de 10 a 20 dígitos, sin letras."))
                .andExpect(jsonPath("$.campos['etapas.1.disparador']").value("Esta página no tiene esa sección: elige otro momento."))
                .andExpect(jsonPath("$.campos['etapas.2.disparador']")
                        .value("Esta página no tiene enlace de pago: elige otro momento."));
        medir(variante, ALQUIMIA, "Prueba", "A", "entro", "B", "bajo:25", "C", "bajo:50", "D", "bajo:75", "E", "bajo:100",
                "F", "formulario", "G", "registro", "H", "clic:whatsapp")
                .andExpect(status().is(422)).andExpect(jsonPath("$.campos['etapas']").value("Puedes medir hasta 7 etapas."));
        medir(variante, ALQUIMIA, "Un_Prefijo_Bastante_Largo", "Llegó hasta el final de toda la página", "bajo:100")
                .andExpect(status().is(422)).andExpect(jsonPath("$.campos['etapas.0.nombre']")
                        .value("El nombre en Meta pasa de 50 letras: acórtalo o usa un prefijo más corto."));
        medir(variante, ALQUIMIA, "Prueba", "Entró", "entro", "Entro", "bajo:25").andExpect(status().is(422))
                .andExpect(jsonPath("$.campos['etapas.1.nombre']").value("Ya hay una etapa con este nombre."));
        medir(variante, ALQUIMIA, "con tilde", "Entró", "entro").andExpect(status().is(422))
                .andExpect(jsonPath("$.campos['prefijo']").exists());
        assertThat(jdbc.sql("select count(*) from crm.campana_medicion").query(Long.class).single()).isZero();

        medir(variante, ALQUIMIA, "Prueba", "Entró", "entro", "Tocó WhatsApp", "clic:whatsapp").andExpect(status().isOk());
        // El prefijo es único entre las landings que usan el mismo Pixel.
        UUID otra = varianteCon(pagina(false, false));
        medir(otra, ALQUIMIA, "prueba", "Entró", "entro").andExpect(status().is(422))
                .andExpect(jsonPath("$.campos['prefijo']").value("Otra landing ya usa el prefijo «prueba» con este Pixel: elige otro."));
        medir(otra, ALTO, "Prueba", "Entró", "entro").andExpect(status().isOk());

        String codigo = leer("/api/admin/variantes/" + variante).get("codigo").asString();
        assertThat(texto(mvc.perform(get("/l/" + codigo + "/medicion.js").param("v", "1"))))
                .contains("\"pixel\":\"" + ALQUIMIA + "\"", "\"agregar\":true");
        // Una versión que no existe, sin número o una landing que no existe: un guion que no hace nada.
        assertThat(texto(mvc.perform(get("/l/" + codigo + "/medicion.js").param("v", "9")))).doesNotContain("Etapa_");
        assertThat(texto(mvc.perform(get("/l/" + codigo + "/medicion.js")))).doesNotContain("Etapa_");
        assertThat(texto(mvc.perform(get("/l/zzzzzzzz/medicion.js").param("v", "1")).andExpect(status().isOk())))
                .doesNotContain("Etapa_");
    }

    /** La API no escribe los campos nulos (spring.jackson non_null). */
    private static boolean nulo(JsonNode nodo, String campo) {
        return !nodo.has(campo) || nodo.get(campo).isNull();
    }

    private static boolean disponible(JsonNode disparadores, String valor) {
        for (JsonNode d : disparadores) {
            if (d.get("valor").asString().equals(valor)) {
                return d.get("disponible").asBoolean();
            }
        }
        throw new AssertionError("No está el disparador " + valor);
    }

    @Test
    @DisplayName("AC-06/11/12: las etapas configuradas se guardan una vez por visita y «entró» dice dónde está publicada")
    void etapasDeUnaSubidaYDondeEstaPublicada() throws Exception {
        UUID variante = varianteCon(pagina(false, false));
        medir(variante, ALTO, "Riqueza", "Entró", "entro", "Vio ponentes", "seccion:ponentes", "Bajó a la mitad", "bajo:50",
                "Tocó WhatsApp", "clic:whatsapp").andExpect(status().isOk());
        String codigo = leer("/api/admin/variantes/" + variante).get("codigo").asString();
        String visita = UUID.randomUUID().toString();

        etapa(codigo, 1, visita, "Etapa_Riqueza_Entro", "entro", "{\"dominio\":\"renaser.systeme.io\","
                + "\"ruta\":\"/mujeres-que-crean-imperios?fbclid=abc\",\"pixeles\":[\"" + ALQUIMIA + "\",\"no-es\"]}")
                .andExpect(status().isNoContent());
        etapa(codigo, 1, visita, "Etapa_Riqueza_Bajo_A_La_Mitad", "bajo:50", null).andExpect(status().isNoContent());
        etapa(codigo, 1, visita, "Etapa_Riqueza_Toco_WhatsApp", "clic:whatsapp", null).andExpect(status().isNoContent());
        etapa(codigo, 1, visita, "Etapa_Riqueza_Toco_WhatsApp", "clic:whatsapp", null).andExpect(status().isNoContent());
        // Lo que no está configurado no se guarda (400); una versión que no existe, 404.
        etapa(codigo, 1, visita, "Etapa_Riqueza_Toco_Pagar", "clic:pago", null).andExpect(status().isBadRequest());
        etapa(codigo, 9, visita, "Etapa_Riqueza_Entro", "entro", null).andExpect(status().isNotFound());
        assertThat(jdbc.sql("select count(*) from crm.campana_etapa where variante_id = :v").param("v", variante)
                .query(Long.class).single()).isEqualTo(3);
        assertThat(jdbc.sql("select nombre from crm.campana_etapa where evento = 'Etapa_Riqueza_Bajo_A_La_Mitad'")
                .query(String.class).single()).isEqualTo("Bajó a la mitad");

        JsonNode publicada = leer("/api/admin/variantes/" + variante).get("medicion").get("publicada");
        assertThat(publicada.get("dominio").asString()).isEqualTo("renaser.systeme.io");
        assertThat(publicada.get("ruta").asString()).isEqualTo("/mujeres-que-crean-imperios");
        assertThat(publicada.get("pixeles").toString()).isEqualTo("[\"" + ALQUIMIA + "\"]");
        assertThat(nulo(publicada, "ultimaVisita")).isFalse();

        JsonNode r = leer("/api/admin/campanas/" + campana + "/recorrido");
        assertThat(r.get("visitas").asLong()).isEqualTo(1);
        // Cada etapa configurada, en su orden, también la que nadie alcanzó todavía (QA F-01): 0 en el CRM y sin
        // cifra de Meta (no se leyó).
        assertThat(r.get("etapas").findValues("evento")).extracting(JsonNode::asString).containsExactly(
                "Etapa_Riqueza_Entro", "Etapa_Riqueza_Vio_Ponentes", "Etapa_Riqueza_Bajo_A_La_Mitad",
                "Etapa_Riqueza_Toco_WhatsApp");
        for (JsonNode tramo : List.of(r, r.get("porVariante").get(0), r.get("porVariante").get(0).get("porVersion").get(0))) {
            JsonNode ponentes = etapaDe(tramo, "Etapa_Riqueza_Vio_Ponentes");
            assertThat(ponentes.get("nombre").asString()).isEqualTo("Vio ponentes");
            assertThat(ponentes.get("orden").asInt()).isEqualTo(2);
            assertThat(ponentes.get("personas").asLong()).isZero();
            assertThat(nulo(ponentes, "meta")).isTrue();
        }

        // Archivada: el guion queda vacío y las etapas se rechazan con 404.
        mvc.perform(post("/api/admin/variantes/" + variante + "/archivar")).andExpect(status().isOk());
        assertThat(texto(mvc.perform(get("/l/" + codigo + "/medicion.js").param("v", "1")))).doesNotContain("Etapa_");
        etapa(codigo, 1, UUID.randomUUID().toString(), "Etapa_Riqueza_Entro", "entro", null).andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------------ Meta

    @Test
    @DisplayName("AC-13/14/15/16/17: cada 30 min se leen los conteos por hora; «Actualizar ahora» lee una vez; los errores en llano")
    void loQueRegistroMeta() throws Exception {
        assertThat(TareaLecturaMeta.class.getMethod("leer").getAnnotation(Scheduled.class).cron())
                .isEqualTo("${renaser.meta-anuncios.lectura-cron:0 */30 * * * *}");
        UUID variante = varianteCon(pagina(false, false));
        medir(variante, ALTO, "Riqueza", "Entró", "entro", "Bajó a la mitad", "bajo:50").andExpect(status().isOk());
        String codigo = leer("/api/admin/variantes/" + variante).get("codigo").asString();
        for (int i = 0; i < 3; i++) {
            String visita = UUID.randomUUID().toString();
            etapa(codigo, 1, visita, "Etapa_Riqueza_Entro", "entro", null).andExpect(status().isNoContent());
            if (i < 2) {
                etapa(codigo, 1, visita, "Etapa_Riqueza_Bajo_A_La_Mitad", "bajo:50", null).andExpect(status().isNoContent());
            }
        }
        Instant hora = Instant.now().truncatedTo(ChronoUnit.HOURS);
        PIXELES.get(ALTO).conteos().put(hora.minus(2, ChronoUnit.HOURS),
                Map.of("Etapa_Riqueza_Entro", 1L, "PageView", 9L, "Otro_Evento", 4L));
        PIXELES.get(ALTO).conteos().put(hora.minus(1, ChronoUnit.HOURS), Map.of("Etapa_Riqueza_Entro", 1L));

        // El trabajo programado (con ShedLock) lee los Pixel de las landings con medición.
        tarea.leer();
        assertThat(LECTURAS.get(ALTO).get()).isEqualTo(1);
        assertThat(jdbc.sql("select count(*) from crm.meta_pixel_conteo where pixel_id = :p").param("p", ALTO)
                .query(Long.class).single()).isEqualTo(3);

        // Meta corrige una hora reciente: se actualiza, no se duplica.
        PIXELES.get(ALTO).conteos().put(hora.minus(1, ChronoUnit.HOURS), Map.of("Etapa_Riqueza_Entro", 2L));
        lecturas.leerTodos();
        assertThat(jdbc.sql("select count(*) from crm.meta_pixel_conteo where pixel_id = :p").param("p", ALTO)
                .query(Long.class).single()).isEqualTo(3);
        assertThat(jdbc.sql("select sum(conteo) from crm.meta_pixel_conteo where evento = 'Etapa_Riqueza_Entro'")
                .query(Long.class).single()).isEqualTo(3);

        JsonNode r = leer("/api/admin/campanas/" + campana + "/recorrido");
        assertThat(r.get("meta").get("estado").asString()).isEqualTo("OK");
        assertThat(nulo(r.get("meta"), "pixelNombre")).isTrue();
        assertThat(nulo(r.get("meta"), "actualizadoEn")).isFalse();
        assertThat(nulo(r.get("meta"), "desde")).isFalse();
        assertThat(r.get("meta").get("cadaMinutos").asInt()).isEqualTo(30);
        assertThat(r.get("etapas").get(0).get("personas").asLong()).isEqualTo(3);
        assertThat(r.get("etapas").get(0).get("meta").asLong()).isEqualTo(3);
        // Meta no informó «Bajó a la mitad»: null, no cero.
        assertThat(nulo(r.get("etapas").get(1), "meta")).isTrue();
        assertThat(r.get("porVariante").get(0).get("meta").get("estado").asString()).isEqualTo("OK");

        // «Actualizar ahora»: lee en ese momento; un segundo clic antes de 60 s no hace otra lectura.
        jdbc.sql("update crm.meta_pixel_lectura set ultima_lectura = :t").param("t", java.sql.Timestamp.from(
                Instant.now().minus(2, ChronoUnit.MINUTES))).update();
        int antes = LECTURAS.get(ALTO).get();
        mvc.perform(post("/api/admin/campanas/" + campana + "/meta/actualizar")).andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.estado").value("OK"));
        mvc.perform(post("/api/admin/campanas/" + campana + "/meta/actualizar")).andExpect(status().isOk());
        assertThat(LECTURAS.get(ALTO).get()).isEqualTo(antes + 1);

        // Sin acceso al Pixel (10), sin token (190) o Meta caído: los últimos datos con su hora y el motivo.
        for (Object[] caso : new Object[][] {{10, "SIN_ACCESO"}, {190, "SIN_TOKEN"}, {500, "NO_RESPONDE"}}) {
            PixelSimulado p = PIXELES.get(ALTO);
            PIXELES.put(ALTO, new PixelSimulado(p.nombre(), (Integer) caso[0], p.conteos()));
            jdbc.sql("update crm.meta_pixel_lectura set ultima_lectura = :t").param("t", java.sql.Timestamp.from(
                    Instant.now().minus(2, ChronoUnit.MINUTES))).update();
            String crudo = texto(mvc.perform(post("/api/admin/campanas/" + campana + "/meta/actualizar"))
                    .andExpect(status().isOk()));
            JsonNode con = JSON.readTree(crudo);
            assertThat(con.get("meta").get("estado").asString()).isEqualTo(caso[1]);
            assertThat(nulo(con.get("meta"), "actualizadoEn")).isFalse();
            assertThat(con.get("etapas").get(0).get("meta").asLong()).isEqualTo(3);
            assertThat(crudo).doesNotContain(TOKEN, "respuesta cruda", "fbtrace", "OAuthException");
        }
        // El token no sale en ninguna respuesta: ni en la landing, ni en el guion, ni en la lista de Pixel.
        assertThat(texto(mvc.perform(get("/api/admin/variantes/" + variante)))).doesNotContain(TOKEN);
        assertThat(texto(mvc.perform(get("/api/admin/meta/pixeles")))).doesNotContain(TOKEN);
        assertThat(texto(mvc.perform(get("/l/" + codigo + "/medicion.js").param("v", "1")))).doesNotContain(TOKEN);
    }

    @Test
    @DisplayName("AC-14 (QA F-03/F-04): el total junta por nombre las etapas de las landings con algo que mostrar")
    void totalDeLaCampanaPorNombre() throws Exception {
        UUID uno = varianteCon(pagina(false, false));
        medir(uno, null, "Uno", "Entró", "entro", "Bajó a la mitad", "bajo:50").andExpect(status().isOk());
        UUID dos = varianteCon(pagina(false, false));
        medir(dos, ALQUIMIA, "Dos", "Entró", "entro", "Bajó a la mitad", "bajo:50").andExpect(status().isOk());
        String codigo = leer("/api/admin/variantes/" + uno).get("codigo").asString();
        List<String> visitas = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            String visita = UUID.randomUUID().toString();
            visitas.add(visita);
            etapa(codigo, 1, visita, "Etapa_Uno_Entro", "entro", null).andExpect(status().isNoContent());
            if (i < 2) {
                etapa(codigo, 1, visita, "Etapa_Uno_Bajo_A_La_Mitad", "bajo:50", null).andExpect(status().isNoContent());
            }
        }

        // La segunda landing no tiene visitas ni datos de Meta: no suma filas con 0 al total; la suya sigue igual.
        JsonNode r = leer("/api/admin/campanas/" + campana + "/recorrido");
        assertThat(r.get("etapas").findValues("nombre")).extracting(JsonNode::asString)
                .containsExactly("Entró", "Bajó a la mitad");
        assertThat(r.get("etapas").findValues("personas")).extracting(JsonNode::asLong).containsExactly(4L, 2L);
        assertThat(r.get("etapas").get(0).has("eventos")).isFalse();
        assertThat(r.get("etapas").get(0).has("sinVisitas")).isFalse();
        assertThat(r.get("porVariante").get(1).get("etapas").findValues("evento")).extracting(JsonNode::asString)
                .containsExactly("Etapa_Dos_Entro", "Etapa_Dos_Bajo_A_La_Mitad");

        // Meta registró la segunda (al CRM no llegó nada): se suma a las filas del mismo nombre, sin duplicarlas.
        PIXELES.get(ALQUIMIA).conteos().put(Instant.now().truncatedTo(ChronoUnit.HOURS).minus(1, ChronoUnit.HOURS),
                Map.of("Etapa_Dos_Entro", 3L));
        r = json(mvc.perform(post("/api/admin/campanas/" + campana + "/meta/actualizar")).andExpect(status().isOk()));
        JsonNode entro = r.get("etapas").get(0);
        assertThat(r.get("etapas").size()).isEqualTo(2);
        assertThat(entro.get("nombre").asString()).isEqualTo("Entró");
        assertThat(entro.get("personas").asLong()).isEqualTo(4);
        assertThat(entro.get("meta").asLong()).isEqualTo(3);
        assertThat(entro.get("eventos").toString()).isEqualTo("[\"Etapa_Uno_Entro\",\"Etapa_Dos_Entro\"]");
        assertThat(r.get("etapas").get(1).get("personas").asLong()).isEqualTo(2);
        assertThat(nulo(r.get("etapas").get(1), "meta")).isTrue();
        assertThat(entro.has("sinVisitas")).isFalse();
        // QA F-06: Meta se compara solo con las visitas de la que tiene Pixel (ninguna), no con las 4 de la otra.
        assertThat(entro.get("personasComparables").asLong()).isZero();
        assertThat(r.get("etapas").get(1).get("personasComparables").asLong()).isZero();
        // QA F-05: las dos filas son de la misma landing con visitas: «Bajó a la mitad» se compara con «Entró».
        assertThat(r.get("etapas").get(1).has("sinCaida")).isFalse();
        assertThat(r.get("porVariante").get(1).get("visitas").asLong()).isZero();
        assertThat(etapaDe(r.get("porVariante").get(1), "Etapa_Dos_Entro").get("meta").asLong()).isEqualTo(3);

        // Visitas que ya entraron a la primera siguen en otra versión de ella y en la segunda landing: en el total de
        // la campaña cada una es una persona (visitas distintas), no una por landing ni por versión; en cada landing y
        // en cada versión cuenta donde llegó. La misma etapa de la misma visita y landing se guarda una vez (V36).
        subir(uno, "v2.html", pagina(false, false).replace("</body>", "<!-- v2 --></body>")).andExpect(status().isCreated());
        etapa(codigo, 2, visitas.get(0), "Etapa_Uno_Entro", "entro", null).andExpect(status().isNoContent());
        etapa(codigo, 2, visitas.get(2), "Etapa_Uno_Bajo_A_La_Mitad", "bajo:50", null).andExpect(status().isNoContent());
        String codigoDos = leer("/api/admin/variantes/" + dos).get("codigo").asString();
        etapa(codigoDos, 1, visitas.get(0), "Etapa_Dos_Entro", "entro", null).andExpect(status().isNoContent());
        etapa(codigoDos, 1, visitas.get(0), "Etapa_Dos_Bajo_A_La_Mitad", "bajo:50", null).andExpect(status().isNoContent());
        r = leer("/api/admin/campanas/" + campana + "/recorrido");
        assertThat(r.get("visitas").asLong()).isEqualTo(4);
        assertThat(r.get("etapas").findValues("nombre")).extracting(JsonNode::asString)
                .containsExactly("Entró", "Bajó a la mitad");
        // Entró: las 4 de la primera (la que también entró a la segunda, una vez); Bajó: las 2 de antes y la de la v2.
        assertThat(r.get("etapas").findValues("personas")).extracting(JsonNode::asLong).containsExactly(4L, 3L);
        assertThat(r.get("etapas").get(0).get("meta").asLong()).isEqualTo(3);
        assertThat(r.get("etapas").get(0).has("sinVisitas")).isFalse();
        // La base de Meta: la visita que entró y bajó en la segunda (la del Pixel), una vez.
        assertThat(r.get("etapas").findValues("personasComparables")).extracting(JsonNode::asLong).containsExactly(1L, 1L);
        assertThat(r.get("etapas").get(1).has("sinCaida")).isFalse();
        JsonNode delUno = r.get("porVariante").get(0);
        assertThat(delUno.get("visitas").asLong()).isEqualTo(4);
        assertThat(etapaDe(delUno, "Etapa_Uno_Entro").get("personas").asLong()).isEqualTo(4);
        assertThat(etapaDe(delUno, "Etapa_Uno_Bajo_A_La_Mitad").get("personas").asLong()).isEqualTo(3);
        assertThat(delUno.get("porVersion").size()).isEqualTo(2);
        assertThat(delUno.get("porVersion").get(0).get("visitas").asLong()).isEqualTo(4);
        assertThat(delUno.get("porVersion").get(1).get("visitas").asLong()).isEqualTo(1);
        assertThat(etapaDe(delUno.get("porVersion").get(1), "Etapa_Uno_Bajo_A_La_Mitad").get("personas").asLong())
                .isEqualTo(1);
        assertThat(etapaDe(delUno.get("porVersion").get(1), "Etapa_Uno_Entro").get("personas").asLong()).isZero();
        JsonNode delDos = r.get("porVariante").get(1);
        assertThat(delDos.get("visitas").asLong()).isEqualTo(1);
        assertThat(etapaDe(delDos, "Etapa_Dos_Entro").get("personas").asLong()).isEqualTo(1);
        assertThat(etapaDe(delDos, "Etapa_Dos_Bajo_A_La_Mitad").get("personas").asLong()).isEqualTo(1);
    }

    // ------------------------------------------------------------------ landings del generador

    @Test
    @DisplayName("AC-19/20/21: el generador informa su Pixel al publicar; en modo de prueba o sin informar, no se lee Meta")
    void landingsDelGenerador() throws Exception {
        crearSemana("renaser-week");
        campana = crearCampana(semana.getId(), "Crea tu Reino", dia(16).getId());
        UUID real = crearVariante(campana, "Generador real");
        UUID prueba = crearVariante(campana, "Generador de prueba");
        UUID antes = crearVariante(campana, "Generador de antes");
        String etapas = "[{\"nombre\":\"Entró\",\"disparador\":\"entro\",\"orden\":1,\"evento\":\"Etapa_Crea_Reino_Entro\"},"
                + "{\"nombre\":\"Vio precios\",\"disparador\":\"seccion:planes\",\"orden\":2,"
                + "\"evento\":\"Etapa_Crea_Reino_Vio_Precios\"},"
                + "{\"nombre\":\"Califico\",\"disparador\":\"califico\",\"orden\":3,\"evento\":\"Etapa_Crea_Reino_Califico\"}]";
        String medicionReal = "{\"pixelId\":\"" + ALTO + "\",\"modo\":\"real\",\"prefijo\":\"Crea_Reino\",\"etapas\":" + etapas + "}";

        // Un nombre en Meta que no es el del contrato no se guarda.
        subirSitio(real, 1, medicionReal.replace("\"evento\":\"Etapa_Crea_Reino_Entro\"", "\"evento\":\"Etapa_Crea_Entro\""))
                .andExpect(status().is(422));
        subirSitio(real, 1, medicionReal).andExpect(status().isCreated());
        subirSitio(prueba, 1, medicionReal.replace("\"modo\":\"real\"", "\"modo\":\"prueba\"").replace(ALTO, "1234567890123"))
                .andExpect(status().isCreated());
        subirSitio(antes, 1, null).andExpect(status().isCreated());

        JsonNode m = leer("/api/admin/variantes/" + real).get("medicion");
        assertThat(m.get("tipo").asString()).isEqualTo("GENERADOR");
        assertThat(m.get("pixelId").asString()).isEqualTo(ALTO);
        assertThat(m.get("prefijo").asString()).isEqualTo("Crea_Reino");
        assertThat(m.get("generador").get("modo").asString()).isEqualTo("real");
        assertThat(m.get("etapas").findValues("evento")).extracting(JsonNode::asString)
                .containsExactly("Etapa_Crea_Reino_Entro", "Etapa_Crea_Reino_Vio_Precios", "Etapa_Crea_Reino_Califico");
        assertThat(nulo(leer("/api/admin/variantes/" + antes).get("medicion"), "generador")).isTrue();
        // Las etapas del generador no se editan en el CRM.
        medir(real, null, "Otro", "Entró", "entro").andExpect(status().is(409));

        String codigo = leer("/api/admin/variantes/" + real).get("codigo").asString();
        String visita = UUID.randomUUID().toString();
        etapa(codigo, 1, visita, "Etapa_Crea_Reino_Entro", "entro", null).andExpect(status().isNoContent());
        etapa(codigo, 1, visita, "Etapa_Crea_Reino_Califico", "califico", null).andExpect(status().isNoContent());
        // «Vio precios» no llegó al CRM (un bloqueador cortó el aviso) pero Meta sí la registró (QA F-01).
        PIXELES.get(ALTO).conteos().put(Instant.now().truncatedTo(ChronoUnit.HOURS).minus(1, ChronoUnit.HOURS),
                Map.of("Etapa_Crea_Reino_Entro", 1L, "Etapa_Crea_Reino_Vio_Precios", 2L));

        JsonNode r = json(mvc.perform(post("/api/admin/campanas/" + campana + "/meta/actualizar")).andExpect(status().isOk()));
        assertThat(LECTURAS.get(ALTO).get()).isEqualTo(1);
        // La franja de la campaña mira solo los Pixel que se comparan: el de prueba no la deja «sin leer».
        assertThat(r.get("meta").get("estado").asString()).isEqualTo("OK");
        assertThat(r.get("meta").get("pixeles").size()).isEqualTo(1);
        JsonNode porVariante = r.get("porVariante");
        assertThat(porVariante.get(0).get("meta").get("estado").asString()).isEqualTo("OK");
        JsonNode entro = etapaDe(porVariante.get(0), "Etapa_Crea_Reino_Entro");
        assertThat(entro.get("meta").asLong()).isEqualTo(1);
        assertThat(entro.get("personas").asLong()).isEqualTo(1);
        assertThat(nulo(etapaDe(porVariante.get(0), "Etapa_Crea_Reino_Califico"), "meta")).isTrue();
        // Las etapas que informó el generador, en su orden, también la que el CRM no contó: con 0 y la cifra de Meta,
        // en la landing y en toda la campaña.
        for (JsonNode tramo : List.of(r, porVariante.get(0))) {
            assertThat(tramo.get("etapas").findValues("evento")).extracting(JsonNode::asString).containsExactly(
                    "Etapa_Crea_Reino_Entro", "Etapa_Crea_Reino_Vio_Precios", "Etapa_Crea_Reino_Califico");
            JsonNode precios = etapaDe(tramo, "Etapa_Crea_Reino_Vio_Precios");
            assertThat(precios.get("nombre").asString()).isEqualTo("Vio precios");
            assertThat(precios.get("personas").asLong()).isZero();
            assertThat(precios.get("meta").asLong()).isEqualTo(2);
        }
        assertThat(etapaDe(porVariante.get(0).get("porVersion").get(0), "Etapa_Crea_Reino_Vio_Precios")
                .get("personas").asLong()).isZero();
        // La de prueba también lista sus etapas (con 0), sin cifras de Meta: su Pixel no se lee. La de antes no tiene.
        assertThat(porVariante.get(1).get("etapas").size()).isEqualTo(3);
        assertThat(nulo(etapaDe(porVariante.get(1), "Etapa_Crea_Reino_Vio_Precios"), "meta")).isTrue();
        assertThat(porVariante.get(2).get("etapas").size()).isZero();
        assertThat(porVariante.get(1).get("meta").get("estado").asString()).isEqualTo("PRUEBA");
        assertThat(porVariante.get(2).get("meta").get("estado").asString()).isEqualTo("ANTES");
        // Solo el Pixel real se leyó: el de prueba (el mismo número, pero no envía) no suma otra lectura.
        assertThat(LECTURAS).containsOnlyKeys(ALTO);
    }

    private static JsonNode etapaDe(JsonNode tramo, String evento) {
        for (JsonNode e : tramo.get("etapas")) {
            if (e.get("evento").asString().equals(evento)) {
                return e;
            }
        }
        throw new AssertionError("No está la etapa " + evento);
    }

    private ResultActions subirSitio(UUID variante, int numero, String medicion) throws Exception {
        var pedido = multipart("/api/admin/variantes/" + variante + "/sitios")
                .file(new MockMultipartFile("archivo", "sitio.zip", "application/zip", sitio()))
                .param("numero", String.valueOf(numero));
        if (medicion != null) {
            pedido.param("medicion", medicion);
        }
        return mvc.perform(pedido.contentType(MediaType.MULTIPART_FORM_DATA));
    }

    private static byte[] sitio() throws IOException {
        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(salida)) {
            z.putNextEntry(new ZipEntry("index.html"));
            z.write(("<!doctype html><html lang=\"es\"><head><title>Crea tu Reino</title></head><body>"
                    + "<h1>Crea tu Reino</h1><p>Miércoles 16 de septiembre, 7:00 p. m.</p>"
                    + "<form><label for=\"n\">Nombre completo</label><input id=\"n\" name=\"nombre\" type=\"text\">"
                    + "<label for=\"t\">WhatsApp</label><input id=\"t\" name=\"telefono\" type=\"tel\">"
                    + "<button type=\"submit\">Enviar</button></form></body></html>").getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        return salida.toByteArray();
    }
}
