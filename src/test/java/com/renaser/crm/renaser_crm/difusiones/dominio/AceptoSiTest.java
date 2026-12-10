package com.renaser.crm.renaser_crm.difusiones.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class AceptoSiTest {

    @ParameterizedTest
    @ValueSource(strings = {"sí", "Sí", "SI", "si", "s", "S", "yes", "YES", "x", "X", "1", "verdadero", "VERDADERO", "  sí  "})
    void cuentaComoSi(String valor) {
        assertThat(AceptoSi.es(valor)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"no", "n", "0", "falso", "quizás", "tal vez", "2", "true", "siempre"})
    @NullAndEmptySource
    void todoLoDemasCuentaComoNo(String valor) {
        assertThat(AceptoSi.es(valor)).isFalse();
    }

    @org.junit.jupiter.api.Test
    void unaCeldaEnBlancoCuentaComoNo() {
        assertThat(AceptoSi.es("   ")).isFalse();
    }
}
