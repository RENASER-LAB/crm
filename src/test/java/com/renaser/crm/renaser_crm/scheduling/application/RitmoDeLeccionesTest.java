package com.renaser.crm.renaser_crm.scheduling.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.scheduling.application.RitmoDeLecciones.Decision;
import com.renaser.crm.renaser_crm.shared.ports.AvanceDeLecciones.Avance;

/** Spec 044, G5, A-03: sale al responder; sin respuesta, recordatorio y luego se sigue. */
class RitmoDeLeccionesTest {

    private static final Instant ENVIADA = Instant.parse("2026-11-27T15:00:00Z");

    private static Decision con(Avance a, Instant ahora) {
        return RitmoDeLecciones.decidir(Optional.of(a), ahora, ENVIADA);
    }

    @Test
    @DisplayName("si respondió la anterior, la siguiente sale")
    void respondio() {
        assertThat(con(new Avance(ENVIADA, ENVIADA.plusSeconds(60), null), ENVIADA.plusSeconds(61))).isEqualTo(new RitmoDeLecciones.Enviar());
    }

    @Test
    @DisplayName("sin respuesta y antes del plazo, espera hasta el momento de recordar")
    void esperaElPlazo() {
        assertThat(con(new Avance(ENVIADA, null, null), ENVIADA.plusSeconds(3600)))
                .isEqualTo(new RitmoDeLecciones.Esperar(ENVIADA.plus(RitmoDeLecciones.PARA_RECORDAR)));
    }

    @Test
    @DisplayName("sin respuesta y pasado el plazo, recuerda y duerme el tiempo de seguir")
    void recuerda() {
        Instant ahora = ENVIADA.plus(RitmoDeLecciones.PARA_RECORDAR).plusSeconds(1);
        assertThat(con(new Avance(ENVIADA, null, null), ahora)).isEqualTo(new RitmoDeLecciones.Recordar(ahora.plus(RitmoDeLecciones.PARA_SEGUIR)));
    }

    @Test
    @DisplayName("ya recordada: espera el tiempo de seguir y luego sale la siguiente sin respuesta")
    void sigueTrasElRecordatorio() {
        Instant recordada = ENVIADA.plus(RitmoDeLecciones.PARA_RECORDAR);
        Avance a = new Avance(ENVIADA, null, recordada);
        assertThat(con(a, recordada.plusSeconds(10))).isEqualTo(new RitmoDeLecciones.Esperar(recordada.plus(RitmoDeLecciones.PARA_SEGUIR)));
        assertThat(con(a, recordada.plus(RitmoDeLecciones.PARA_SEGUIR))).isEqualTo(new RitmoDeLecciones.Enviar());
    }

    @Test
    @DisplayName("si la anterior aún no sale, espera; si nunca sale en una semana, la cadena no se cuelga")
    void anteriorSinSalir() {
        assertThat(RitmoDeLecciones.decidir(Optional.empty(), ENVIADA, ENVIADA)).isInstanceOf(RitmoDeLecciones.Esperar.class);
        assertThat(RitmoDeLecciones.decidir(Optional.empty(), ENVIADA.plus(RitmoDeLecciones.TOPE_SIN_ANTERIOR).plusSeconds(1), ENVIADA))
                .isEqualTo(new RitmoDeLecciones.Enviar());
    }
}
