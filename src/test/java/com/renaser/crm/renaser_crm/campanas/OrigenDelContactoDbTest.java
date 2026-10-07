package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Clock;
import java.time.ZoneId;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.renaser.crm.renaser_crm.campanas.aplicacion.OrigenDelContactoDb;
import com.renaser.crm.renaser_crm.shared.TelefonoNormalizador;

/** Con {@code renaser.campanas.bot=false} el origen ni se busca: ninguna consulta a la base. */
class OrigenDelContactoDbTest {

    @Test
    @DisplayName("con el interruptor apagado no consulta nada y no sabe nada, ni con un código válido")
    void apagadoNoConsulta() {
        JdbcClient jdbc = mock(JdbcClient.class);
        TelefonoNormalizador normalizador = mock(TelefonoNormalizador.class);
        CampanasProperties apagado = new CampanasProperties(null, null, null, null, null, null, null, null, false,
                null, null, null, null);
        OrigenDelContactoDb origenes = new OrigenDelContactoDb(jdbc, apagado, normalizador, Clock.systemUTC(),
                ZoneId.of("America/Lima"));

        assertThat(origenes.resolver("+51987650301", "Hola, quiero info de Riqueza (c:7k2m9qxa)")).isEmpty();
        assertThat(origenes.resolver("+51987650301", "hola")).isEmpty();

        verifyNoInteractions(jdbc, normalizador);
    }
}
