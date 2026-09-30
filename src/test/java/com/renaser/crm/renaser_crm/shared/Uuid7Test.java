package com.renaser.crm.renaser_crm.shared;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class Uuid7Test {

    @Test
    @DisplayName("lleva la version 7 y la variante RFC 9562")
    void versionYVariante() {
        UUID id = Uuid7.nuevo();
        assertThat(id.version()).isEqualTo(7);
        assertThat(id.variant()).isEqualTo(2);
    }

    @Test
    @DisplayName("guarda el milisegundo de creacion y ordena por tiempo")
    void ordenaPorTiempo() {
        UUID antes = Uuid7.nuevo(1_790_000_000_000L);
        UUID despues = Uuid7.nuevo(1_790_000_000_001L);

        assertThat(Uuid7.milisegundosDe(antes)).isEqualTo(1_790_000_000_000L);
        // El orden de uuid en Postgres es por bytes sin signo, igual que en el texto.
        assertThat(antes.toString()).isLessThan(despues.toString());
    }
}
