package com.renaser.crm.renaser_crm.conversationclient;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** Spec 048: con el bot falso, el medio de un mensaje entrante es una imagen pequeña; lo demás, 404. */
class BandejaFalsaMedioTest {
    final JsonMapper json = JsonMapper.builder().build();
    final BandejaFalsa falsa = new BandejaFalsa(new BandejaPropiedades(false, null, null, null, 3000), json,
            Clock.fixed(Instant.parse("2026-10-15T15:00:00Z"), ZoneOffset.UTC));

    @Test
    void devuelveUnaImagenParaUnMensajeEntranteYDa404ParaLoDemas() throws Exception {
        var conv = falsa.conversaciones(falsa.cuenta(), Map.of()).cuerpo().path("items").get(0).path("conversation_id").asString();
        var mensajes = falsa.mensajes(UUID.fromString(conv), null, null).cuerpo().path("items");
        String entrante = null, saliente = null;
        for (var m : mensajes) {
            if ("ENTRANTE".equals(m.path("direction").asString())) entrante = m.path("message_id").asString();
            else saliente = m.path("message_id").asString();
        }

        var ok = falsa.medio(UUID.fromString(conv), UUID.fromString(entrante));
        assertThat(ok.status()).isEqualTo(200);
        assertThat(ok.tipo()).isEqualTo("image/png");
        byte[] bytes = ok.cuerpo().readAllBytes();
        assertThat(bytes).startsWith((byte) 0x89, (byte) 'P', (byte) 'N', (byte) 'G');
        assertThat(ok.longitud()).isEqualTo(String.valueOf(bytes.length));

        assertThat(falsa.medio(UUID.fromString(conv), UUID.fromString(saliente)).status()).isEqualTo(404);
        assertThat(falsa.medio(UUID.randomUUID(), UUID.randomUUID()).status()).isEqualTo(404);
    }
}
