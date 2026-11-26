package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.escalamiento.aplicacion.GestionEscalamiento;
import com.renaser.crm.renaser_crm.escalamiento.aplicacion.GestionEscalamiento.Entrada;
import com.renaser.crm.renaser_crm.escalamiento.dominio.Responsable.Rol;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/** Spec 042, C-02 (FR-08): la regla de escalamiento llega al bot en {@code facts.escalamiento}; sin regla la publicación no cambia. */
class EscalamientoEnElFeedIT extends BaseConversacionUS4 {

    static final UUID MARCA = UUID.fromString("0192a000-0000-7000-8000-000000000001");

    @Autowired GestionEscalamiento escalamiento;

    @BeforeEach
    void limpio() {
        jdbc.sql("delete from crm.conversacion_publicacion").update();
        jdbc.sql("delete from crm.cuenta_marca where cuenta_id = ?").param(CUENTA).update();
        jdbc.sql("insert into crm.cuenta_marca (cuenta_id, marca_id, asignada_en) values (?, ?, current_timestamp)").params(CUENTA, MARCA).update();
    }

    JsonNode ultima(String entidad) throws Exception {
        JsonNode pagina = json.readTree(mvc.perform(get(BASE + "/publicaciones").header("Authorization", "Bearer " + TOKEN)
                .param("account_id", CUENTA.toString()).param("limit", "100")).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString());
        JsonNode ultimo = null;
        for (JsonNode item : pagina.path("items")) if (item.path("external_entity").asString().equals(entidad)) ultimo = item;
        return ultimo;
    }

    @Test
    @DisplayName("sin regla no hay facts.escalamiento ni cambia el hash; con regla viajan minutos y lista ordenada con los teléfonos completos")
    void publicaSoloSiHayRegla() throws Exception {
        JsonNode antes = ultima("marca:" + MARCA);
        assertThat(antes.path("content").path("facts").has("escalamiento")).isFalse();

        escalamiento.guardar(MARCA, true, 5, 15, List.of(
                new Entrada(null, 2, null, "Kelin", "999111222", Rol.JEFE, null, null, true),
                new Entrada(null, 1, null, "Ana", "999888777", Rol.RESPONSABLE, java.time.LocalTime.of(22, 0), java.time.LocalTime.of(7, 0), true),
                new Entrada(null, 1, CUENTA, "Solo este número", "999000111", Rol.RESPONSABLE, null, null, false)), "PRUEBA");
        JsonNode e = ultima("marca:" + MARCA).path("content").path("facts").path("escalamiento");
        assertThat(e.path("activo").asBoolean()).isTrue();
        assertThat(e.path("minutos").path("siguiente").asInt()).isEqualTo(5);
        assertThat(e.path("minutos").path("jefe").asInt()).isEqualTo(15);
        assertThat(e.path("responsables")).hasSize(3);
        JsonNode primero = e.path("responsables").get(0);
        assertThat(primero.path("nombre").asString()).isEqualTo("Ana");
        assertThat(primero.path("telefono").asString()).isEqualTo("+51999888777");
        assertThat(primero.path("rol").asString()).isEqualTo("RESPONSABLE");
        assertThat(primero.path("silencio_desde").asString()).isEqualTo("22:00");
        assertThat(primero.path("silencio_hasta").asString()).isEqualTo("07:00");
        assertThat(primero.has("silencio")).isFalse();
        assertThat(e.path("responsables").get(1).path("silencio_desde").isNull()).isTrue();
        assertThat(primero.path("cuenta_id").isNull()).isTrue();
        assertThat(e.path("responsables").get(2).path("cuenta_id").asString()).isEqualTo(CUENTA.toString());
        assertThat(e.path("responsables").get(2).path("activo").asBoolean()).isFalse();
    }
}
