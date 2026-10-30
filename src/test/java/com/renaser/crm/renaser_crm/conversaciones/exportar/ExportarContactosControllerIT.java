package com.renaser.crm.renaser_crm.conversaciones.exportar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.recorridos.LimpiaRecorridos;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * T015 (spec 024): {@code GET /api/bandeja/contactos/excel} contra un bot falso en loopback y la base H2. Global, evento
 * de pago, evento gratuito, vacío (204), evento inexistente (404), bot caído (503), credencial rechazada (502) y la
 * auditoría sin datos personales. Lee el .xlsx de vuelta.
 */
class ExportarContactosControllerIT extends PruebaDeIntegracion {
    static final UUID CUENTA = UUID.fromString("0199aabc-0000-7000-8000-0000000000e1");
    static final UUID CONSOLA = UUID.fromString("0199aabc-0000-7000-8000-0000000000e2");
    static final String TOKEN = "credencial-ficticia-export-it";

    record Fija(int status, String cuerpo) { }

    /** Respuesta del bot por cursor ("" = primera página). */
    static final Map<String, Fija> PAGINAS = new ConcurrentHashMap<>();
    static final List<Map<String, String>> PEDIDAS = new CopyOnWriteArrayList<>();
    /** Los números de WhatsApp del bot (spec 025); vacío por defecto, como un bot sin números todavía. */
    static volatile Fija NUMEROS = new Fija(200, "{\"items\":[]}");
    static final HttpServer BOT = iniciar();

