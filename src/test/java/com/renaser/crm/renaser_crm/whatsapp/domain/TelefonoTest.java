package com.renaser.crm.renaser_crm.whatsapp.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class TelefonoTest {

    @Test
    @DisplayName("el numero enmascarado nunca revela el centro")
    void enmascaraElCentro() {
        assertThat(Telefono.enmascarar("+51987654321")).isEqualTo("+51******321");
    }

    @Test
    @DisplayName("un numero corto se enmascara entero en vez de filtrar casi todo")
    void numeroCortoSeOcultaEntero() {
        assertThat(Telefono.enmascarar("+5198")).isEqualTo("*****");
    }

    @Test
    void sinNumeroNoRevientaElLog() {
        assertThat(Telefono.enmascarar(null)).isEqualTo("(sin numero)");
        assertThat(Telefono.enmascarar("")).isEqualTo("(sin numero)");
    }

    @ParameterizedTest
    @CsvSource({
            "51987654321,+51987654321",
            "+51 987 654 321,+51987654321",
            "+51-987-654-321,+51987654321"
    })
    @DisplayName("distintas formas del mismo numero normalizan igual")
    void normalizaAE164(String crudo, String esperado) {
        assertThat(Telefono.normalizar(crudo)).isEqualTo(esperado);
    }

    @Test
    @DisplayName("Graph API exige el destinatario sin '+'")
    void paraProveedorQuitaElMas() {
        assertThat(Telefono.paraProveedor("+51987654321")).isEqualTo("51987654321");
    }
}
