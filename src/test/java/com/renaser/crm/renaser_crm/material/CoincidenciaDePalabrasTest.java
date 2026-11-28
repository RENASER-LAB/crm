package com.renaser.crm.renaser_crm.material;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.material.dominio.CoincidenciaDePalabras;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Los casos de la coincidencia por palabra clave (spec 040, D-02). El bot tiene el mismo espejo en Python con estos mismos casos
 * ({@code dominio/material.py}): si se cambia uno, se cambia el otro.
 */
class CoincidenciaDePalabrasTest {

    @Test
    @DisplayName("sin tildes ni mayúsculas y por palabra completa")
    void palabraCompleta() {
        assertThat(CoincidenciaDePalabras.coincide("me pasas la ficha del lote", List.of("ficha"))).isTrue();
        assertThat(CoincidenciaDePalabras.coincide("FICHA TÉCNICA, por favor", List.of("ficha tecnica"))).isTrue();
        assertThat(CoincidenciaDePalabras.coincide("la fichaje del equipo", List.of("ficha"))).isFalse();
        assertThat(CoincidenciaDePalabras.coincide("mi prueba ficha", List.of("prueba ficha"))).isTrue();
        assertThat(CoincidenciaDePalabras.coincide("ficha... ¿me la mandas?", List.of("ficha"))).isTrue();
        assertThat(CoincidenciaDePalabras.coincide("hola", List.of("ficha"))).isFalse();
        assertThat(CoincidenciaDePalabras.coincide("", List.of("ficha"))).isFalse();
        assertThat(CoincidenciaDePalabras.coincide("ficha", List.of())).isFalse();
    }

    @Test
    @DisplayName("una palabra de varias palabras exige que vengan enteras y seguidas")
    void variasPalabras() {
        assertThat(CoincidenciaDePalabras.coincide("quiero la ficha tecnica del lote", List.of("ficha tecnica"))).isTrue();
        assertThat(CoincidenciaDePalabras.coincide("la ficha y la tecnica", List.of("ficha tecnica"))).isFalse();
    }

    @Test
    @DisplayName("cuenta las palabras distintas acertadas; limpiar quita repetidas según la comparación")
    void aciertosYLimpieza() {
        assertThat(CoincidenciaDePalabras.aciertos("ficha del lote y precios", List.of("ficha", "lote", "Ficha", "garantía"))).isEqualTo(2);
        assertThat(CoincidenciaDePalabras.limpiar(List.of(" Ficha ", "ficha", "Garantía", "  ", "lote  uno")))
                .containsExactly("Ficha", "Garantía", "lote uno");
    }
}
