package com.renaser.crm.renaser_crm.difusiones.aplicacion;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class ProgramadorDifusionesTest {

    final Instant ahora = Instant.parse("2026-12-10T15:00:00Z");
    final EnviarDifusiones enviar = mock(EnviarDifusiones.class);
    final ProgramadorDifusiones programador = new ProgramadorDifusiones(enviar, Clock.fixed(ahora, ZoneOffset.UTC));

    @Test
    void cadaVueltaEnviaUnaTandaConLaHoraDelReloj() {
        programador.revisar();
        programador.revisar();

        verify(enviar, times(2)).enviar(ahora);
    }

    @Test
    void unaVueltaQueFallaNoDetieneElReloj() {
        doThrow(new IllegalStateException("boom")).when(enviar).enviar(any());

        programador.revisar();
        programador.revisar();

        verify(enviar, times(2)).enviar(ahora);
    }
}
