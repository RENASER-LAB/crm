package com.renaser.crm.renaser_crm.whatsapp.fake;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.whatsapp.plantillas.PlantillasMeta;

/** El Meta de mentira de las plantillas: aprueba tras la espera, rechaza «RECHAZAR», nunca sale a la red. */
class FakePlantillasMetaTest {

    private static final Instant T0 = Instant.parse("2026-10-01T15:00:00Z");

    private static PlantillasMeta.Solicitud solicitud(String nombre, String cuerpo) {
        return new PlantillasMeta.Solicitud(nombre, "es", "UTILITY", cuerpo, List.of("María"), List.of());
    }

    private static PlantillasMeta.Remota de(PlantillasMeta meta, String nombre) {
        return meta.listar().stream().filter(r -> r.nombre().equals(nombre)).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("queda PENDING hasta la espera y en la lectura siguiente pasa a APPROVED")
    void apruebaTrasLaEspera() {
        MutableClock reloj = new MutableClock(T0);
        FakePlantillasMeta meta = new FakePlantillasMeta(Duration.ofSeconds(5), reloj);

        assertThat(meta.crear(solicitud("aviso_uno", "Hola {{1}}, gracias.")).estado()).isEqualTo("PENDING");
        assertThat(de(meta, "aviso_uno").estado()).isEqualTo("PENDING");

        reloj.ahora = T0.plusSeconds(6);
        assertThat(de(meta, "aviso_uno").estado()).isEqualTo("APPROVED");
    }

    @Test
    @DisplayName("un cuerpo con RECHAZAR sale rechazado con motivo")
    void rechaza() {
        FakePlantillasMeta meta = new FakePlantillasMeta(Duration.ZERO, Clock.fixed(T0, ZoneOffset.UTC));
        meta.crear(solicitud("aviso_malo", "Hola {{1}}, RECHAZAR esto."));

        PlantillasMeta.Remota r = de(meta, "aviso_malo");
        assertThat(r.estado()).isEqualTo("REJECTED");
        assertThat(r.motivo()).isEqualTo("INVALID_FORMAT");
    }

    @Test
    @DisplayName("trae sembradas las aprobadas de la cuenta real y no deja repetir un nombre")
    void sembradasYRepetidas() {
        FakePlantillasMeta meta = new FakePlantillasMeta(Duration.ZERO, Clock.fixed(T0, ZoneOffset.UTC));

        PlantillasMeta.Remota entrada = de(meta, "entrada_evento");
        assertThat(entrada.estado()).isEqualTo("APPROVED");
        assertThat(entrada.cabecera()).isEqualTo("IMAGE");
        assertThat(meta.lecturaLocal()).isTrue();
        assertThatThrownBy(() -> meta.crear(solicitud("entrada_evento", "Hola {{1}}, gracias.")))
                .isInstanceOf(PlantillasMeta.PlantillaRechazadaPorMetaException.class);
    }

    private static final class MutableClock extends Clock {
        private Instant ahora;

        private MutableClock(Instant ahora) {
            this.ahora = ahora;
        }

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return ahora;
        }
    }
}
