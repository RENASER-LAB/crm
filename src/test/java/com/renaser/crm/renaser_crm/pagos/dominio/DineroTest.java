package com.renaser.crm.renaser_crm.pagos.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

class DineroTest {

    @Test
    void siempreQuedaConDosDecimalesYSeComparaPorValor() {
        assertThat(Dinero.soles("30")).isEqualTo(Dinero.soles("30.00"));
        assertThat(Dinero.soles("30").monto()).isEqualByComparingTo(new BigDecimal("30.00"));
        assertThat(Dinero.soles("30").monto().scale()).isEqualTo(2);
        assertThat(Dinero.soles("80.5")).hasToString("PEN 80.50");
    }

    @Test
    void nuncaRedondeaEnSilencio() {
        assertThatThrownBy(() -> Dinero.soles("30.005")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("dos decimales");
    }

    @Test
    void ceroONegativoNoEsUnMonto() {
        assertThatThrownBy(() -> Dinero.soles("0")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Dinero.soles("-1")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void elMismoNumeroEnOtraMonedaNoEsIgual() {
        Dinero soles = Dinero.soles("30.00");
        Dinero dolares = Dinero.de("30.00", "USD");

        assertThat(soles).isNotEqualTo(dolares);
        assertThat(soles.mismaMoneda(dolares)).isFalse();
    }
}
