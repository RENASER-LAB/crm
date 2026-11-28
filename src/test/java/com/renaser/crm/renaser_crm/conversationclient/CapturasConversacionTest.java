package com.renaser.crm.renaser_crm.conversationclient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.Respuesta;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.ports.CapturasDelBot.Estado;

import tools.jackson.databind.ObjectMapper;

/** Spec 042, R22: lo que el CRM entiende de las capturas del bot, sin red. */
class CapturasConversacionTest {

    private final ObjectMapper json = new ObjectMapper();
    private final BandejaConversacion bot = mock(BandejaConversacion.class);
    private final CapturasConversacion capturas = new CapturasConversacion(bot, json);

    @Test
    @DisplayName("una captura SIN_CUPO se lee con su estado (no se descarta)")
    void leeSinCupo() throws Exception {
        UUID id = UUID.randomUUID();
        String cuerpo = "{\"id\":\"%s\",\"registro_id\":\"%s\",\"campana_id\":null,\"estado\":\"SIN_CUPO\",\"creada_en\":\"2026-11-26T15:00:00Z\",\"con_imagen\":false}"
                .formatted(id, UUID.randomUUID());
        given(bot.captura(id)).willReturn(new Respuesta(200, json.readTree(cuerpo)));

        assertThat(capturas.obtener(id)).hasValueSatisfying(c -> assertThat(c.estado()).isEqualTo(Estado.SIN_CUPO));
    }

    @Test
    @DisplayName("404 es «no existe»; cualquier otro error del bot es 503, no una captura inexistente")
    void separaNoExisteDeBotCaido() throws Exception {
        UUID id = UUID.randomUUID();
        given(bot.captura(id)).willReturn(new Respuesta(404, json.readTree("{\"code\":\"captura_no_disponible\"}")));
        assertThat(capturas.obtener(id)).isEmpty();

        given(bot.captura(id)).willReturn(new Respuesta(500, json.readTree("{}")));
        assertThatThrownBy(() -> capturas.obtener(id)).isInstanceOfSatisfying(RechazoConCodigoException.class,
                e -> assertThat(e.getCodigo()).isEqualTo("bandeja_no_disponible"));
    }
}
