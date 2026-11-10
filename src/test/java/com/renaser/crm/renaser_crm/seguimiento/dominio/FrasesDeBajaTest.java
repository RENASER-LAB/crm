package com.renaser.crm.renaser_crm.seguimiento.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** La regla determinista del «no me escriban» inequívoco (spec 031, decisión del 11/11/2026). */
class FrasesDeBajaTest {

    @ParameterizedTest
    @ValueSource(strings = {"No me escriban más por favor", "NO ME ESCRIBAN", "no me escribas", "Ya no quiero mensajes",
            "No quiero que me escriban", "BÓRRENME de su lista", "borrame", "stop", "Stop.", "Dame de baja",
            "denme de baja por favor", "Quiero darme de baja", "no me manden mensajes!!!", "Hola, no me escriban más, gracias"})
    @DisplayName("frases inequívocas: cuentan, sin importar tildes, mayúsculas ni signos")
    void positivos(String mensaje) {
        assertThat(FrasesDeBaja.esInequivoca(mensaje)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"No me escriban más tarde, ahora estoy ocupado", "no me escribas ahora, luego hablamos",
            "Escríbanme mañana", "Quiero saber cuánto cuesta", "No puedo ese día", "bus stop está cerca", "stop por favor espere",
            "Ya pagué por Yape", "", "   "})
    @DisplayName("lo dudoso o con aplazamiento no cuenta: «más tarde» pide esperar, no la baja")
    void negativos(String mensaje) {
        assertThat(FrasesDeBaja.esInequivoca(mensaje)).isFalse();
    }

    @Test
    @DisplayName("alguno de varios mensajes basta")
    void variosMensajes() {
        assertThat(FrasesDeBaja.algunaEs(List.of("Hola", "No me escriban más"))).isTrue();
        assertThat(FrasesDeBaja.algunaEs(List.of("Hola", "Gracias"))).isFalse();
    }
}
