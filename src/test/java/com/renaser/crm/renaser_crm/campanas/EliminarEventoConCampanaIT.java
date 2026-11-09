package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Eliminar un evento limpio (spec 030) cuando su campaña ya tiene lo que crea la consola: variante, landing, flyer con
 * versiones, mensajes y revisiones. Todo debe irse en orden, sin chocar con las claves ajenas.
 */
class EliminarEventoConCampanaIT extends PruebaDeAltas {

    @Test
    @DisplayName("eliminar un evento con campaña, variante, flyer y landing borra todo lo suyo")
    void eliminaLaCampanaConTodoLoQueCuelga() throws Exception {
        JsonNode alta = altaSimple("Evento para eliminar", enDias(12), "", false);
        UUID eventoId = UUID.fromString(alta.get("eventoId").asString());
        UUID campanaId = UUID.fromString(alta.get("campanaId").asString());
        dejarLista(alta, enDias(12));
        assertThat(cuenta("flyer_version", campanaId)).isPositive();
        assertThat(cuenta("campana_variante", campanaId)).isPositive();

        // Otro evento con su campaña, que debe quedar intacto.
        JsonNode otra = altaSimple("Evento que se queda", enDias(20), "", false);
        UUID otraCampana = UUID.fromString(otra.get("campanaId").asString());
        flyerEnUso(otraCampana);

        mvc.perform(delete("/api/admin/eventos/" + eventoId)).andExpect(status().isNoContent());

        for (String tabla : new String[] {"flyer_version", "flyer", "campana_variante", "campana_dia"}) {
            assertThat(cuenta(tabla, campanaId)).as(tabla).isZero();
        }
        assertThat(jdbc.sql("select count(*) from crm.campana where evento_id = ?").param(eventoId).query(Long.class).single())
                .isZero();
        assertThat(jdbc.sql("select count(*) from crm.evento where id = ?").param(eventoId).query(Long.class).single()).isZero();
        assertThat(cuenta("flyer_version", otraCampana)).isPositive();
        assertThat(cuenta("campana_variante", otraCampana)).isPositive();
    }

    private long cuenta(String tabla, UUID campanaId) {
        return jdbc.sql("select count(*) from crm." + tabla + " where campana_id = ?").param(campanaId).query(Long.class).single();
    }
}
