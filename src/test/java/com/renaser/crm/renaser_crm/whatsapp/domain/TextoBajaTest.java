package com.renaser.crm.renaser_crm.whatsapp.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TextoBajaTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "baja", "BAJA", "Baja", "BAJA!!!", "  baja  ", "bája", "Baja.",
            "stop", "STOP", "Stop!",
            "no me escribas", "No me escribas, por favor",
            "dar de baja", "quiero dar de baja",
            "darme de baja", "Quiero darme de baja ya"
    })
    @DisplayName("reconoce la baja sin importar mayusculas, tildes ni puntuacion")
    void reconoceLaBaja(String texto) {
        assertThat(TextoBaja.pideBaja(texto)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "trabajaba en la sede",
            "la bajada esta a la derecha",
            "stopover en Lima",
            "a que hora empieza",
            "gracias!",
            ""
    })
    @DisplayName("no da de baja a quien no la pidio: exige frase completa, no subcadena")
    void noConfundeConOtrasPalabras(String texto) {
        assertThat(TextoBaja.pideBaja(texto)).isFalse();
    }

    @org.junit.jupiter.api.Test
    void textoNuloNoPideBaja() {
        assertThat(TextoBaja.pideBaja(null)).isFalse();
    }
}
