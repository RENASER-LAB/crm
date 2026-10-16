package com.renaser.crm.renaser_crm.redes.automatizacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Base64;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.attendee.Evento;

import tools.jackson.databind.JsonNode;

/** El puente de una red a WhatsApp (specs/014, T034): enlace {@code wa.me} con el {@code (c:código)} y su QR, sin datos personales. */
class PuenteWhatsAppTest extends PruebaRedes {

    @Test
    @DisplayName("el enlace lleva el número, el saludo y el (c:código) de la campaña; el QR es un PNG")
    void enlaceYQr() throws Exception {
        Evento e = crearEvento("evento-puente", 30, 5);
        UUID camp = campana(e);
        String codigo = jdbc.sql("select codigo from crm.campana where id = ?").param(camp).query(String.class).single();

        JsonNode p = leer(mvc.perform(get(BASE + "/puente").param("campana", camp.toString()).param("red", "INSTAGRAM"))
                .andExpect(status().isOk()));

        String enlace = p.path("enlace").asString();
        assertThat(enlace).startsWith("https://wa.me/").contains("text=");
        assertThat(java.net.URLDecoder.decode(enlace, java.nio.charset.StandardCharsets.UTF_8)).contains("(c:" + codigo + ")");
        assertThat(enlace).doesNotContain("+");
        byte[] png = Base64.getDecoder().decode(p.path("qrPng").asString());
        assertThat(png).startsWith((byte) 0x89, (byte) 'P', (byte) 'N', (byte) 'G');
    }

    @Test
    @DisplayName("una campaña que no existe es 404")
    void sinCampana() throws Exception {
        mvc.perform(get(BASE + "/puente").param("campana", UUID.randomUUID().toString())).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("el puente cuenta las entradas: personas que llegaron desde una red con esa campaña")
    void cuentaLasEntradas() throws Exception {
        Evento e = crearEvento("evento-puente-entradas", 30, 5);
        UUID camp = campana(e);
        assertThat(leer(mvc.perform(get(BASE + "/puente").param("campana", camp.toString()))).path("entradas").asInt()).isZero();
        UUID cuenta = UUID.randomUUID();
        java.sql.Timestamp ahora = java.sql.Timestamp.from(java.time.Instant.now());
        jdbc.sql("""
                insert into crm.red_cuenta (id, red, id_externo, usuario, estado, limites, activa, sondeo, revision,
                tombstone, webhook_suscrito, created_at, updated_at)
                values (?, 'INSTAGRAM', '1784', 'renaser', 'ACTIVA', '{}', false, false, 1, false, false, ?, ?)""")
                .params(cuenta, ahora, ahora).update();
        for (String hash : new String[] {"h1", "h2"}) {
            jdbc.sql("""
                    insert into crm.contacto_red (id, red, cuenta_id, id_externo_hash, campana_id, etiquetas, primera_vez, ultima_vez)
                    values (?, 'INSTAGRAM', ?, ?, ?, ARRAY['catalogo'], ?, ?)""")
                    .params(UUID.randomUUID(), cuenta, hash, camp, ahora, ahora).update();
        }
        assertThat(leer(mvc.perform(get(BASE + "/puente").param("campana", camp.toString()))).path("entradas").asInt()).isEqualTo(2);
    }
}
