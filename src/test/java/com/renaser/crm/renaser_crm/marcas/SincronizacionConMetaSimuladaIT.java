package com.renaser.crm.renaser_crm.marcas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.shared.ports.NumerosWhatsApp;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * La sincronización contra un servidor HTTP que imita la Graph API de Meta (spec 029, AC-02, AC-03, AC-07 y AC-08): cuentas
 * propias y compartidas, paginación, una cuenta que desaparece, un permiso que falta y un límite 80001 con sus encabezados de
 * uso (esa cuenta espera y las demás siguen). Usa el adaptador real {@code PortafolioMetaGraph}.
 *
 * <p>El token no puede salir en ninguna respuesta de la API ni en ningún registro, ni siquiera cuando Meta lo repite en un
 * mensaje de error. Los límites dejan un borde en espera dentro del servicio: el caso del límite es el último en usarse.
 */
@org.junit.jupiter.api.TestMethodOrder(org.junit.jupiter.api.MethodOrderer.OrderAnnotation.class)
class SincronizacionConMetaSimuladaIT extends PruebaDeIntegracion {

    private static final String TOKEN = "EAAB-token-secreto-de-prueba-123";
    private static final String PORTAFOLIO = "1528892082259280";
    private static final List<String> PEDIDOS = new CopyOnWriteArrayList<>();
    private static final List<String> CABECERAS = new CopyOnWriteArrayList<>();
    private static final AtomicInteger PEDIDOS_A_PAGINAS_PROPIAS = new AtomicInteger();
    private static volatile boolean paginaDosVisible = true;
    private static volatile boolean waPide = true;
    private static volatile boolean waRepiteElToken = false;
    private static volatile boolean paginasPropiasConLimite = false;
    private static final HttpServer META = arrancar();

    @DynamicPropertySource
    static void apuntarAMeta(DynamicPropertyRegistry registro) {
        registro.add("renaser.marcas.meta.modo", () -> "meta");
        registro.add("renaser.marcas.meta.base-url", () -> "http://127.0.0.1:" + META.getAddress().getPort());
        registro.add("renaser.marcas.meta.token", () -> TOKEN);
        registro.add("renaser.marcas.meta.falso-permiso-faltante", () -> "");
    }

    @MockitoBean
    com.renaser.crm.renaser_crm.conversationclient.NumerosConversacion numeros;
    @Autowired
    ObjectMapper json;

    private ListAppender<ILoggingEvent> registros;

    @BeforeEach
    void preparar() {
        when(numeros.disponibles()).thenReturn(List.of(new NumerosWhatsApp.Numero(UUID.randomUUID(), "Renaser", "51999000111")));
        PEDIDOS.clear();
        CABECERAS.clear();
        paginaDosVisible = true;
        waPide = false;
        waRepiteElToken = false;
        paginasPropiasConLimite = false;
        registros = new ListAppender<>();
        registros.start();
        ((Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME)).addAppender(registros);
    }

    @AfterEach
    void soltar() {
        ((Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME)).detachAppender(registros);
    }

    @AfterAll
    static void apagar() {
        META.stop(0);
    }

    @Test
    @org.junit.jupiter.api.Order(1)
    @DisplayName("AC-02: lista propias y compartidas (con su dueño), pagina y no manda el token en la URL")
    void propiasYCompartidas() throws Exception {
        JsonNode r = sincronizar(200);
        // owned_pages: 1 página + su Instagram; client_pages (2 páginas de Meta): 2 páginas + 1 Instagram; anuncios: 2.
        assertThat(r.get("nuevas").asInt()).isEqualTo(3 + 3 + 2);
        JsonNode v = vista();
        JsonNode compartida = fila(v, "facebook", "Página de Kelin");
        assertThat(compartida.get("compartida").asBoolean()).isTrue();
        assertThat(compartida.get("dueno").asText()).isEqualTo("Kelin Merma Holding");
        assertThat(fila(v, "facebook", "Página de Escuela").get("compartida").asBoolean()).isFalse();
        assertThat(fila(v, "anuncios", "Anuncios de Kelin").get("dueno").asText()).isEqualTo("Kelin Merma Holding");
        assertThat(PEDIDOS.stream().anyMatch(p -> p.contains("after=cursor-1"))).as("siguió la paginación").isTrue();
        assertThat(PEDIDOS).noneMatch(p -> p.contains("access_token") || p.contains(TOKEN));
        assertThat(CABECERAS).isNotEmpty().allMatch(c -> c.equals("Bearer " + TOKEN));
        // Los números de WhatsApp vienen de las cuentas de WhatsApp Business y se comparan con los del bot.
        assertThat(r.get("numerosSinConectar")).hasSize(1);
        assertThat(r.get("numerosSinConectar").get(0).get("numero").asText()).isEqualTo("+51 988 777 666");
    }

