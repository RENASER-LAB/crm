package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.conversationclient.BotFalsoHttp;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * Varios números de WhatsApp en un solo bot (spec 025, fases 5 a 8 del lado del CRM) contra un bot falso en loopback y
 * la base H2: los números de cada evento, lo que se publica al bot, los envíos y los enlaces por número, y la API de
 * la consola.
 */
class NumerosWhatsAppIT extends PruebaDeAltas {
    static final UUID CUENTA = UUID.fromString("0199aabc-0000-7000-8000-0000000025a1");
    static final UUID CONSOLA = UUID.fromString("0199aabc-0000-7000-8000-0000000025a2");
    static final UUID RENASER = CUENTA;
    static final UUID KELIN = UUID.fromString("0199aabc-0000-7000-8000-0000000025a3");
    static final String TOKEN = "credencial-ficticia-numeros-it";
    static final BotFalsoHttp BOT = new BotFalsoHttp(CUENTA, CONSOLA);

    @DynamicPropertySource
    static void bot(DynamicPropertyRegistry r) {
        r.add("renaser.conversacion.bandeja.timeout-ms", () -> "700");
        r.add("renaser.conversacion.envios.base-url", BOT::url);
        r.add("renaser.conversacion.envios.token", () -> TOKEN);
    }

    static String numero(UUID id, String nombre, String visible, boolean principal) {
        return """
                {"id":"%s","phone_number_id":"1%s","nombre":"%s","numero_visible":%s,"proposito":"EVENTOS","bienvenida":null,
                 "guia":null,"estado":"ACTIVO","principal":%s,"coexistencia":%s,"ultimo_aviso":null,"revision":3}"""
                .formatted(id, visible == null ? "000" : visible, nombre, visible == null ? "null" : "\"" + visible + "\"",
                        principal, !principal);
    }

    static void numerosDelBot() {
        BOT.responder("GET /v1/numeros", 200, "{\"items\":[" + numero(RENASER, "Renaser", "51928439930", true) + ","
                + numero(KELIN, "Kelin Merma", "51969485100", false) + "]}");
    }

    @BeforeEach
    void bot() {
        BOT.limpiar();
        numerosDelBot();
    }

    private String eventoJson(String slug, String numeros) {
        return """
                {"slug":"%s","nombre":"Evento de %s","publicado":false%s}""".formatted(slug, slug,
                numeros == null ? "" : ",\"numeros\":" + numeros);
    }

    private JsonNode crearEventoApi(String slug, String numeros) throws Exception {
        return json(postJson("/api/admin/eventos", eventoJson(slug, numeros)).andExpect(status().isCreated()));
    }

    // ------------------------------------------------------------------ fase 5: números del evento

    @Test
    @DisplayName("un evento guarda sus números en orden, con la copia del nombre y del número, y lo audita")
    void eventoGuardaSusNumeros() throws Exception {
        JsonNode e = crearEventoApi("con-kelin", "[\"%s\",\"%s\"]".formatted(KELIN, RENASER));

        assertThat(e.path("numeros")).hasSize(2);
        assertThat(e.path("numeros").get(0).path("cuentaId").asString()).isEqualTo(KELIN.toString());
        assertThat(e.path("numeros").get(0).path("nombre").asString()).isEqualTo("Kelin Merma");
        assertThat(e.path("numeros").get(0).path("numeroVisible").asString()).isEqualTo("51969485100");
        assertThat(e.path("numeros").get(1).path("nombre").asString()).isEqualTo("Renaser");

        var filas = jdbc.sql("select cuenta_id, orden from crm.evento_numero where evento_id = ? order by orden")
                .param(UUID.fromString(e.path("id").asString())).query((rs, i) -> rs.getObject(1, UUID.class) + ":" + rs.getInt(2)).list();
        assertThat(filas).containsExactly(KELIN + ":0", RENASER + ":1");
        String detalle = jdbc.sql("select detalle from crm.auditoria where accion = 'EVENTO_NUMEROS_CAMBIADOS' and entidad_id = ?")
                .param(UUID.fromString(e.path("id").asString())).query(String.class).single();
        assertThat(detalle).contains("\"antes\":[]").contains("\"despues\":[\"" + KELIN + "\",\"" + RENASER + "\"]");
    }

