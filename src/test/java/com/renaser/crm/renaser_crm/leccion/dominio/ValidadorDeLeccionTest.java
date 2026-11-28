package com.renaser.crm.renaser_crm.leccion.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Spec 044, G5, C-07: lo que vale y lo que no vale en una lección. Sin pregunta no se guarda. */
class ValidadorDeLeccionTest {

    private static Map<String, String> errores(int orden, int dias, LocalTime hora, String titulo, List<String> redacciones, String pregunta) {
        return ValidadorDeLeccion.errores(orden, dias, hora, titulo, redacciones, pregunta);
    }

    private static Map<String, String> valida(String pregunta) {
        return errores(1, 0, LocalTime.of(9, 0), "Clase 1", List.of("Hola, esta es la clase"), pregunta);
    }

    @Test
    @DisplayName("una lección con pregunta que termina en «?» vale")
    void valida() {
        assertThat(valida("¿Qué fue lo que más te sirvió?")).isEmpty();
    }

    @Test
    @DisplayName("sin pregunta no vale; sin el signo final tampoco; en blanco tampoco")
    void sinPregunta() {
        assertThat(valida(null)).containsKey("pregunta");
        assertThat(valida("   ")).containsKey("pregunta");
        assertThat(valida("Cuéntame qué aprendiste")).containsKey("pregunta");
        assertThat(valida("¿Qué aprendiste?  ")).isEmpty();
    }

    @Test
    @DisplayName("la pregunta pasa de 200 letras o es muy corta")
    void largoDeLaPregunta() {
        assertThat(valida("a".repeat(199) + "?")).isEmpty();
        assertThat(valida("a".repeat(200) + "?")).containsKey("pregunta");
        assertThat(valida("?")).containsKey("pregunta");
    }

    @Test
    @DisplayName("el orden va de 1 a 30 y los días de 0 a 120")
    void ordenYDias() {
        assertThat(errores(0, 0, LocalTime.NOON, "t", List.of("a"), "¿a?")).containsKey("orden");
        assertThat(errores(31, 0, LocalTime.NOON, "t", List.of("a"), "¿a?")).containsKey("orden");
        assertThat(errores(30, 120, LocalTime.NOON, "t", List.of("a"), "¿a?")).isEmpty();
        assertThat(errores(1, 121, LocalTime.NOON, "t", List.of("a"), "¿a?")).containsKey("dia");
        assertThat(errores(1, -1, LocalTime.NOON, "t", List.of("a"), "¿a?")).containsKey("dia");
        assertThat(errores(1, 0, null, "t", List.of("a"), "¿a?")).containsKey("hora");
    }

    @Test
    @DisplayName("de 1 a 3 redacciones y un título de hasta 80 letras")
    void redaccionesYTitulo() {
        assertThat(errores(1, 0, LocalTime.NOON, "t", List.of(), "¿a?")).containsKey("redacciones");
        assertThat(errores(1, 0, LocalTime.NOON, "t", List.of("a", "b", "c", "d"), "¿a?")).containsKey("redacciones");
        assertThat(errores(1, 0, LocalTime.NOON, "t", List.of(" "), "¿a?")).containsKey("redacciones");
        assertThat(errores(1, 0, LocalTime.NOON, "", List.of("a"), "¿a?")).containsKey("titulo");
        assertThat(errores(1, 0, LocalTime.NOON, "t".repeat(81), List.of("a"), "¿a?")).containsKey("titulo");
    }

    @Test
    @DisplayName("la pieza admite audio, video, PDF o imagen; un enlace no")
    void tiposDePieza() {
        for (String tipo : List.of("AUDIO", "VIDEO", "PDF", "IMAGEN")) {
            assertThat(ValidadorDeLeccion.piezaValida(tipo)).as(tipo).isTrue();
        }
        assertThat(ValidadorDeLeccion.piezaValida("ENLACE")).isFalse();
        assertThat(UUID.randomUUID()).isNotNull();
    }
}