    @Test
    @org.junit.jupiter.api.Order(2)
    @DisplayName("AC-07: sin un permiso, esa lista dice cuál falta y las demás siguen")
    void permisoFaltante() throws Exception {
        waPide = true;
        JsonNode r = sincronizar(200);
        assertThat(r.get("permisosFaltantes")).hasSize(1);
        assertThat(r.get("permisosFaltantes").get(0).asText()).isEqualTo("business_management");
        assertThat(borde(r, "WHATSAPP_COMPARTIDAS").get("estado").asText()).isEqualTo("PERMISO_FALTANTE");
        assertThat(borde(r, "WHATSAPP_COMPARTIDAS").get("mensaje").asText()).contains("business_management");
        assertThat(borde(r, "PAGINAS_PROPIAS").get("estado").asText()).isEqualTo("COMPLETA");
        assertThat(borde(r, "ANUNCIOS_COMPARTIDOS").get("estado").asText()).isEqualTo("COMPLETA");
        assertThat(vista().get("permisosFaltantes").get(0).asText()).isEqualTo("business_management");
    }

    @Test
    @org.junit.jupiter.api.Order(3)
    @DisplayName("AC-03: una cuenta que desaparece queda «Por reconectar» o «Sin acceso» y no se borra")
    void cuentaQueDesaparece() throws Exception {
        sincronizar(200);
        paginaDosVisible = false;
        JsonNode r = sincronizar(200);
        // La página de Meta que se fue, su Instagram y su cuenta de anuncios.
        assertThat(r.get("porReconectar").asInt()).isEqualTo(3);
        assertThat(jdbc.sql("select estado from crm.red_cuenta where id_externo = '200000000000002'").query(String.class).single())
                .isEqualTo("REQUIERE_RECONEXION");
        assertThat(jdbc.sql("select estado from crm.red_cuenta where id_externo = '270000000000002'").query(String.class).single())
                .isEqualTo("REQUIERE_RECONEXION");
        assertThat(jdbc.sql("select estado from crm.cuenta_anuncios where id_externo = 'act_2'").query(String.class).single())
                .isEqualTo("SIN_ACCESO");
        assertThat(jdbc.sql("select count(*) from crm.red_cuenta").query(Long.class).single()).isEqualTo(6L);
        assertThat(fila(vista(), "facebook", "Página de Kelin 2")).isNotNull();
        // Si vuelve, la cuenta de anuncios vuelve a estar activa.
        paginaDosVisible = true;
        sincronizar(200);
        assertThat(jdbc.sql("select estado from crm.cuenta_anuncios where id_externo = 'act_2'").query(String.class).single())
                .isEqualTo("ACTIVA");
    }

    @Test
    @org.junit.jupiter.api.Order(4)
    @DisplayName("AC-08: el token no sale en la API ni en los registros, ni cuando Meta lo repite en un error")
    void elTokenNoSale() throws Exception {
        waRepiteElToken = true;
        String sincronizacion = mvc.perform(post("/api/admin/cuentas-meta/sincronizar")).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString();
        String listado = mvc.perform(get("/api/admin/cuentas-meta")).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString();
        assertThat(sincronizacion).doesNotContain(TOKEN).contains("***");
        assertThat(listado).doesNotContain(TOKEN);
        assertThat(registros.list.stream().map(ILoggingEvent::getFormattedMessage)).noneMatch(m -> m.contains(TOKEN));
        assertThat(registros.list.stream().map(e -> String.valueOf(e.getThrowableProxy()))).noneMatch(m -> m.contains(TOKEN));
        assertThat(String.join(" ", jdbc.sql("select detalle from crm.auditoria where detalle is not null").query(String.class).list()))
                .doesNotContain(TOKEN);
    }

