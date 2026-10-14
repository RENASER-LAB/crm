package com.renaser.crm.renaser_crm.attendee;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Quién dirige y su rol, en el evento (V36, specs/011). */
class EventoQuienDirigeTest {

    private static Evento evento() {
        return new Evento(UUID.randomUUID(), "riqueza", "Riqueza", null, null, null, -180, 8, "America/Lima",
                Instant.EPOCH);
    }

    @Test
    @DisplayName("un evento de antes no tiene quién dirige y se muestra igual")
    void sinDato() {
        assertThat(evento().getQuienDirige()).isNull();
        assertThat(evento().getQuienDirigeRol()).isNull();
    }

    @Test
    @DisplayName("se guarda limpio; en blanco queda sin dato")
    void seGuarda() {
        Evento e = evento();
        e.definirQuienDirige("  Ana   Torres ", " Coach ");
        assertThat(e.getQuienDirige()).isEqualTo("Ana Torres");
        assertThat(e.getQuienDirigeRol()).isEqualTo("Coach");

        e.definirQuienDirige(" ", "");
        assertThat(e.getQuienDirige()).isNull();
        assertThat(e.getQuienDirigeRol()).isNull();
    }

    @Test
    @DisplayName("de 2 a 120 caracteres; el rol, hasta 80")
    void limites() {
        assertThatThrownBy(() -> evento().definirQuienDirige("A", null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> evento().definirQuienDirige("Ana", "r".repeat(81)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
