package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.conversationclient.BotFalsoHttp;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * Plantillas de WhatsApp por cuenta de WhatsApp (spec 032, FR-013) contra un bot falso en loopback y la base H2.
 *
 * <p>El token de la cuenta de otro número (el de Kelin Merma) está cifrado en el bot y no sale de él: el CRM solo manda
 * el id del número y el bot habla con Meta por la WABA y con el token de ese número (eso se prueba en el bot, en
 * {@code test_meta_registro.py} y {@code test_numeros.py}). Aquí se prueba lo que le toca al CRM: que con {@code cuentaId} la
 * plantilla viaja <b>al bot, por ese número</b> y no a la cuenta por defecto, que se guarda y se sigue por cuenta, que el
 * token no aparece en ninguna parte, y que sin {@code cuentaId} no cambia nada.
 */
class PlantillasPorCuentaIT extends PruebaDeCampanas {

    static final UUID RENASER = UUID.fromString("0199aabc-0000-7000-8000-0000000032a1");
    static final UUID CONSOLA = UUID.fromString("0199aabc-0000-7000-8000-0000000032a2");
    static final UUID KELIN = UUID.fromString("0199aabc-0000-7000-8000-0000000032a3");
    static final String TOKEN_DEL_CRM = "credencial-ficticia-plantillas-cuenta-it";
    static final BotFalsoHttp BOT = new BotFalsoHttp(RENASER, CONSOLA);

    private static final String CUERPO = "Hola {{1}}, ¿te interesa {{2}}? Responde y te contamos.";

    @DynamicPropertySource
    static void bot(DynamicPropertyRegistry r) {
        r.add("renaser.conversacion.bandeja.timeout-ms", () -> "700");
        r.add("renaser.conversacion.envios.base-url", BOT::url);
        r.add("renaser.conversacion.envios.token", () -> TOKEN_DEL_CRM);
    }

    private static String numero(UUID id, String nombre, String visible, boolean principal) {
        return """
                {"id":"%s","phone_number_id":"1%s","nombre":"%s","numero_visible":"%s","proposito":"EVENTOS","bienvenida":null,
                 "guia":null,"estado":"ACTIVO","principal":%s,"coexistencia":%s,"ultimo_aviso":null,"revision":3}"""
                .formatted(id, visible, nombre, visible, principal, !principal);
    }

    @BeforeEach
    void bot() {
        BOT.limpiar();
        BOT.responder("GET /v1/numeros", 200, "{\"items\":[" + numero(RENASER, "Renaser", "51928439930", true) + ","
                + numero(KELIN, "Kelin Merma", "51969485100", false) + "]}");
        BOT.responder("POST /v1/numeros/{id}/plantillas", 201, "{\"id\":\"meta-kelin-1\",\"status\":\"PENDING\"}");
    }

    private static String nueva(String nombre, UUID cuentaId) {
        return """
                {"nombre":"%s","categoria":"UTILIDAD","cuerpo":"%s","ejemplos":["María","el Congreso"],
                 "botones":["Me interesa","No, gracias"]%s}""".formatted(nombre, CUERPO,
                cuentaId == null ? "" : ",\"cuentaId\":\"" + cuentaId + "\"");
    }

    private long filas(String sql, Object... parametros) {
        var consulta = jdbc.sql(sql);
        for (Object p : parametros) {
            consulta = consulta.param(p);
        }
        return consulta.query(Long.class).single();
    }

