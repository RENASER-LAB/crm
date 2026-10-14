package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Guardar una campaña con sus datos nuevos y sin pisar a otra persona (specs/011, T031), y el flyer que los lee
 * del evento y la campaña en vez de pedirlos.
 */
class CampanaEditarIT extends PruebaDeAltas {

    private String cuerpo(JsonNode campana, long version, String extra) {
        return """
                {"nombre":"%s","expectedVersion":%d,"dias":[{"id":"%s","fecha":"%s","inicio":"18:00","fin":"21:00",
                 "sede":"Hotel Libertador"}],"ciudad":"Arequipa","modalidad":"PRESENCIAL"%s}"""
                .formatted(campana.get("nombre").asString(), version, campana.get("dias").get(0).get("id").asString(),
                        campana.get("dias").get(0).get("fecha").asString(), extra);
    }

    @Test
    @DisplayName("guarda cupos, acceso y cómo llegar, y sube la versión")
    void guarda() throws Exception {
        JsonNode alta = altaSimple("Prosperidad", enDias(10), "", false);
        String id = alta.get("campanaId").asString();
        JsonNode antes = leer("/api/admin/campanas/" + id);

        JsonNode despues = json(putJson("/api/admin/campanas/" + id, cuerpo(antes, antes.get("version").asLong(),
                ",\"cupos\":60,\"acceso\":\"PAGO\",\"precio\":99.9,\"enlacePago\":\"https://pay.hotmart.com/a\","
                        + "\"comoLlegar\":\"Por la puerta lateral\",\"horaRegistro\":\"17:15\""))
                .andExpect(status().isOk()));

        assertThat(despues.get("version").asLong()).isGreaterThan(antes.get("version").asLong());
        assertThat(despues.get("cupos").asInt()).isEqualTo(60);
        assertThat(despues.get("acceso").asString()).isEqualTo("PAGO");
        assertThat(despues.get("moneda").asString()).isEqualTo("PEN");
        assertThat(despues.get("comoLlegar").asString()).isEqualTo("Por la puerta lateral");
        assertThat(despues.get("horaRegistro").asString()).isEqualTo("17:15");
    }

    @Test
    @DisplayName("con una versión vieja: 409 version_obsoleta y no cambia nada")
    void otraPersonaGuardoAntes() throws Exception {
        JsonNode alta = altaSimple("Gratitud", enDias(11), "", false);
        String id = alta.get("campanaId").asString();
        JsonNode leida = leer("/api/admin/campanas/" + id);
        long version = leida.get("version").asLong();
        putJson("/api/admin/campanas/" + id, cuerpo(leida, version, ",\"cupos\":30")).andExpect(status().isOk());

        JsonNode r = json(putJson("/api/admin/campanas/" + id, cuerpo(leida, version, ",\"cupos\":80"))
                .andExpect(status().isConflict()));

        assertThat(r.get("codigo").asString()).isEqualTo("version_obsoleta");
        assertThat(r.get("detail").asString()).isEqualTo("Otra persona cambió esta campaña. Recarga para ver sus cambios.");
        assertThat(leer("/api/admin/campanas/" + id).get("cupos").asInt()).isEqualTo(30);
    }

    @Test
    @DisplayName("de pago sin precio ni enlace: 422 por campo; sin expectedVersion: 400")
    void invalidos() throws Exception {
        JsonNode alta = altaSimple("Serenidad", enDias(12), "", false);
        String id = alta.get("campanaId").asString();
        JsonNode leida = leer("/api/admin/campanas/" + id);

        JsonNode r = json(putJson("/api/admin/campanas/" + id, cuerpo(leida, leida.get("version").asLong(),
                ",\"acceso\":\"PAGO\"")).andExpect(status().isUnprocessableContent()));
        assertThat(r.get("campos").propertyNames()).contains("precio", "enlacePago");

        putJson("/api/admin/campanas/" + id, "{\"nombre\":\"Serenidad\"}").andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("el flyer toma quién dirige, su rol y los cupos del evento y la campaña")
    void flyerLeeDeLaCampana() throws Exception {
        JsonNode alta = altaSimple("Abrazo interior", enDias(13), ",\"cupos\":45", false);

        JsonNode flyer = leer("/api/admin/campanas/" + alta.get("campanaId").asString() + "/flyer");

        assertThat(flyer.get("nombrePonente").asString()).isEqualTo("Ana Torres");
        assertThat(flyer.get("rolPonente").asString()).isEqualTo("Facilitador");
        assertThat(flyer.get("cupos").asInt()).isEqualTo(45);
        assertThat(flyer.get("modalidad").asString()).isEqualTo("PRESENCIAL");
    }
}