    @Test
    @org.junit.jupiter.api.Order(5)
    @DisplayName("AC-07: con límite 80001 esa lista espera lo que dijo Meta, las demás siguen y no se vuelve a llamar")
    void limiteDeUso() throws Exception {
        paginasPropiasConLimite = true;
        int antes = PEDIDOS_A_PAGINAS_PROPIAS.get();
        JsonNode r = sincronizar(200);
        JsonNode limitado = borde(r, "PAGINAS_PROPIAS");
        assertThat(limitado.get("estado").asText()).isEqualTo("LIMITE");
        // estimated_time_to_regain_access = 15 minutos.
        assertThat(java.time.Instant.parse(limitado.get("esperaHasta").asText()))
                .isBetween(java.time.Instant.now().plusSeconds(14 * 60), java.time.Instant.now().plusSeconds(16 * 60));
        assertThat(borde(r, "PAGINAS_COMPARTIDAS").get("estado").asText()).isEqualTo("COMPLETA");
        assertThat(borde(r, "ANUNCIOS_COMPARTIDOS").get("estado").asText()).isEqualTo("COMPLETA");
        assertThat(PEDIDOS_A_PAGINAS_PROPIAS.get()).isEqualTo(antes + 1);
        // Una lectura a medias nunca deja «sin acceso» a nadie.
        assertThat(r.get("porReconectar").asInt()).isZero();

        JsonNode otra = sincronizar(200);
        assertThat(borde(otra, "PAGINAS_PROPIAS").get("estado").asText()).isEqualTo("EN_ESPERA");
        assertThat(PEDIDOS_A_PAGINAS_PROPIAS.get()).as("no se llamó a Meta mientras espera").isEqualTo(antes + 1);
        assertThat(borde(otra, "PAGINAS_COMPARTIDAS").get("estado").asText()).isEqualTo("COMPLETA");
    }

    // ------------------------------------------------------------------ ayudas

    private JsonNode sincronizar(int estado) throws Exception {
        return json.readTree(mvc.perform(post("/api/admin/cuentas-meta/sincronizar")).andExpect(status().is(estado)).andReturn()
                .getResponse().getContentAsString());
    }

    private JsonNode vista() throws Exception {
        return json.readTree(mvc.perform(get("/api/admin/cuentas-meta")).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString());
    }

    private static JsonNode borde(JsonNode resultado, String nombre) {
        for (JsonNode b : resultado.get("bordes")) {
            if (b.get("borde").asText().equals(nombre)) return b;
        }
        throw new AssertionError("no hay borde " + nombre);
    }

    private static JsonNode fila(JsonNode vista, String tipo, String nombre) {
        for (JsonNode c : vista.get("cuentas")) {
            if (c.get("tipo").asText().equals(tipo) && c.get("nombre").asText().equals(nombre)) return c;
        }
        return null;
    }

    // ------------------------------------------------------------------ el Meta de mentira

