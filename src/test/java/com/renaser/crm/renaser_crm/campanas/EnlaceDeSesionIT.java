package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** Spec 039, C5: el enlace de la sesión en línea vive en el día y se escribe desde la campaña. */
class EnlaceDeSesionIT extends PruebaDeAltas {

    private static final String ENLACE = "https://meet.ejemplo.test/sala-a";

    private String edicion(JsonNode campana, String modalidad, String enlace) {
        JsonNode dia = campana.get("dias").get(0);
        return """
                {"nombre":"%s","expectedVersion":%d,"dias":[{"id":"%s","fecha":"%s","inicio":"18:00","fin":"21:00",
                 "sede":"Hotel Libertador"%s}],"ciudad":"Arequipa","modalidad":"%s"}"""
                .formatted(campana.get("nombre").asString(), campana.get("version").asLong(), dia.get("id").asString(),
                        dia.get("fecha").asString(), enlace == null ? "" : ",\"enlaceVirtual\":\"" + enlace + "\"",
                        modalidad);
    }

    @Test
    @DisplayName("el alta virtual guarda el enlace y la consola lo lee en el día")
    void altaConEnlace() throws Exception {
        JsonNode alta = altaSimple("Masterclass A", enDias(20), ",\"modalidad\":\"VIRTUAL\",\"enlaceVirtual\":\""
                + ENLACE + "\"", false);

        JsonNode campana = leer("/api/admin/campanas/" + alta.get("campanaId").asString());

        assertThat(campana.get("dias").get(0).get("enlaceVirtual").asString()).isEqualTo(ENLACE);
    }

    @Test
    @DisplayName("http:// y más de 500 caracteres: 422 por campo; presencial con enlace: 422 con su mensaje")
    void invalidos() throws Exception {
        JsonNode r = json(alta(UUID.randomUUID(), """
                {"evento":{"nombre":"Masterclass B","quienDirige":"Ana Torres"},
                 "campana":{"dias":[{"fecha":"%s","inicio":"18:00","fin":"21:00"}],"ciudad":"Arequipa",
                            "sede":"Hotel Libertador","modalidad":"VIRTUAL","enlaceVirtual":"http://inseguro.test/x"}}"""
                .formatted(enDias(21))).andExpect(status().isUnprocessableContent()));
        assertThat(r.get("campos").propertyNames()).contains("campana.enlaceVirtual");

        JsonNode larga = json(alta(UUID.randomUUID(), """
                {"evento":{"nombre":"Masterclass C","quienDirige":"Ana Torres"},
                 "campana":{"dias":[{"fecha":"%s","inicio":"18:00","fin":"21:00"}],"ciudad":"Arequipa",
                            "sede":"Hotel Libertador","modalidad":"VIRTUAL","enlaceVirtual":"https://x.test/%s"}}"""
                .formatted(enDias(21), "a".repeat(495))).andExpect(status().isUnprocessableContent()));
        assertThat(larga.get("campos").propertyNames()).contains("campana.enlaceVirtual");

        JsonNode presencial = json(alta(UUID.randomUUID(), """
                {"evento":{"nombre":"Masterclass D","quienDirige":"Ana Torres"},
                 "campana":{"dias":[{"fecha":"%s","inicio":"18:00","fin":"21:00"}],"ciudad":"Arequipa",
                            "sede":"Hotel Libertador","modalidad":"PRESENCIAL","enlaceVirtual":"%s"}}"""
                .formatted(enDias(21), ENLACE)).andExpect(status().isUnprocessableContent()));
        assertThat(presencial.get("campos").get("campana.enlaceVirtual").asString())
                .isEqualTo("Esta campaña es presencial: cambia la modalidad para poner un enlace.");
    }

    @Test
    @DisplayName("al editar: cambiarlo es 200 aunque haya inscritos, vacío lo borra y presencial lo rechaza")
    void editar() throws Exception {
        JsonNode alta = altaSimple("Masterclass E", enDias(22), ",\"modalidad\":\"MIXTA\"", false);
        String id = alta.get("campanaId").asString();

        JsonNode puesto = json(putJson("/api/admin/campanas/" + id, edicion(leer("/api/admin/campanas/" + id), "MIXTA",
                ENLACE)).andExpect(status().isOk()));
        assertThat(puesto.get("dias").get(0).get("enlaceVirtual").asString()).isEqualTo(ENLACE);

        JsonNode cambiado = json(putJson("/api/admin/campanas/" + id, edicion(puesto, "MIXTA",
                "https://meet.ejemplo.test/sala-b")).andExpect(status().isOk()));
        assertThat(cambiado.get("dias").get(0).get("enlaceVirtual").asString()).endsWith("sala-b");

        JsonNode presencial = json(putJson("/api/admin/campanas/" + id, edicion(cambiado, "PRESENCIAL",
                ENLACE)).andExpect(status().isUnprocessableContent()));
        assertThat(presencial.get("campos").propertyNames()).contains("dias.0.enlaceVirtual");

        JsonNode vacio = json(putJson("/api/admin/campanas/" + id, edicion(cambiado, "MIXTA", null))
                .andExpect(status().isOk()));
        assertThat(vacio.get("dias").get(0).has("enlaceVirtual") && !vacio.get("dias").get(0).get("enlaceVirtual").isNull())
                .isFalse();
        assertThat(jdbc.sql("select count(*) from crm.auditoria where entidad_id = :c and detalle like '%enlaceVirtual%'")
                .param("c", UUID.fromString(id)).query(Long.class).single()).isGreaterThanOrEqualTo(2);
    }
}
