package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.renaser.crm.renaser_crm.campanas.aplicacion.FraseDeEntrada;
import org.junit.jupiter.api.Test;

/** R3: cómo se normaliza la frase de entrada y cuándo es demasiado corta. */
class FraseDeEntradaTest {

    @Test
    void laEfectivaEsElSaludoOElPorDefectoDeLaConsola() {
        assertThat(FraseDeEntrada.efectiva("Quiero mi entrada", "Riqueza")).isEqualTo("Quiero mi entrada");
        assertThat(FraseDeEntrada.efectiva(null, "  Riqueza · Mié 16 ")).isEqualTo("Hola, quiero info de Riqueza · Mié 16");
        assertThat(FraseDeEntrada.efectiva("   ", "Riqueza")).isEqualTo("Hola, quiero info de Riqueza");
    }

    @Test
    void normalizaSinMayusculasTildesNiEspaciosDeMas() {
        assertThat(FraseDeEntrada.normalizar("  Quiero   MI  Entrada   Gratis ")).isEqualTo("quiero mi entrada gratis");
        assertThat(FraseDeEntrada.normalizar("Acción ÁÉÍÓÚ ñ")).isEqualTo("accion aeiou n");
        assertThat(FraseDeEntrada.normalizar(null)).isEmpty();
    }

    @Test
    void rechazaLaFraseConMenosDeOchoCaracteresNormalizados() {
        assertThatThrownBy(() -> FraseDeEntrada.exigirLargo("Hola"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("muy corta");
        // Con espacios de más no engaña: normalizada tiene seis.
        assertThatThrownBy(() -> FraseDeEntrada.exigirLargo("   Quiero    "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatCode(() -> FraseDeEntrada.exigirLargo("Quiero mi entrada")).doesNotThrowAnyException();
        assertThatCode(() -> FraseDeEntrada.exigirLargo("12345678")).doesNotThrowAnyException();
    }

    @Test
    void sinFraseNoSeValida() {
        assertThatCode(() -> FraseDeEntrada.exigirLargo(null)).doesNotThrowAnyException();
        assertThatCode(() -> FraseDeEntrada.exigirLargo("   ")).doesNotThrowAnyException();
    }
}
