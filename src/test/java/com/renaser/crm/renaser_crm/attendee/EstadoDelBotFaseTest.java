package com.renaser.crm.renaser_crm.attendee;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.renaser.crm.renaser_crm.whatsapp.RutaDeSalida;
import java.time.Clock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

/** Con el número en fase NUEVO el bot de Spring se calla; con el interruptor manda la consola. */
class EstadoDelBotFaseTest {

    @SuppressWarnings("unchecked")
    private static EstadoDelBot bot(boolean activo, RutaDeSalida.Fase fase) {
        ObjectProvider<RutaDeSalida> proveedor = mock(ObjectProvider.class);
        if (fase != null) {
            RutaDeSalida ruta = mock(RutaDeSalida.class);
            when(ruta.fase()).thenReturn(fase);
            when(proveedor.getIfAvailable()).thenReturn(ruta);
        }
        return new EstadoDelBot(null, null, Clock.systemUTC(), proveedor) {
            @Override
            public Estado estado() {
                return new Estado(activo, null, null);
            }
        };
    }

    @Test
    @DisplayName("En NUEVO el bot de Spring está en pausa aunque el interruptor diga activo")
    void nuevoPausa() {
        assertThat(bot(true, RutaDeSalida.Fase.NUEVO).enPausa()).isTrue();
        assertThat(bot(true, RutaDeSalida.Fase.NUEVO).atiendeElBotNuevo()).isTrue();
    }

    @Test
    @DisplayName("En LEGADO, SOMBRA o RETORNO, y sin integración, manda el interruptor")
    void otrasFases() {
        for (RutaDeSalida.Fase fase : new RutaDeSalida.Fase[] {RutaDeSalida.Fase.LEGADO, RutaDeSalida.Fase.SOMBRA,
                RutaDeSalida.Fase.PREPARADO, RutaDeSalida.Fase.RETORNO, null}) {
            assertThat(bot(true, fase).enPausa()).as("activo en %s", fase).isFalse();
            assertThat(bot(false, fase).enPausa()).as("pausado en %s", fase).isTrue();
        }
    }
}
