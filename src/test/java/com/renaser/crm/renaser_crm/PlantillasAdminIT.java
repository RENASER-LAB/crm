package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.MetaSignatureVerifier;

/**
 * Plantillas de WhatsApp desde la consola, con el Meta de mentira (nunca sale a la red): crear, ver
 * cómo Meta las aprueba o rechaza (webhook y sincronización) y elegirlas para los pasos de un evento.
 */
@TestPropertySource(properties = "renaser.meta.app-secret=secreto-de-plantillas")
class PlantillasAdminIT extends PruebaDeIntegracion {

    private static final String SECRETO = "secreto-de-plantillas";

    @Autowired
    private MetaSignatureVerifier verificador;

    private void crear(String json) throws Exception {
        mvc.perform(post("/api/admin/plantillas").contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated());
    }

    private String estadoEnBase(String nombre) {
        return jdbc.sql("select estado from crm.plantilla_whatsapp where nombre = :n").param("n", nombre)
                .query(String.class).single();
    }

    private void webhook(String nombre, String evento, String motivo) throws Exception {
        byte[] cuerpo = """
                {"object":"whatsapp_business_account","entry":[{"id":"WABA","changes":[{
                  "field":"message_template_status_update",
                  "value":{"event":"%s","message_template_id":1234567890123,"message_template_name":"%s",
                           "message_template_language":"es","reason":"%s"}}]}]}
                """.formatted(evento, nombre, motivo).getBytes(StandardCharsets.UTF_8);
        mvc.perform(post("/webhooks/whatsapp").contentType(MediaType.APPLICATION_JSON).content(cuerpo)
                        .header("X-Hub-Signature-256", verificador.cabeceraPara(cuerpo, SECRETO)))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("crear la manda a revisión; el webhook de Meta la aprueba y el gate se entera")
    void crearYAprobarPorWebhook() throws Exception {
        mvc.perform(post("/api/admin/plantillas").contentType(MediaType.APPLICATION_JSON).content("""
                        {"nombre":"aviso_webhook","categoria":"UTILIDAD","cuerpo":"Hola {{1}}, te esperamos en {{2}}. Gracias.",
                         "ejemplos":["María","el Auditorio"],"botones":["Confirmo","No podré"]}
                        """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.nombre").value("aviso_webhook"))
                .andExpect(jsonPath("$.idioma").value("es"))
                .andExpect(jsonPath("$.categoria").value("UTILIDAD"))
                .andExpect(jsonPath("$.estado").value("EN_REVISION"))
                .andExpect(jsonPath("$.variables").value(2))
                .andExpect(jsonPath("$.botones[1]").value("No podré"))
                .andExpect(jsonPath("$.origen").value("CRM"));

        webhook("aviso_webhook", "APPROVED", "NONE");

        assertThat(estadoEnBase("aviso_webhook")).isEqualTo("APROBADA");
        assertThat(jdbc.sql("select estado from crm.plantilla where nombre = 'aviso_webhook'")
                .query(String.class).single()).isEqualTo("APROBADA");
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'PLANTILLA_ESTADO_CAMBIADO'")
                .query(Long.class).single()).isPositive();

        webhook("aviso_webhook", "REJECTED", "INVALID_FORMAT");
        mvc.perform(get("/api/admin/plantillas"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.nombre=='aviso_webhook')].estado").value("RECHAZADA"))
                .andExpect(jsonPath("$[?(@.nombre=='aviso_webhook')].motivoRechazo").value("INVALID_FORMAT"));
    }

    @Test
    @DisplayName("la lista resuelve lo que estaba en revisión (fake) y trae las de la cuenta como META")
    void listaYSincroniza() throws Exception {
        crear("""
                {"nombre":"aviso_lista","categoria":"MARKETING","cuerpo":"Hola {{1}}, hay novedades. Gracias.","ejemplos":["Ana"]}
                """);
        crear("""
                {"nombre":"aviso_rechazar","categoria":"UTILIDAD","cuerpo":"Hola {{1}}, RECHAZAR esto. Gracias.","ejemplos":["Ana"]}
                """);

        mvc.perform(get("/api/admin/plantillas"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.nombre=='aviso_lista')].estado").value("APROBADA"))
                .andExpect(jsonPath("$[?(@.nombre=='aviso_lista')].categoria").value("MARKETING"))
                .andExpect(jsonPath("$[?(@.nombre=='aviso_rechazar')].estado").value("RECHAZADA"))
                .andExpect(jsonPath("$[?(@.nombre=='aviso_rechazar')].motivoRechazo").value("INVALID_FORMAT"))
                .andExpect(jsonPath("$[?(@.nombre=='recordatorio_evento')].origen").value("META"))
                .andExpect(jsonPath("$[?(@.nombre=='recordatorio_evento')].variables").value(4));

        mvc.perform(post("/api/admin/plantillas/sincronizar"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.nombre=='entrada_evento')].estado").value("APROBADA"));
    }

    @Test
    @DisplayName("un nombre repetido es 409 y una regla de Meta incumplida, 422 con el motivo")
    void erroresConMotivo() throws Exception {
        crear("""
                {"nombre":"aviso_repetido","categoria":"UTILIDAD","cuerpo":"Hola, sin variables."}
                """);
        mvc.perform(post("/api/admin/plantillas").contentType(MediaType.APPLICATION_JSON).content("""
                        {"nombre":"aviso_repetido","categoria":"UTILIDAD","cuerpo":"Hola, otra vez."}
                        """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("Ya existe")));

        mvc.perform(post("/api/admin/plantillas").contentType(MediaType.APPLICATION_JSON).content("""
                        {"nombre":"aviso_final","categoria":"UTILIDAD","cuerpo":"Te esperamos en {{1}}.","ejemplos":["Lima"]}
                        """))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(containsString("terminar en una variable")));

        mvc.perform(post("/api/admin/plantillas").contentType(MediaType.APPLICATION_JSON).content("""
                        {"nombre":"Aviso Malo","categoria":"UTILIDAD","cuerpo":"Hola."}
                        """))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(containsString("minúsculas")));
    }

