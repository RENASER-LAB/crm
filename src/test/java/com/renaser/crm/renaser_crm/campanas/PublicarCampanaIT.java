package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.recorridos.LimpiaRecorridos;
import com.renaser.crm.renaser_crm.recorridos.PlantillasRecorrido;
import com.renaser.crm.renaser_crm.recorridos.RecorridosCampana;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/** «Aprobar y publicar» y «No publicar todavía» (specs/011, historia 3, T042). */
class PublicarCampanaIT extends PruebaDeAltas {

    @Autowired
    RecorridosCampana recorridos;

    @AfterEach
    void limpiarRecorridos() {
        LimpiaRecorridos.todo(jdbc);
    }

    private long auditadas(String accion) {
        return jdbc.sql("select count(*) from crm.auditoria where accion = :a").param("a", accion).query(Long.class)
                .single();
    }

    private Evento evento(JsonNode alta) {
        return eventos.findById(UUID.fromString(alta.get("eventoId").asString())).orElseThrow();
    }

    @Test
    @DisplayName("sin todas las piezas listas: 409 faltan_piezas con sus claves y nada se publica")
    void faltanPiezas() throws Exception {
        JsonNode alta = altaSimple("Mente abundante", enDias(6), "", false);

        JsonNode r = json(publicar(alta.get("campanaId").asString(), UUID.randomUUID(), true)
                .andExpect(status().isConflict()));

        assertThat(r.get("codigo").asString()).isEqualTo("faltan_piezas");
        assertThat(r.get("detail").asString()).startsWith("Todavía falta: Landing 1, Flyer");
        assertThat(r.get("pendientes")).extracting(JsonNode::asString)
                .containsExactly("landing:" + alta.get("varianteId").asString(), "flyer");
        assertThat(evento(alta).isPublicado()).isFalse();
    }

    @Test
    @DisplayName("gratis: publica el evento y enciende la inscripción por WhatsApp; repetir con la misma clave no hace nada")
    void gratis() throws Exception {
        LocalDate fecha = enDias(7);
        JsonNode alta = altaSimple("Riqueza en familia", fecha, "", false);
        dejarLista(alta, fecha);
        UUID clave = UUID.randomUUID();

        JsonNode r = json(publicar(alta.get("campanaId").asString(), clave, true).andExpect(status().isOk()));

        assertThat(r.get("publicada").asBoolean()).isTrue();
        assertThat(evento(alta).isPublicado()).isTrue();
        assertThat(evento(alta).isInscripcionWhatsapp()).isTrue();
        assertThat(pieza(r, "evento").get("estado").asString()).isEqualTo("LISTO");
        assertThat(auditadas("CAMPANA_PUBLICADA")).isEqualTo(1L);

        publicar(alta.get("campanaId").asString(), clave, true).andExpect(status().isOk());
        assertThat(auditadas("CAMPANA_PUBLICADA")).isEqualTo(1L);
    }

    @Test
    @DisplayName("de pago: publica el evento con la inscripción por WhatsApp apagada")
    void dePago() throws Exception {
        LocalDate fecha = enDias(8);
        JsonNode alta = altaSimple("Inversión inteligente", fecha,
                ",\"acceso\":\"PAGO\",\"precio\":250,\"enlacePago\":\"https://pay.hotmart.com/xyz\"", false);
        dejarLista(alta, fecha);

        JsonNode r = json(publicar(alta.get("campanaId").asString(), UUID.randomUUID(), true).andExpect(status().isOk()));

        assertThat(evento(alta).isPublicado()).isTrue();
        assertThat(evento(alta).isInscripcionWhatsapp()).isFalse();
        assertThat(pieza(r, "evento").get("motivo").asString()).contains("pagando por su enlace");
    }

    @Test
    @DisplayName("«No publicar todavía» deja todo listo y nada visible")
    void noPublicarTodavia() throws Exception {
        LocalDate fecha = enDias(9);
        JsonNode alta = altaSimple("Calma interior", fecha, "", false);
        dejarLista(alta, fecha);

        JsonNode r = json(publicar(alta.get("campanaId").asString(), UUID.randomUUID(), false)
                .andExpect(status().isOk()));

        assertThat(r.get("lista").asBoolean()).isTrue();
        assertThat(r.get("publicada").asBoolean()).isFalse();
        assertThat(evento(alta).isPublicado()).isFalse();
        assertThat(auditadas("CAMPANA_PREPARADA_SIN_PUBLICAR")).isEqualTo(1L);
    }

    @Test
    @DisplayName("spec 012: con conversación propia con cambios, publicar la campaña publica también la conversación, con la misma clave")
    void publicaLaConversacion() throws Exception {
        LocalDate fecha = enDias(10);
        JsonNode alta = altaSimple("Hábitos de abundancia", fecha, "", false);
        dejarLista(alta, fecha);
        UUID campana = UUID.fromString(alta.get("campanaId").asString());
        recorridos.crearDesdePlantilla(campana, PlantillasRecorrido.Tipo.GRATUITO, UUID.randomUUID().toString());
        UUID clave = UUID.randomUUID();

        publicar(campana.toString(), clave, true).andExpect(status().isOk());

        assertThat(recorridos.ver(campana).versionVigente()).isEqualTo(1);
        assertThat(auditadas("CAMPANA_PUBLICADA")).isEqualTo(1L);
        // Reintento con la misma clave: ni otra versión ni otra auditoría.
        publicar(campana.toString(), clave, true).andExpect(status().isOk());
        assertThat(recorridos.ver(campana).versiones()).hasSize(1);
        // Sin cambios, publicar otra vez la campaña no crea otra versión.
        publicar(campana.toString(), UUID.randomUUID(), true).andExpect(status().isOk());
        assertThat(recorridos.ver(campana).versiones()).hasSize(1);
    }
}
