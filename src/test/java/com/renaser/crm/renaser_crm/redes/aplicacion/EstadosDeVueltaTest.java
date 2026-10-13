package com.renaser.crm.renaser_crm.redes.aplicacion;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.redes.aplicacion.EstadosDeVuelta.EstadoVuelta;

/** El {@code state} de un solo uso del inicio de sesión con TikTok (specs/007, T023, research R2), con un reloj a mano. */
class EstadosDeVueltaTest {

    /** Un reloj que solo avanza cuando la prueba lo pide. */
    static final class RelojAMano extends Clock {
        private Instant ahora = Instant.parse("2026-10-13T15:00:00Z");

        void avanzar(Duration tiempo) {
            ahora = ahora.plus(tiempo);
        }

        @Override
        public Instant instant() {
            return ahora;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zona) {
            return this;
        }
    }

    private final RelojAMano reloj = new RelojAMano();
    private final EstadosDeVuelta estados = new EstadosDeVuelta(reloj);

    @Test
    @DisplayName("un state son 32 bytes aleatorios en base64url, sin relleno, y cada uno es distinto")
    void forma() {
        Set<String> vistos = new HashSet<>();
        for (int i = 0; i < 15; i++) {
            String state = estados.crear("Ana");
            assertThat(state).hasSize(43).matches("[A-Za-z0-9_-]+");
            vistos.add(state);
        }
        assertThat(vistos).hasSize(15);
    }

    @Test
    @DisplayName("consumirlo devuelve quién lo pidió y cuándo, y lo borra: no vale dos veces")
    void unSoloUso() {
        String state = estados.crear("Ana");

        assertThat(estados.consumir(state)).contains(new EstadoVuelta("Ana", reloj.instant()));
        assertThat(estados.consumir(state)).isEmpty();
        assertThat(estados.guardados()).isZero();
    }

    @Test
    @DisplayName("uno que el CRM no creó, vacío o nulo, no vale")
    void inventado() {
        estados.crear("Ana");

        assertThat(estados.consumir("inventado")).isEmpty();
        assertThat(estados.consumir("")).isEmpty();
        assertThat(estados.consumir(null)).isEmpty();
        assertThat(estados.guardados()).isEqualTo(1);
    }

    @Test
    @DisplayName("vive 10 minutos: a los 9:59 vale; a los 10:00, no, y aun así se borra")
    void diezMinutos() {
        String vale = estados.crear("Ana");
        String caduca = estados.crear("Luis");

        reloj.avanzar(Duration.ofMinutes(10).minusSeconds(1));
        assertThat(estados.consumir(vale)).isPresent();

        reloj.avanzar(Duration.ofSeconds(1));
        assertThat(estados.consumir(caduca)).isEmpty();
        assertThat(estados.guardados()).isZero();
    }

    @Test
    @DisplayName("como mucho 20 a la vez: al crear se borran los caducados y, si no cabe, el más viejo")
    void maximoVeinte() {
        List<String> creados = new ArrayList<>();
        for (int i = 0; i < EstadosDeVuelta.MAXIMO; i++) creados.add(estados.crear("persona-" + i));
        assertThat(estados.guardados()).isEqualTo(20);

        String nuevo = estados.crear("otra");

        assertThat(estados.guardados()).isEqualTo(20);
        assertThat(estados.consumir(creados.getFirst())).as("el más viejo se fue").isEmpty();
        assertThat(estados.consumir(creados.get(1))).isPresent();
        assertThat(estados.consumir(nuevo)).isPresent();

        reloj.avanzar(Duration.ofMinutes(11));
        estados.crear("tarde");
        assertThat(estados.guardados()).as("los caducados se borran al crear").isEqualTo(1);
    }

    @Test
    @DisplayName("el texto no enseña ningún state")
    void sinStatesEnElTexto() {
        String state = estados.crear("Ana");

        assertThat(estados.toString()).doesNotContain(state).doesNotContain("Ana");
    }
}
