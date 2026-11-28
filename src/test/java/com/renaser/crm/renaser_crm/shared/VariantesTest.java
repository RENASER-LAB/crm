package com.renaser.crm.renaser_crm.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Spec 044, G9, C-01: la elección de variante del CRM es la misma que la del bot (paridad) y reparte parejo. */
class VariantesTest {

    /** Los mismos vectores que {@code conversation-service/tests/unit/test_variantes.py}: calculados con el {@code elegir_variante} del bot. */
    private static final String[] SEMILLAS = {"persona-1", "persona-2", "persona-3", "persona-4", "+51900000001:bienvenida:1",
            "ñandú-ü", "", "a".repeat(100), "x", "y"};
    private static final int[] DE_TRES = {1, 2, 2, 2, 2, 1, 1, 1, 0, 2};
    private static final int[] DE_DOS = {1, 1, 0, 0, 0, 1, 0, 1, 0, 0};

    @Test
    @DisplayName("da el mismo índice que el bot para las mismas semillas, entre 3 y entre 2")
    void paridadConElBot() {
        for (int i = 0; i < SEMILLAS.length; i++) {
            assertThat(Variantes.indice(SEMILLAS[i], 3)).as("3 variantes, semilla %d", i).isEqualTo(DE_TRES[i]);
            assertThat(Variantes.indice(SEMILLAS[i], 2)).as("2 variantes, semilla %d", i).isEqualTo(DE_DOS[i]);
        }
    }

    @Test
    @DisplayName("la misma semilla da siempre el mismo texto")
    void estable() {
        List<String> textos = List.of("uno", "dos", "tres");
        assertThat(Variantes.elegir(textos, "persona-9")).isEqualTo(Variantes.elegir(textos, "persona-9"));
    }

    @Test
    @DisplayName("3 000 semillas reparten entre el 30 % y el 37 % a cada una de 3 variantes")
    void reparteParejo() {
        int[] cuenta = new int[3];
        IntStream.range(0, 3000).forEach(i -> cuenta[Variantes.indice("semilla-" + i, 3)]++);
        for (int c : cuenta) {
            assertThat(c).isBetween(900, 1110);
        }
    }

    @Test
    @DisplayName("una sola redacción se devuelve tal cual y sin redacciones es un error")
    void bordes() {
        assertThat(Variantes.elegir(List.of("única"), "cualquiera")).isEqualTo("única");
        assertThatThrownBy(() -> Variantes.elegir(List.of(), "x")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Variantes.indice("x", 0)).isInstanceOf(IllegalArgumentException.class);
    }
}
