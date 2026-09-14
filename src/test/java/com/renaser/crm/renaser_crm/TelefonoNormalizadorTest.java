package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.renaser.crm.renaser_crm.shared.TelefonoInvalidoException;
import com.renaser.crm.renaser_crm.shared.TelefonoNormalizador;
import com.renaser.crm.renaser_crm.shared.Telefonos;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Normalización a E.164 con Perú por defecto. */
class TelefonoNormalizadorTest {

    private final TelefonoNormalizador normalizador = new TelefonoNormalizador();

    @ParameterizedTest
    @CsvSource({
            "+51999888777, +51999888777",
            "51999888777,  +51999888777",
            "999888777,    +51999888777",
            "0999888777,   +51999888777",
            "999 888 777,  +51999888777",
            "999-888-777,  +51999888777",
            "(+51) 999 888 777, +51999888777",
            "+51 999.888.777,   +51999888777",
            "0051999888777,     +51999888777",
            "51 999888777,      +51999888777",
            "054123456,         +5154123456",
            "+14155552671,      +14155552671"
    })
    void normalizaFormatosPeruanos(String crudo, String esperado) {
        assertThat(normalizador.normalizar(crudo)).isEqualTo(esperado);
    }

    /** 8 dígitos que no empiezan en 9 son fijo peruano; el resto no pasa. */
    @ParameterizedTest
    @ValueSource(strings = {"123", "abc", "8998887770000000", "99988877", "9998887"})
    void rechazaLoQueNoEsUnTelefono(String crudo) {
        assertThatThrownBy(() -> normalizador.normalizar(crudo))
                .isInstanceOf(TelefonoInvalidoException.class);
    }

    @Test
    void rechazaVacio() {
        assertThatThrownBy(() -> normalizador.normalizar("  "))
                .isInstanceOf(TelefonoInvalidoException.class);
    }

    @Test
    void esIdempotente() {
        String una = normalizador.normalizar("999888777");
        assertThat(normalizador.normalizar(una)).isEqualTo(una);
    }

    @Test
    void enmascaraConElFormatoDelContrato() {
        assertThat(Telefonos.enmascarar("+51999888777")).isEqualTo("+51 9** *** 777");
    }
}