    @Test
    @DisplayName("con cuentaId la plantilla viaja al bot por ese número, no a la cuenta por defecto, y queda en esa cuenta")
    void creaEnLaCuentaDeOtroNumero() throws Exception {
        postJson("/api/admin/plantillas", nueva("interes_evento", KELIN)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.nombre").value("interes_evento"))
                .andExpect(jsonPath("$.estado").value("EN_REVISION"))
                .andExpect(jsonPath("$.cuentaId").value(KELIN.toString()))
                .andExpect(jsonPath("$.origen").value("CRM"));

        // El bot recibió una sola petición, por el número de Kelin y no por el de Renaser, en la forma de Graph.
        assertThat(BOT.de("POST", "/v1/numeros/" + KELIN + "/plantillas")).hasSize(1);
        assertThat(BOT.de("POST", "/v1/numeros/" + RENASER + "/plantillas")).isEmpty();
        BotFalsoHttp.Peticion enviada = BOT.de("POST", "/v1/numeros/" + KELIN + "/plantillas").getFirst();
        JsonNode cuerpo = JSON.readTree(enviada.cuerpo());
        assertThat(cuerpo.path("name").asString()).isEqualTo("interes_evento");
        assertThat(cuerpo.path("language").asString()).isEqualTo("es");
        assertThat(cuerpo.path("category").asString()).isEqualTo("UTILITY");
        assertThat(cuerpo.path("components").get(0).path("type").asString()).isEqualTo("BODY");
        assertThat(cuerpo.path("components").get(0).path("example").path("body_text").get(0).get(1).asString())
                .isEqualTo("el Congreso");
        assertThat(cuerpo.path("components").get(1).path("buttons").get(1).path("text").asString()).isEqualTo("No, gracias");
        // Al bot solo va la credencial de servicio del CRM; ningún token ni WABA de ninguna cuenta de WhatsApp viaja.
        assertThat(enviada.cabeceras().get("authorization")).isEqualTo("Bearer " + TOKEN_DEL_CRM);
        assertThat(enviada.cuerpo()).doesNotContain("token").doesNotContain("waba").doesNotContain("access");

        // Queda en la cuenta de Kelin; la tabla del gate (la de la cuenta por defecto) no se toca.
        assertThat(filas("select count(*) from crm.plantilla_whatsapp where nombre = ? and cuenta_id = ?",
                "interes_evento", KELIN)).isEqualTo(1);
        assertThat(filas("select count(*) from crm.plantilla where nombre = ?", "interes_evento")).isZero();
        assertThat(filas("select count(*) from crm.auditoria where accion = 'PLANTILLA_CREADA' and detalle like ?",
                "%" + KELIN + "%")).isEqualTo(1);

        // La lista por defecto no la trae; la de la cuenta de Kelin, sí.
        mvc.perform(get("/api/admin/plantillas")).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.nombre == 'interes_evento')]").isEmpty());
        mvc.perform(get("/api/admin/plantillas").param("cuentaId", KELIN.toString())).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].nombre").value("interes_evento"));
    }

    @Test
    @DisplayName("sincronizar con cuentaId trae la revisión de esa cuenta; la misma plantilla puede existir en las dos cuentas")
    void sincronizaPorCuentaYElNombrePuedeRepetirseEntreCuentas() throws Exception {
        postJson("/api/admin/plantillas", nueva("seguimiento_interes", KELIN)).andExpect(status().isCreated());
        // La cuenta por defecto puede tener una con el mismo nombre: son cuentas de WhatsApp distintas.
        postJson("/api/admin/plantillas", nueva("seguimiento_interes", null)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.cuentaId").doesNotExist());
        // Repetirla en la misma cuenta sí es un choque (409), en cada una.
        postJson("/api/admin/plantillas", nueva("seguimiento_interes", KELIN)).andExpect(status().isConflict());

        BOT.responder("GET /v1/numeros/{id}/plantillas", 200, """
                {"items":[{"id":"meta-kelin-1","name":"seguimiento_interes","language":"es","status":"APPROVED",
                           "category":"UTILITY","components":[{"type":"BODY","text":"%s"}]},
                          {"id":"meta-kelin-2","name":"interes_evento_dia","language":"es","status":"REJECTED",
                           "rejected_reason":"INVALID_FORMAT","category":"UTILITY",
                           "components":[{"type":"BODY","text":"Hola {{1}}"},{"type":"HEADER","format":"IMAGE"}]}]}
                """.formatted(CUERPO));

        mvc.perform(post("/api/admin/plantillas/sincronizar").param("cuentaId", KELIN.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[?(@.nombre == 'seguimiento_interes')].estado").value("APROBADA"))
                .andExpect(jsonPath("$[?(@.nombre == 'interes_evento_dia')].estado").value("RECHAZADA"))
                .andExpect(jsonPath("$[?(@.nombre == 'interes_evento_dia')].origen").value("META"));
        assertThat(BOT.de("GET", "/v1/numeros/" + KELIN + "/plantillas")).hasSize(1);

        assertThat(filas("select count(*) from crm.plantilla_whatsapp where cuenta_id = ? and estado = 'APROBADA'", KELIN))
                .isEqualTo(1);
        // La de la cuenta por defecto sigue como estaba (la aprueba su propia Meta, no la de Kelin), y el gate no vio nada de Kelin.
        assertThat(filas("select count(*) from crm.plantilla_whatsapp where cuenta_id is null and nombre = 'seguimiento_interes' "
                + "and estado = 'EN_REVISION'")).isEqualTo(1);
        assertThat(filas("select count(*) from crm.plantilla where nombre = 'interes_evento_dia'")).isZero();
    }

    @Test
    @DisplayName("sin cuentaId nada cambia: no se llama al bot por plantillas, la fila es de la cuenta por defecto y el gate la ve")
    void sinCuentaIdTodoComoAntes() throws Exception {
        postJson("/api/admin/plantillas", nueva("aviso_de_siempre", null)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.estado").value("EN_REVISION"))
                .andExpect(jsonPath("$.cuentaId").doesNotExist());
        mvc.perform(post("/api/admin/plantillas/sincronizar")).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.nombre == 'aviso_de_siempre')].estado").value("APROBADA"));

        assertThat(BOT.recibidas.stream().filter(p -> p.ruta().endsWith("/plantillas")).toList()).isEmpty();
        assertThat(filas("select count(*) from crm.plantilla_whatsapp where nombre = 'aviso_de_siempre' and cuenta_id is null"))
                .isEqualTo(1);
        assertThat(jdbc.sql("select estado from crm.plantilla where nombre = 'aviso_de_siempre'").query(String.class).single())
                .isEqualTo("APROBADA");
    }

    @Test
    @DisplayName("el número principal usa la cuenta por defecto del CRM (con su token), no el bot")
    void elPrincipalEsLaCuentaPorDefecto() throws Exception {
        postJson("/api/admin/plantillas", nueva("aviso_principal", RENASER)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.cuentaId").doesNotExist());

        assertThat(BOT.recibidas.stream().filter(p -> p.ruta().endsWith("/plantillas")).toList()).isEmpty();
        assertThat(filas("select count(*) from crm.plantilla_whatsapp where nombre = 'aviso_principal' and cuenta_id is null"))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("un número que el bot no conoce es 422 numero_desconocido y no se manda nada; el bot caído es 503")
    void numeroDesconocidoYBotCaido() throws Exception {
        postJson("/api/admin/plantillas", nueva("interes_evento", UUID.randomUUID())).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("numero_desconocido"));
        assertThat(BOT.recibidas.stream().filter(p -> p.metodo().equals("POST")).toList()).isEmpty();
        assertThat(filas("select count(*) from crm.plantilla_whatsapp")).isZero();

        BOT.responder("GET /v1/numeros", 500, "{}");
        postJson("/api/admin/plantillas", nueva("interes_evento", KELIN)).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("bot_no_disponible"));
        assertThat(filas("select count(*) from crm.plantilla_whatsapp")).isZero();
    }

    @Test
    @DisplayName("si Meta rechaza la plantilla en esa cuenta es 422 con su motivo y no queda guardada; si no contesta, 502")
    void rechazosDeMetaEnLaCuentaDeOtroNumero() throws Exception {
        BOT.responder("POST /v1/numeros/{id}/plantillas", 422,
                "{\"code\":\"meta_rechazo\",\"message\":\"Ya existe contenido en es para esta plantilla\"}");
        postJson("/api/admin/plantillas", nueva("interes_evento", KELIN)).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Ya existe contenido en es para esta plantilla"));
        assertThat(filas("select count(*) from crm.plantilla_whatsapp")).isZero();

        BOT.responder("POST /v1/numeros/{id}/plantillas", 503,
                "{\"code\":\"meta_no_disponible\",\"message\":\"Meta no respondió; intente de nuevo en unos minutos\"}");
        postJson("/api/admin/plantillas", nueva("interes_evento", KELIN)).andExpect(status().isBadGateway());
        assertThat(filas("select count(*) from crm.plantilla_whatsapp")).isZero();

        // Un número sin cuenta de WhatsApp propia o sin token usable también es un rechazo claro, sin secretos.
        BOT.responder("POST /v1/numeros/{id}/plantillas", 422,
                "{\"code\":\"token_no_usable\",\"message\":\"El número no tiene un token usable: vuelva a conectarlo.\"}");
        postJson("/api/admin/plantillas", nueva("interes_evento", KELIN)).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El número no tiene un token usable: vuelva a conectarlo."));
    }
}
