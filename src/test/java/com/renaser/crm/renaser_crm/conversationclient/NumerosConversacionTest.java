package com.renaser.crm.renaser_crm.conversationclient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.renaser.crm.renaser_crm.shared.ports.NumerosWhatsApp.Numero;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

/**
 * El número principal que el bot dejó sin {@code numero_visible} (migración 028) usa el número configurado en el
 * CRM. Sin esto, guardar o cancelar cualquier evento con el principal daba 422 {@code numero_desconocido}.
 */
class NumerosConversacionTest {

    private static final UUID PRINCIPAL = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID KELIN = UUID.fromString("00000000-0000-0000-0000-000000000002");

    private List<Numero> disponibles(String numeroDelCrm, String json) {
        BandejaConversacion bot = mock(BandejaConversacion.class);
        when(bot.numeros()).thenReturn(new BandejaConversacion.Respuesta(200, new ObjectMapper().readTree(json)));
        return new NumerosConversacion(bot, Clock.systemUTC(), numeroDelCrm).disponibles();
    }

    private static final String LISTA = """
            {"items":[
              {"id":"%s","nombre":"Renaser Lab","numero_visible":null,"principal":true},
              {"id":"%s","nombre":"Kelin Merma","numero_visible":null,"principal":false}
            ]}""".formatted(PRINCIPAL, KELIN);

    @Test
    void principalSinNumeroVisibleUsaElDelCrm() {
        List<Numero> lista = disponibles("+51 928 439 930", LISTA);
        assertThat(lista).extracting(Numero::numeroVisible).containsExactly("51928439930", null);
    }

    @Test
    void elNumeroVisibleDelBotManda() {
        String json = """
                {"items":[{"id":"%s","nombre":"Renaser Lab","numero_visible":"51999888777","principal":true}]}"""
                .formatted(PRINCIPAL);
        assertThat(disponibles("51928439930", json)).extracting(Numero::numeroVisible).containsExactly("51999888777");
    }

    @Test
    void sinNumeroEnElCrmQuedaVacio() {
        assertThat(disponibles("", LISTA)).extracting(Numero::numeroVisible).containsExactly(null, null);
    }
}
