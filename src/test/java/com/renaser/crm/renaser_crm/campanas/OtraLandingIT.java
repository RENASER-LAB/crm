package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;

/** «Otra landing para otro anuncio» a un clic (specs/011, historia 5, T049). */
class OtraLandingIT extends PruebaDeAltas {

    private ResultActions otra(Object campanaId, UUID clave, String cuerpo) throws Exception {
        return mvc.perform(post("/api/admin/campanas/" + campanaId + "/variantes")
                .header("Idempotency-Key", clave.toString()).contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    @Test
    @DisplayName("sin nombre se llama «Landing 2», tiene su enlace propio y un reintento no duplica")
    void unClic() throws Exception {
        JsonNode alta = altaSimple("Coraje", enDias(10), "", false);
        String campana = alta.get("campanaId").asString();
        UUID clave = UUID.randomUUID();

        JsonNode nueva = json(otra(campana, clave, "{\"prepararConIA\":false}").andExpect(status().isCreated()));
        JsonNode otraVez = json(otra(campana, clave, "{\"prepararConIA\":false}").andExpect(status().isCreated()));

        assertThat(nueva.get("nombre").asString()).isEqualTo("Landing 2");
        assertThat(nueva.get("enlace").asString()).isEqualTo("/l/" + nueva.get("codigo").asString() + "/");
        assertThat(otraVez.get("id")).isEqualTo(nueva.get("id"));
        assertThat(leer("/api/admin/campanas/" + campana).get("variantes")).hasSize(2);
        assertThat(pieza(preparacion(campana), "landing:" + nueva.get("id").asString()).get("estado").asString())
                .isEqualTo("PENDIENTE");
    }

    @Test
    @DisplayName("con el nombre del anuncio y la IA, la nueva landing nace con su página por revisar")
    void conNombreEIa() throws Exception {
        JsonNode alta = altaSimple("Valentía", enDias(11), "", false);
        String campana = alta.get("campanaId").asString();

        JsonNode nueva = json(otra(campana, UUID.randomUUID(), "{\"nombre\":\"Anuncio TikTok\"}")
                .andExpect(status().isCreated()));

        assertThat(nueva.get("nombre").asString()).isEqualTo("Anuncio TikTok");
        assertThat(leer("/api/admin/variantes/" + nueva.get("id").asString()).get("versionVigente").asInt()).isEqualTo(1);
        assertThat(jdbc.sql("select count(*) from crm.borrador_ia where tipo = 'FLYER'").query(Long.class).single())
                .isZero();
    }

    @Test
    @DisplayName("sin Idempotency-Key, 400")
    void sinClave() throws Exception {
        JsonNode alta = altaSimple("Sin clave", enDias(12), "", false);
        mvc.perform(post("/api/admin/campanas/" + alta.get("campanaId").asString() + "/variantes")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
    }
}