    @Test
    @DisplayName("un evento elige plantillas aprobadas con las variables de cada paso; lo demás es 422")
    void plantillasDelEvento() throws Exception {
        crear("""
                {"nombre":"recordatorio_taller","categoria":"UTILIDAD",
                 "cuerpo":"Hola {{1}}, {{2}} empieza en {{3}}, en {{4}}. Te esperamos.",
                 "ejemplos":["María","el taller","2 horas","el Auditorio"]}
                """);
        crear("""
                {"nombre":"aviso_corto","categoria":"UTILIDAD","cuerpo":"Hola {{1}}, gracias por venir a {{2}}. Hasta pronto.",
                 "ejemplos":["María","el taller"]}
                """);
        crear("""
                {"nombre":"aviso_rechazado","categoria":"UTILIDAD","cuerpo":"Hola {{1}}, RECHAZAR y {{2}}. Hasta pronto.",
                 "ejemplos":["María","el taller"]}
                """);
        mvc.perform(get("/api/admin/plantillas")).andExpect(status().isOk()); // el fake resuelve la revisión

        Evento evento = crearEvento("taller-plantillas", 15, 4);
        String ruta = "/api/admin/eventos/" + evento.getId();

        mvc.perform(put(ruta).contentType(MediaType.APPLICATION_JSON).content("""
                        {"nombre":"Taller","plantillas":{"recordatorio":"recordatorio_taller","encuesta":"aviso_corto"}}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.plantillas.recordatorio").value("recordatorio_taller"))
                .andExpect(jsonPath("$.plantillas.encuesta").value("aviso_corto"))
                .andExpect(jsonPath("$.plantillas.confirmacion").value("confirmacion_registro"));

        // Sin plantillas: se quedan las elegidas.
        mvc.perform(put(ruta).contentType(MediaType.APPLICATION_JSON).content("{\"nombre\":\"Taller\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.plantillas.recordatorio").value("recordatorio_taller"));

        rechazaPaso(ruta, "{\"recordatorio\":\"aviso_corto\"}", "variable");
        rechazaPaso(ruta, "{\"ubicacion\":\"aviso_rechazado\"}", "aprobada");
        rechazaPaso(ruta, "{\"ubicacion\":\"no_existe\"}", "no está en el CRM");
        rechazaPaso(ruta, "{\"qr\":\"aviso_corto\"}", "imagen");
        rechazaPaso(ruta, "{\"ubicacion\":\"aviso_corto\"}", "propia plantilla");

        // En blanco: vuelve a la de siempre.
        mvc.perform(put(ruta).contentType(MediaType.APPLICATION_JSON).content("""
                        {"nombre":"Taller","plantillas":{"encuesta":""}}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.plantillas.encuesta").value("encuesta_post_evento"))
                .andExpect(jsonPath("$.plantillas.recordatorio").value("recordatorio_taller"));
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'EVENTO_PLANTILLAS_ELEGIDAS'")
                .query(Long.class).single()).isEqualTo(2);
    }

    private void rechazaPaso(String ruta, String plantillas, String motivo) throws Exception {
        mvc.perform(put(ruta).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nombre\":\"Taller\",\"plantillas\":" + plantillas + "}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(containsString(motivo)));
    }
}