    private static HttpServer arrancar() {
        try {
            HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            s.createContext("/", SincronizacionConMetaSimuladaIT::atender);
            s.start();
            return s;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void atender(HttpExchange x) throws IOException {
        String ruta = x.getRequestURI().getPath();
        String consulta = x.getRequestURI().getRawQuery() == null ? "" : x.getRequestURI().getRawQuery();
        PEDIDOS.add(x.getRequestMethod() + " " + ruta + "?" + consulta);
        CABECERAS.add(x.getRequestHeaders().getFirst("Authorization"));
        boolean segunda = consulta.contains("after=cursor-1");
        String cuerpo;
        int estado = 200;
        if (ruta.equals("/" + PORTAFOLIO + "/owned_pages")) {
            PEDIDOS_A_PAGINAS_PROPIAS.incrementAndGet();
            if (paginasPropiasConLimite) {
                estado = 400;
                x.getResponseHeaders().add("X-Business-Use-Case-Usage", "{\"" + PORTAFOLIO + "\":[{\"type\":\"pages\","
                        + "\"call_count\":100,\"total_cputime\":40,\"total_time\":55,\"estimated_time_to_regain_access\":15}]}");
                cuerpo = error(80001, "There have been too many calls to this Page account. Wait a bit and try again.");
            } else {
                cuerpo = "{\"data\":[{\"id\":\"100000000000001\",\"name\":\"Página de Escuela\",\"instagram_business_account\":"
                        + "{\"id\":\"170000000000001\",\"username\":\"escuela\",\"name\":\"Escuela\"}}]}";
            }
        } else if (ruta.equals("/" + PORTAFOLIO + "/client_pages")) {
            x.getResponseHeaders().add("X-App-Usage", "{\"call_count\":12,\"total_cputime\":3,\"total_time\":4}");
            String dueno = ",\"business\":{\"id\":\"9\",\"name\":\"Kelin Merma Holding\"}";
            if (!segunda) {
                cuerpo = "{\"data\":[{\"id\":\"200000000000001\",\"name\":\"Página de Kelin\"" + dueno
                        + ",\"instagram_business_account\":{\"id\":\"270000000000001\",\"username\":\"kelin\"}}],"
                        + "\"paging\":{\"cursors\":{\"before\":\"b\",\"after\":\"cursor-1\"},\"next\":\"https://graph.facebook.com/siguiente\"}}";
            } else {
                cuerpo = paginaDosVisible
                        ? "{\"data\":[{\"id\":\"200000000000002\",\"name\":\"Página de Kelin 2\"" + dueno
                                + ",\"instagram_business_account\":{\"id\":\"270000000000002\",\"username\":\"kelin2\"}}],"
                                + "\"paging\":{\"cursors\":{\"before\":\"b\",\"after\":\"fin\"}}}"
                        : "{\"data\":[],\"paging\":{\"cursors\":{\"before\":\"b\",\"after\":\"fin\"}}}";
            }
        } else if (ruta.equals("/" + PORTAFOLIO + "/owned_whatsapp_business_accounts")) {
            cuerpo = "{\"data\":[{\"id\":\"300000000000001\",\"name\":\"Renaser WABA\"}]}";
        } else if (ruta.equals("/300000000000001/phone_numbers")) {
            cuerpo = "{\"data\":[{\"id\":\"310000000000001\",\"display_phone_number\":\"+51 999 000 111\",\"verified_name\":\"Renaser\"},"
                    + "{\"id\":\"310000000000002\",\"display_phone_number\":\"+51 988 777 666\",\"verified_name\":\"Escuela\"}]}";
        } else if (ruta.equals("/" + PORTAFOLIO + "/client_whatsapp_business_accounts")) {
            estado = 403;
            cuerpo = waRepiteElToken ? error(1, "Error interno con el token " + TOKEN + " incluido")
                    : error(200, "(#200) Requires business_management permission to manage the object");
            if (!waPide && !waRepiteElToken) {
                estado = 200;
                cuerpo = "{\"data\":[]}";
            }
        } else if (ruta.equals("/" + PORTAFOLIO + "/owned_ad_accounts")) {
            cuerpo = "{\"data\":[{\"id\":\"act_1\",\"account_id\":\"1\",\"name\":\"Anuncios de Renaser\"}]}";
        } else if (ruta.equals("/" + PORTAFOLIO + "/client_ad_accounts")) {
            cuerpo = paginaDosVisible
                    ? "{\"data\":[{\"id\":\"act_2\",\"account_id\":\"2\",\"name\":\"Anuncios de Kelin\",\"business\":{\"id\":\"9\","
                            + "\"name\":\"Kelin Merma Holding\"}}]}"
                    : "{\"data\":[]}";
        } else {
            estado = 404;
            cuerpo = error(803, "Alias no existe");
        }
        byte[] bytes = cuerpo.getBytes(StandardCharsets.UTF_8);
        x.getResponseHeaders().add("Content-Type", "application/json");
        x.sendResponseHeaders(estado, bytes.length);
        x.getResponseBody().write(bytes);
        x.close();
    }

    private static String error(int codigo, String mensaje) {
        return "{\"error\":{\"message\":\"" + mensaje + "\",\"type\":\"OAuthException\",\"code\":" + codigo + "}}";
    }
}