    static HttpServer iniciar() {
        try {
            HttpServer s = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            s.createContext("/", e -> {
                var query = new LinkedHashMap<String, String>();
                String crudo = e.getRequestURI().getRawQuery();
                if (crudo != null) {
                    for (String par : crudo.split("&")) {
                        String[] kv = par.split("=", 2);
                        query.put(kv[0], kv.length > 1 ? URLDecoder.decode(kv[1], StandardCharsets.UTF_8) : "");
                    }
                }
                Fija f;
                if (e.getRequestURI().getPath().equals("/v1/consola")) {
                    f = new Fija(200, "{\"operador_id\":\"%s\",\"account_id\":\"%s\"}".formatted(CONSOLA, CUENTA));
                } else if (e.getRequestURI().getPath().equals("/v1/numeros")) {
                    f = NUMEROS;
                } else {
                    PEDIDAS.add(query);
                    f = PAGINAS.getOrDefault(query.getOrDefault("cursor", ""), new Fija(200, "{\"items\":[],\"next_cursor\":null}"));
                }
                byte[] b = f.cuerpo().getBytes(StandardCharsets.UTF_8);
                e.getResponseHeaders().add("Content-Type", "application/json");
                e.sendResponseHeaders(f.status(), b.length);
                e.getResponseBody().write(b);
                e.close();
            });
            s.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
            s.start();
            return s;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void bandeja(DynamicPropertyRegistry r) {
        r.add("renaser.conversacion.bandeja.timeout-ms", () -> "700");
        r.add("renaser.conversacion.envios.base-url", () -> "http://127.0.0.1:" + BOT.getAddress().getPort());
        r.add("renaser.conversacion.envios.token", () -> TOKEN);
    }

    @BeforeEach
    void limpiar() {
        PAGINAS.clear();
        PEDIDAS.clear();
        NUMEROS = new Fija(200, "{\"items\":[]}");
    }

    @AfterEach
    void soltarRecorridos() {
        // recorrido_persona apunta a campana: se vacía antes de que la limpieza base borre las campañas.
        LimpiaRecorridos.todo(jdbc);
    }

    static String contacto(String tel, String chat, String perfil) {
        return ExportadorContactosTest.c(tel, chat, perfil);
    }

    static void bot(String... items) {
        PAGINAS.put("", new Fija(200, "{\"items\":[" + String.join(",", items) + "],\"next_cursor\":null}"));
    }

    void inscribir(Evento e, String tel, String nombre, boolean requierePago, Instant creado) {
        jdbc.sql("""
                insert into crm.asistente (id, evento_id, nombre, telefono_normalizado, estado, requiere_pago, creado_en, actualizado_en)
                values (?, ?, ?, ?, 'REGISTRADO', ?, ?, ?)""")
                .params(UUID.randomUUID(), e.getId(), nombre, tel, requierePago, Timestamp.from(creado), Timestamp.from(creado)).update();
    }

    UUID campana(Evento e, String codigo) {
        UUID id = UUID.randomUUID();
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("""
                insert into crm.campana (id, evento_id, nombre, codigo, estado, ruta_activa, creado_por, creado_en, actualizado_en)
                values (?, ?, ?, ?, 'ACTIVA', false, 'prueba', ?, ?)""").params(id, e.getId(), "Camp " + codigo, codigo, ahora, ahora).update();
        return id;
    }

    void atribuir(Evento e, UUID campana, String tel, String estado) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                insert into crm.conversacion_atribucion (ambito, event_id, account_id, request_hash, atribucion_id, telefono_normalizado,
                    codigo, message_id, evento_id, campana_id, estado, resultado_json, creado_en)
                values ('renaser', ?, ?, 'h', ?, ?, 'cod', ?, ?, ?, ?, '{}', ?)""")
                .params(id, CUENTA, UUID.randomUUID(), tel, UUID.randomUUID(), e.getId(), campana, estado, Timestamp.from(Instant.now())).update();
    }

    void recorrido(UUID campana, String tel) {
        jdbc.sql("""
                insert into crm.recorrido_persona (recorrido_id, campana_id, conversacion_id, telefono_normalizado, version, paso,
                    estado_canonico, abierto, actualizado_en, ultimo_evento_id)
                values (?, ?, ?, ?, 1, 'inicio', 'ABIERTO', true, ?, ?)""")
                .params(UUID.randomUUID(), campana, UUID.randomUUID(), tel, Timestamp.from(Instant.now()), UUID.randomUUID()).update();
    }

    byte[] xlsx(org.springframework.test.web.servlet.ResultActions r) throws Exception {
        r.andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
        return r.andReturn().getResponse().getContentAsByteArray();
    }

    List<List<String>> filas(byte[] b) throws Exception {
        var hoja = LectorXlsx.leer(b);
        assertThat(hoja.nombre()).isEqualTo("Contactos");
        assertThat(hoja.filas().getFirst()).containsExactly("Número", "Nombre");
        return hoja.filas().subList(1, hoja.filas().size());
    }

    String hoy() {
        return LocalDate.now(reloj.withZone(ZoneId.of("America/Lima"))).toString();
    }

    @Test
    void porNumeroPideAlBotSoloEsaCuentaYLoDiceEnLaAuditoriaYElNombreDelArchivo() throws Exception {
        UUID kelin = UUID.fromString("0199aabc-0000-7000-8000-0000000000e9");
        NUMEROS = new Fija(200, """
                {"items":[{"id":"%s","nombre":"Kelin Merma","numero_visible":"51969485100","estado":"ACTIVO","principal":false}]}
                """.formatted(kelin));
        bot(contacto("+51955555555", "Escribió a Kelin", null));

        var r = mvc.perform(get("/api/bandeja/contactos/excel").param("cuentaId", kelin.toString()));
        byte[] b = xlsx(r);
        r.andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.startsWith(
                "attachment; filename=\"contactos-bot-todos-kelin-merma-" + hoy() + ".xlsx\"")));
        assertThat(filas(b)).containsExactly(List.of("+51955555555", "Escribió a Kelin"));
        assertThat(PEDIDAS.getFirst()).containsEntry("account_id", kelin.toString()).containsEntry("solo_cuenta", "true");
        String detalle = jdbc.sql("select detalle from crm.auditoria where accion = 'EXPORTAR_CONTACTOS_BOT'")
                .query(String.class).single();
        assertThat(detalle).isEqualTo("{\"alcance\":\"todos\",\"filas\":1,\"cuenta_id\":\"" + kelin + "\"}");

        // Un número que el bot no tiene: 404 y no se le piden contactos.
        PEDIDAS.clear();
        mvc.perform(get("/api/bandeja/contactos/excel").param("cuentaId", UUID.randomUUID().toString()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("numero_no_encontrado"));
        assertThat(PEDIDAS).isEmpty();
        // Sin cuentaId no viaja solo_cuenta: es el global de siempre.
        mvc.perform(get("/api/bandeja/contactos/excel")).andExpect(status().isOk());
        assertThat(PEDIDAS.getFirst()).doesNotContainKey("solo_cuenta");
    }

    @Test
    void globalTodosLosChatsConNombreDeInscripcionMasReciente() throws Exception {
        Evento viejo = crearEvento("export-viejo", 15, 4);
        Evento nuevo = crearEvento("export-nuevo", 15, 4);
        inscribir(viejo, "+51911111111", "Nombre Antiguo", false, Instant.now().minusSeconds(86400));
        inscribir(nuevo, "+51911111111", "=Nombre Reciente", true, Instant.now());
        bot(contacto("+51911111111", "Chat", "Perfil"), contacto("+51922222222", "Dio Chat", "Perfil 2"),
                contacto("+51933333333", null, "Solo Perfil"), contacto("+51944444444", null, null));

        var r = mvc.perform(get("/api/bandeja/contactos/excel"));
        byte[] b = xlsx(r);
        r.andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.startsWith(
                "attachment; filename=\"contactos-bot-todos-" + hoy() + ".xlsx\"")));
        assertThat(filas(b)).containsExactly(List.of("+51911111111", "'=Nombre Reciente"), List.of("+51922222222", "Dio Chat"),
                List.of("+51933333333", "Solo Perfil"), List.of("+51944444444", ""));
        assertThat(PEDIDAS.getFirst()).containsEntry("account_id", CUENTA.toString()).containsEntry("limit", "1000");

        var fila = jdbc.sql("select actor, accion, entidad, entidad_id, detalle from crm.auditoria where accion = 'EXPORTAR_CONTACTOS_BOT'")
                .query((rs, n) -> new Object[] {rs.getString(1), rs.getString(3), rs.getObject(4), rs.getString(5)}).single();
        assertThat(fila).containsExactly("CONSOLA", null, null, "{\"alcance\":\"todos\",\"filas\":4}");
    }

    @Test
    void eventoDePagoUneInscripcionAtribucionYRecorrido() throws Exception {
        Evento pago = crearEvento("arquitectura-pago", 15, 4);
        Evento otro = crearEvento("otro-evento", 15, 4);
        UUID campPago = campana(pago, "PAGO1");
        UUID campOtro = campana(otro, "OTRO1");
        inscribir(pago, "+51911111111", "Inscrita de Pago", true, Instant.now());
        atribuir(pago, campPago, "+51922222222", "APLICADO");
        atribuir(pago, campPago, "+51955555555", "RECHAZADO");          // no cuenta
        recorrido(campPago, "+51933333333");
        recorrido(campOtro, "+51966666666");                              // de otro evento
        inscribir(otro, "+51977777777", "Inscrito Otro", false, Instant.now());
        bot(contacto("+51911111111", "Chat", null), contacto("+51922222222", "Dio Chat", null), contacto("+51933333333", null, "Perfil"),
                contacto("+51955555555", "Rechazado", null), contacto("+51966666666", "Otro", null),
                contacto("+51977777777", "Inscrito Otro Chat", null), contacto("+51988888888", "Nadie", null));

        var r = mvc.perform(get("/api/bandeja/contactos/excel").param("eventoId", pago.getId().toString()));
        byte[] b = xlsx(r);
        // El evento de la prueba se llama «Evento arquitectura-pago»: el slug sale del nombre, sin tildes ni espacios.
        r.andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.startsWith(
                "attachment; filename=\"contactos-bot-evento-arquitectura-pago-" + hoy() + ".xlsx\"")));
        assertThat(filas(b)).containsExactly(List.of("+51911111111", "Inscrita de Pago"), List.of("+51922222222", "Dio Chat"),
                List.of("+51933333333", "Perfil"));
        var detalle = jdbc.sql("select detalle from crm.auditoria where accion = 'EXPORTAR_CONTACTOS_BOT' and entidad_id = ?")
                .param(pago.getId()).query(String.class).single();
        assertThat(detalle).isEqualTo("{\"alcance\":\"evento\",\"filas\":3}");
    }

    @Test
    void eventoGratuitoSinCampanasSoloPorInscripcion() throws Exception {
        Evento gratis = crearEvento("taller-gratuito", 15, 4);
        inscribir(gratis, "+51911111111", "Inscrita Gratis", false, Instant.now());
        bot(contacto("+51911111111", null, "Perfil"), contacto("+51922222222", "Ajena", null));
        assertThat(filas(xlsx(mvc.perform(get("/api/bandeja/contactos/excel").param("eventoId", gratis.getId().toString())))))
                .containsExactly(List.of("+51911111111", "Inscrita Gratis"));
    }

    @Test
    void paginaPorCursorHastaElFinal() throws Exception {
        PAGINAS.put("", new Fija(200, "{\"items\":[" + contacto("+51911111111", "Uno", null) + "],\"next_cursor\":\"sig\"}"));
        PAGINAS.put("sig", new Fija(200, "{\"items\":[" + contacto("+51922222222", "Dos", null) + "],\"next_cursor\":null}"));
        assertThat(filas(xlsx(mvc.perform(get("/api/bandeja/contactos/excel")))))
                .containsExactly(List.of("+51911111111", "Uno"), List.of("+51922222222", "Dos"));
        assertThat(PEDIDAS).hasSize(2);
        assertThat(PEDIDAS.get(1)).containsEntry("cursor", "sig");
    }

    @Test
    void sinFilasEs204YNoAudita() throws Exception {
        bot();
        mvc.perform(get("/api/bandeja/contactos/excel")).andExpect(status().isNoContent());
        Evento e = crearEvento("evento-sin-chats", 15, 4);
        bot(contacto("+51922222222", "Ajena", null));
        mvc.perform(get("/api/bandeja/contactos/excel").param("eventoId", e.getId().toString())).andExpect(status().isNoContent());
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'EXPORTAR_CONTACTOS_BOT'").query(Long.class).single()).isZero();
    }

    @Test
    void eventoInexistenteEs404() throws Exception {
        mvc.perform(get("/api/bandeja/contactos/excel").param("eventoId", UUID.randomUUID().toString()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("evento_no_encontrado"));
        assertThat(PEDIDAS).isEmpty();
    }

    @Test
    void botCaidoEs503YCredencialRechazadaEs502() throws Exception {
        PAGINAS.put("", new Fija(503, "{\"code\":\"x\"}"));
        mvc.perform(get("/api/bandeja/contactos/excel")).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("bandeja_no_disponible"));
        PAGINAS.put("", new Fija(403, "{\"code\":\"fuera_de_ambito\"}"));
        mvc.perform(get("/api/bandeja/contactos/excel")).andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("bandeja_credencial"));
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'EXPORTAR_CONTACTOS_BOT'").query(Long.class).single()).isZero();
    }

    @Test
    void otraRutaBajoBandejaSigueSiendo404DeListaCerrada() throws Exception {
        mvc.perform(get("/api/bandeja/contactos/otra")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ruta_no_disponible"));
    }
}
