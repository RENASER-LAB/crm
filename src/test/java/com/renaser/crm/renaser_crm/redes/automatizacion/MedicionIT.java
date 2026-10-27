package com.renaser.crm.renaser_crm.redes.automatizacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.shared.Uuid7;

import tools.jackson.databind.JsonNode;

/**
 * El embudo por publicación (fase 3) y el tablero mínimo de «Registro» (specs/014, T050): comentario, DM y paso a
 * WhatsApp vienen del portero; inscripción y asistencia, del cruce de los contactos vinculados con los inscritos.
 */
class MedicionIT extends PruebaRedes {

    private static final String PUB = "18000000000000001";
    private static final String RED = "/api/integraciones/redes/v1";

    private void enviar(String ruta, String clave, String cuerpo) throws Exception {
        mvc.perform(post(RED + ruta).header("Authorization", "Bearer " + SERVICIO).header("Idempotency-Key", clave)
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo)).andExpect(status().isOk());
    }

    private void inscribir(Evento e, String telefono, String estado) {
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("""
                insert into crm.asistente (id, evento_id, nombre, telefono_normalizado, estado, creado_en, actualizado_en)
                values (?, ?, 'Persona', ?, ?, ?, ?)""").params(Uuid7.nuevo(), e.getId(), telefono, estado, ahora, ahora).update();
    }

    @Test
    @DisplayName("el embudo une los agregados del portero con los vinculados inscritos y los que asistieron, con porcentajes")
    void embudo() throws Exception {
        conectarInstagram();
        String cuenta = "cuenta:instagram:17841400000000001";
        String hoy = java.time.LocalDate.now(java.time.ZoneId.of("America/Lima")).toString(); // el embudo cuenta días de Lima
        Evento e = crearEvento("evento-embudo", 30, 5);
        UUID camp = campana(e);
        String regla = "regla:" + Uuid7.nuevo();
        enviar("/interacciones", "a1", "{\"agregados\":[" + etapa(hoy, cuenta, regla, "COMENTARIO", 10) + "," + etapa(hoy, cuenta, regla, "DM", 6)
                + "," + etapa(hoy, cuenta, regla, "WHATSAPP", 3) + "]}");
        for (String persona : new String[] {"p1", "p2", "p3"}) {
            enviar("/interacciones", "c-" + persona, "{\"contactos\":[{\"red\":\"instagram\",\"cuenta\":\"" + cuenta + "\",\"id_externo\":\""
                    + persona + "\",\"campana\":\"" + camp + "\",\"publicacion\":\"" + PUB + "\",\"etiqueta\":\"catalogo\","
                    + "\"ocurrio_en\":\"" + Instant.now() + "\"}]}");
        }
        String[] telefonos = {"+51900000001", "+51900000002", "+51900000003"};
        String[] personas = {"p1", "p2", "p3"};
        for (int i = 0; i < 3; i++) {
            enviar("/vinculos", "v" + i, "{\"id_externo\":\"" + personas[i] + "\",\"cuenta\":\"" + cuenta + "\",\"telefono\":\"" + telefonos[i]
                    + "\",\"metodo\":\"CODIGO_WHATSAPP\",\"evidence_hash\":\"h" + i + "\",\"verificado_en\":\"" + Instant.now() + "\"}");
        }
        inscribir(e, telefonos[0], "ASISTIO");
        inscribir(e, telefonos[1], "CONFIRMADO");

        JsonNode embudo = leer(mvc.perform(get(BASE + "/embudo").param("publicacion", PUB)).andExpect(status().isOk()));
        JsonNode etapas = embudo.path("publicaciones").get(0).path("etapas");
        assertThat(embudo.path("publicaciones").get(0).path("publicacionExterna").asString()).isEqualTo(PUB);
        assertThat(etapas.get(0).path("etapa").asString()).isEqualTo("COMENTARIO");
        assertThat(etapas.get(0).path("personas").asInt()).isEqualTo(10);
        assertThat(etapas.get(1).path("porcentajeDelAnterior").asDouble()).isEqualTo(60.0);
        assertThat(etapas.get(2).path("personas").asInt()).isEqualTo(3);
        assertThat(etapas.get(3).path("etapa").asString()).isEqualTo("INSCRIPCION");
        assertThat(etapas.get(3).path("personas").asInt()).isEqualTo(2);
        assertThat(etapas.get(4).path("personas").asInt()).isEqualTo(1);

        JsonNode m = leer(mvc.perform(get(BASE + "/medicion")).andExpect(status().isOk()));
        assertThat(m.path("contactosDeRed").asInt()).isEqualTo(3);
        assertThat(m.path("pasaronAWhatsapp").asInt()).isEqualTo(3);
        assertThat(m.path("inscritosAtribuidos").asInt()).isEqualTo(2);
        assertThat(m.path("porOrigen").get(0).path("red").asString()).isEqualTo("INSTAGRAM");
    }

    private static String etapa(String fecha, String cuenta, String regla, String etapa, int personas) {
        return "{\"fecha\":\"" + fecha + "\",\"cuenta\":\"" + cuenta + "\",\"publicacion\":\"" + PUB + "\",\"regla\":\"" + regla
                + "\",\"etapa\":\"" + etapa + "\",\"personas\":" + personas + "}";
    }

    @Test
    @DisplayName("sin datos, el embudo y la medición vienen vacíos y no fallan")
    void vacio() throws Exception {
        assertThat(leer(mvc.perform(get(BASE + "/embudo")).andExpect(status().isOk())).path("publicaciones")).isEmpty();
        assertThat(leer(mvc.perform(get(BASE + "/medicion")).andExpect(status().isOk())).path("contactosDeRed").asInt()).isZero();
    }
}