    @Test
    @DisplayName("sin el campo numeros no hay filas (es del principal) y editar sin él no los toca")
    void ausenteDejaTodoComoEstaba() throws Exception {
        JsonNode e = crearEventoApi("sin-numeros", null);
        assertThat(e.path("numeros")).isEmpty();
        String id = e.path("id").asString();

        putJson("/api/admin/eventos/" + id, eventoJson("sin-numeros", "[\"%s\"]".formatted(KELIN))).andExpect(status().isOk())
                .andExpect(jsonPath("$.numeros[0].nombre").value("Kelin Merma"));
        // Una consola vieja que no conoce el campo guarda sin borrarlos.
        putJson("/api/admin/eventos/" + id, eventoJson("sin-numeros", null)).andExpect(status().isOk())
                .andExpect(jsonPath("$.numeros[0].nombre").value("Kelin Merma"));
        // Repetir la misma lista no deja otra auditoría.
        putJson("/api/admin/eventos/" + id, eventoJson("sin-numeros", "[\"%s\"]".formatted(KELIN))).andExpect(status().isOk());
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'EVENTO_NUMEROS_CAMBIADOS'").query(Long.class).single())
                .isEqualTo(1);
        // Cambiarlos deja antes y después.
        putJson("/api/admin/eventos/" + id, eventoJson("sin-numeros", "[\"%s\"]".formatted(RENASER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.numeros[0].nombre").value("Renaser")).andExpect(jsonPath("$.numeros.length()").value(1));
        List<String> detalles = jdbc.sql("select detalle from crm.auditoria where accion = 'EVENTO_NUMEROS_CAMBIADOS' order by ocurrido_en")
                .query(String.class).list();
        assertThat(detalles.getLast()).contains("\"antes\":[\"" + KELIN + "\"]").contains("\"despues\":[\"" + RENASER + "\"]");
    }

    @Test
    @DisplayName("lista vacía es 400 evento_sin_numeros; un número que el bot no conoce, 422 numero_desconocido")
    void rechazos() throws Exception {
        postJson("/api/admin/eventos", eventoJson("vacio", "[]")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("evento_sin_numeros"));
        postJson("/api/admin/eventos", eventoJson("ajeno", "[\"%s\"]".formatted(UUID.randomUUID())))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("numero_desconocido"));
        // Un número que aún no tiene número visible tampoco sirve para un enlace.
        UUID porConectar = UUID.randomUUID();
        BOT.responder("GET /v1/numeros", 200, "{\"items\":[" + numero(porConectar, "Nuevo", null, false) + "]}");
        postJson("/api/admin/eventos", eventoJson("porconectar", "[\"%s\"]".formatted(porConectar)))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("numero_desconocido"));
        // Ningún rechazo deja un evento a medias.
        assertThat(jdbc.sql("select count(*) from crm.evento where slug in ('vacio','ajeno','porconectar')").query(Long.class).single())
                .isZero();
    }

    @Test
    @DisplayName("sin respuesta del bot, 503 bot_no_disponible y no se crea nada")
    void botCaido() throws Exception {
        BOT.responder("GET /v1/numeros", 503, "{}");
        postJson("/api/admin/eventos", eventoJson("caido", "[\"%s\"]".formatted(RENASER))).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("bot_no_disponible"));
        assertThat(jdbc.sql("select count(*) from crm.evento where slug = 'caido'").query(Long.class).single()).isZero();
    }

    @Test
    @DisplayName("el alta combinada también lleva los números del evento")
    void altaConNumeros() throws Exception {
        String cuerpo = """
                {"evento":{"nombre":"Alta con Kelin","quienDirige":"Ana Torres","numeros":["%s"]},
                 "campana":{"dias":[{"fecha":"%s","inicio":"18:00","fin":"21:00"}],"ciudad":"Arequipa",
                            "sede":"Hotel Libertador","direccion":"Calle Bolívar 105"},
                 "prepararConIA":false}""".formatted(KELIN, enDias(10));
        JsonNode r = json(alta(UUID.randomUUID(), cuerpo).andExpect(status().isCreated()));
        assertThat(leer("/api/admin/eventos/" + r.get("eventoId").asString()).path("numeros").get(0).path("cuentaId").asString())
                .isEqualTo(KELIN.toString());

        // Un número desconocido rechaza el alta entera: no queda evento ni campaña.
        long antes = jdbc.sql("select count(*) from crm.evento").query(Long.class).single();
        alta(UUID.randomUUID(), cuerpo.replace("Alta con Kelin", "Alta rechazada").replace(KELIN.toString(), UUID.randomUUID().toString()))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("numero_desconocido"));
        assertThat(jdbc.sql("select count(*) from crm.evento").query(Long.class).single()).isEqualTo(antes);
    }
}
