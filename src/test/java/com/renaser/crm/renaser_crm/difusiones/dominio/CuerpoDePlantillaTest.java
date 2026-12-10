package com.renaser.crm.renaser_crm.difusiones.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;

class CuerpoDePlantillaTest {

    @Test
    void llenaCadaVariableConSuValor() {
        assertThat(CuerpoDePlantilla.llenar("Hola {{1}}, te esperamos en {{2}}. ¡{{1}}!", Map.of("1", "Ana", "2", "el taller")))
                .isEqualTo("Hola Ana, te esperamos en el taller. ¡Ana!");
    }

    @Test
    void unaVariableSinValorQuedaComoEstaParaQueSeVea() {
        assertThat(CuerpoDePlantilla.llenar("Hola {{1}} y {{2}}", Map.of("1", "Ana"))).isEqualTo("Hola Ana y {{2}}");
    }

    @Test
    void unValorConSimbolosDeReemplazoSeCopiaTalCual() {
        assertThat(CuerpoDePlantilla.llenar("Paga {{1}}", Map.of("1", "S/ $30.00 \\ ok"))).isEqualTo("Paga S/ $30.00 \\ ok");
    }

    @Test
    void sinCuerpoNoHayTexto() {
        assertThat(CuerpoDePlantilla.llenar(null, Map.of())).isEmpty();
    }
}
