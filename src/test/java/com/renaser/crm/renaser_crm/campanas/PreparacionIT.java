package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** La «Lista para publicar» de una campaña (specs/011, historia 3, T041). */
class PreparacionIT extends PruebaDeAltas {

    @Test
    @DisplayName("recién creada: cada pieza dice por qué está pendiente y qué hacer; no está lista")
    void reciénCreada() throws Exception {
        JsonNode alta = altaSimple("Abundancia plena", enDias(8), "", false);
        JsonNode lista = preparacion(alta.get("campanaId").asString());

        assertThat(lista.get("lista").asBoolean()).isFalse();
        assertThat(lista.get("publicada").asBoolean()).isFalse();
        JsonNode landing = pieza(lista, "landing:" + alta.get("varianteId").asString());
        assertThat(landing.get("titulo").asString()).isEqualTo("Landing 1");
        assertThat(landing.get("estado").asString()).isEqualTo("PENDIENTE");
        assertThat(landing.get("accion").asString()).isEqualTo("SUBIR");
        assertThat(landing.get("motivo").asString()).contains("Todavía no tiene página");
        assertThat(pieza(lista, "flyer").get("estado").asString()).isEqualTo("PENDIENTE");
        assertThat(pieza(lista, "enlace").get("estado").asString()).isEqualTo("LISTO");
        assertThat(pieza(lista, "evento").get("motivo").asString()).contains("Aprobar y publicar");
        assertThat(pieza(lista, "bot").get("estado").asString()).isEqualTo("PENDIENTE");
        lista.get("piezas").forEach(p -> assertThat(sinValor(p, "motivo") ? "" : p.get("motivo").asString())
                .doesNotContain("variante", "slug", "mapeo", "HTML"));
    }

    @Test
    @DisplayName("la landing pasa de «apruébala» a lista; el flyer, de «elige una versión» a listo; entonces está lista")
    void llegaALista() throws Exception {
        LocalDate fecha = enDias(9);
        JsonNode alta = altaSimple("Liderazgo consciente", fecha, "", false);
        String campana = alta.get("campanaId").asString();
        String variante = alta.get("varianteId").asString();

        subir(UUID.fromString(variante), "landing.html", "<!doctype html><html><body><h1>Hola</h1>"
                + "<section id=\"registro\"><form><input id=\"fullname\"><input id=\"email\"><input id=\"phone\">"
                + "<button>Enviar</button></form></section></body></html>");
        JsonNode revisada = pieza(preparacion(campana), "landing:" + variante);
        assertThat(revisada.get("estado").asString()).isEqualTo("PENDIENTE");
        assertThat(revisada.get("accion").asString()).isIn("APROBAR", "ARREGLAR");

        aprobarLanding(variante, fecha);
        assertThat(pieza(preparacion(campana), "landing:" + variante).get("estado").asString()).isEqualTo("LISTO");

        flyerEnUso(campana);
        JsonNode lista = preparacion(campana);
        assertThat(pieza(lista, "flyer").get("estado").asString()).isEqualTo("LISTO");
        assertThat(lista.get("lista").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("publicado: el bot lo reconoce cuando el feed ya publicó el evento")
    void elBotLoReconoce() throws Exception {
        LocalDate fecha = enDias(11);
        JsonNode alta = altaSimple("Sanar la historia", fecha, "", false);
        String campana = alta.get("campanaId").asString();
        dejarLista(alta, fecha);
        json(publicar(campana, UUID.randomUUID(), true).andExpect(
                org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk()));

        assertThat(pieza(preparacion(campana), "bot").get("estado").asString()).isEqualTo("EN_CURSO");
        jdbc.sql("""
                insert into crm.conversacion_publicacion (id, ambito, fuente, entidad_externa, revision, secuencia,
                  evento_id, retirada, contenido_json, contenido_hash, aprobada_por, published_at)
                values (:id, 'x', 'crm', :e, 1, 1, :ev, false, '{}', 'h', 'consola', :t)""")
                .param("id", UUID.randomUUID()).param("e", "evento:" + alta.get("eventoId").asString())
                .param("ev", UUID.fromString(alta.get("eventoId").asString()))
                .param("t", java.sql.Timestamp.from(reloj.instant())).update();
        JsonNode bot = pieza(preparacion(campana), "bot");
        assertThat(bot.get("estado").asString()).isEqualTo("LISTO");
        assertThat(bot.get("motivo").asString()).isEqualTo("El bot ya lo reconoce.");
    }
}
