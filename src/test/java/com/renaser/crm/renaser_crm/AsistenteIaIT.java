package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * El resumen con IA de la consola con el agente en modo {@code fake} (el del perfil de test): el
 * endpoint responde, no envía nada y no guarda nada. («Redactar con IA» de {@code /bot} se quitó con el
 * bot de Spring.)
 */
class AsistenteIaIT extends PruebaDeIntegracion {

    @Test
    @DisplayName("resumir una conversacion devuelve el resumen de prueba y no manda ningun mensaje")
    void resumirConversacion() throws Exception {
        Instant hace = reloj.instant().minusSeconds(600);
        UUID id = conversacion("+51900000011", hace);
        mensaje(id, "ENTRANTE", "hola, ¿cuánto cuesta? mi DNI es 45678912", hace);
        mensaje(id, "SALIENTE", "¡Hola! Le pasamos tu mensaje al equipo.", hace.plusSeconds(5));
        long mensajesAntes = contar("mensaje");
        long outboxAntes = contar("whatsapp_outbox");

        mvc.perform(post("/api/conversaciones/{id}/resumen-ia", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resumen").value(Matchers.containsString("2 mensajes, 1 de la persona")))
                .andExpect(jsonPath("$.resumen").value(Matchers.containsString("[número]")))
                .andExpect(jsonPath("$.resumen").value(Matchers.not(Matchers.containsString("45678912"))))
                .andExpect(jsonPath("$.intencion").value("DUDA"))
                .andExpect(jsonPath("$.siguientePaso").isNotEmpty())
                .andExpect(jsonPath("$.borradorRespuesta").value(Matchers.containsString("[COMPLETAR")));

        assertThat(contar("mensaje")).isEqualTo(mensajesAntes);
        assertThat(contar("whatsapp_outbox")).isEqualTo(outboxAntes);
    }

    @Test
    @DisplayName("resumir: conversacion inexistente es 404; sin mensajes de la persona, 400")
    void resumirCasosBorde() throws Exception {
        mvc.perform(post("/api/conversaciones/{id}/resumen-ia", UUID.randomUUID()))
                .andExpect(status().isNotFound());

        UUID soloNuestros = conversacion("+51900000012", reloj.instant());
        mensaje(soloNuestros, "SALIENTE", "Recordatorio", reloj.instant());
        mvc.perform(post("/api/conversaciones/{id}/resumen-ia", soloNuestros))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(Matchers.containsString("no tiene mensajes de la persona")));
    }

    // ------------------------------------------------------------------ datos

    private long contar(String tabla) {
        return jdbc.sql("select count(*) from crm." + tabla).query(Long.class).single();
    }

    private UUID conversacion(String telefono, Instant ultimoEntrante) {
        UUID id = UUID.randomUUID();
        jdbc.sql("insert into crm.conversacion (id, telefono_normalizado, ultimo_entrante_en, creado_en, actualizado_en)"
                        + " values (?, ?, ?, ?, ?)")
                .param(id).param(telefono).param(Timestamp.from(ultimoEntrante))
                .param(Timestamp.from(ultimoEntrante)).param(Timestamp.from(ultimoEntrante)).update();
        return id;
    }

    private void mensaje(UUID conversacion, String direccion, String texto, Instant en) {
        jdbc.sql("insert into crm.mensaje (id, conversacion_id, direccion, tipo, texto, estado, creado_en)"
                        + " values (?, ?, ?, 'TEXTO', ?, ?, ?)")
                .param(UUID.randomUUID()).param(conversacion).param(direccion).param(texto)
                .param("SALIENTE".equals(direccion) ? "DELIVERED" : null)
                .param(Timestamp.from(en)).update();
    }
}
