package com.renaser.crm.renaser_crm.intake;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.attendee.Evento;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Cuándo toca el «¿seguimos?» y qué dice, sin base. */
class RecordatorioInscripcionTest {

    private static final Instant AHORA = Instant.parse("2026-09-24T20:00:00Z");

    private final RecordatorioInscripcion recordatorio = new RecordatorioInscripcion(null, null, null, null,
            null, null, null, Clock.systemUTC(), Duration.ofHours(2), Duration.ofHours(1), null);

    private boolean aTiempo(Duration haceQueEscribio) {
        return recordatorio.aTiempo(Optional.of(AHORA.minus(haceQueEscribio)), AHORA);
    }

    @Test
    @DisplayName("toca si calla hace 2 h o mas y a su ventana le queda al menos 1 h")
    void ventanaYSilencio() {
        assertThat(aTiempo(Duration.ofHours(2))).isTrue();
        assertThat(aTiempo(Duration.ofHours(10))).isTrue();
        assertThat(aTiempo(Duration.ofHours(23))).isTrue(); // justo 1 h de margen
    }

    @Test
    @DisplayName("no toca antes del silencio, ni con la ventana por cerrar, ni sin conversacion")
    void noToca() {
        assertThat(aTiempo(Duration.ofMinutes(119))).isFalse();
        assertThat(aTiempo(Duration.ofMinutes(23 * 60 + 1))).isFalse();
        assertThat(aTiempo(Duration.ofHours(30))).isFalse();
        assertThat(recordatorio.aTiempo(Optional.empty(), AHORA)).isFalse();
    }

    @Test
    @DisplayName("dice que falta: el nombre, o el SI, ACEPTO llamandola por su nombre")
    void texto() {
        Evento evento = new Evento(UUID.randomUUID(), "dirige-26", "Dirige tu Vida", "Sede", -16.4, -71.5,
                15, 4, "America/Lima", AHORA);
        InscripcionChat pendiente = new InscripcionChat("+51911222333", evento.getId(), AHORA);

        assertThat(RecordatorioInscripcion.texto(pendiente, evento))
                .isEqualTo("¡Hola! 👋 ¿Seguimos con tu inscripción a *Dirige tu Vida*? Solo me falta tu *nombre y apellido* 🙂");

        pendiente.conNombre("María Pérez", AHORA);
        assertThat(RecordatorioInscripcion.texto(pendiente, evento))
                .isEqualTo("¡Hola, María! 👋 ¿Seguimos con tu inscripción a *Dirige tu Vida*? Solo me falta tu *SÍ, ACEPTO* 🙂");
    }
}
