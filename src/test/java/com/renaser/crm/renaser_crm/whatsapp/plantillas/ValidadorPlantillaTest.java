package com.renaser.crm.renaser_crm.whatsapp.plantillas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.shared.DatoNoProcesableException;

/** Las reglas con las que Meta rechaza una plantilla en el acto, comprobadas antes de mandarla. */
class ValidadorPlantillaTest {

    private static final String CUERPO = "Hola {{1}}, te esperamos en {{2}}. Gracias.";

    private static String validar(String nombre, String categoria, String cuerpo, List<String> ejemplos,
                                  List<String> botones) {
        return ValidadorPlantilla.validar(nombre, categoria, "es", cuerpo, ejemplos, botones);
    }

    private static void rechaza(String nombre, String categoria, String cuerpo, List<String> ejemplos,
                                List<String> botones, String motivo) {
        assertThatThrownBy(() -> validar(nombre, categoria, cuerpo, ejemplos, botones))
                .isInstanceOf(DatoNoProcesableException.class)
                .hasMessageContaining(motivo);
    }

    @Test
    @DisplayName("una plantilla correcta pasa y la categoría sale en el idioma de Meta")
    void correcta() {
        assertThat(validar("aviso_taller", "UTILIDAD", CUERPO, List.of("María", "el Auditorio"),
                List.of("Confirmo", "No podré"))).isEqualTo("UTILITY");
        assertThat(validar("promo_2", "marketing", "Sin variables, solo texto.", List.of(), null))
                .isEqualTo("MARKETING");
    }

    @Test
    @DisplayName("el nombre va en minúsculas y snake_case, hasta 512")
    void nombre() {
        rechaza("Aviso Taller", "UTILIDAD", CUERPO, List.of("a", "b"), null, "minúsculas");
        rechaza("aviso__taller", "UTILIDAD", CUERPO, List.of("a", "b"), null, "minúsculas");
        rechaza("avisó", "UTILIDAD", CUERPO, List.of("a", "b"), null, "minúsculas");
        rechaza("a".repeat(513), "UTILIDAD", CUERPO, List.of("a", "b"), null, "512");
        rechaza(" ", "UTILIDAD", CUERPO, List.of("a", "b"), null, "nombre");
    }

    @Test
    @DisplayName("la categoría es UTILIDAD o MARKETING")
    void categoria() {
        rechaza("aviso", "AUTENTICACION", CUERPO, List.of("a", "b"), null, "UTILIDAD");
        rechaza("aviso", null, CUERPO, List.of("a", "b"), null, "UTILIDAD");
    }

    @Test
    @DisplayName("las variables van en orden, sin saltos y con números")
    void variablesEnOrden() {
        rechaza("aviso", "UTILIDAD", "Hola {{2}}, gracias.", List.of("a"), null, "se esperaba {{1}}");
        rechaza("aviso", "UTILIDAD", "Hola {{1}} y {{3}}, gracias.", List.of("a", "b"), null, "se esperaba {{2}}");
        rechaza("aviso", "UTILIDAD", "Hola {{nombre}}, gracias.", List.of("a"), null, "números");
    }

    @Test
    @DisplayName("una variable no abre ni cierra el cuerpo, ni con un punto detrás")
    void bordes() {
        rechaza("aviso", "UTILIDAD", "{{1}}, te esperamos.", List.of("a"), null, "empezar");
        rechaza("aviso", "UTILIDAD", "Te esperamos en {{1}}.", List.of("a"), null, "terminar");
        rechaza("aviso", "UTILIDAD", "Te esperamos en {{1}}", List.of("a"), null, "terminar");
    }

    @Test
    @DisplayName("dos variables no van pegadas: al menos un signo entre ellas")
    void adyacentes() {
        rechaza("aviso", "UTILIDAD", "Hola {{1}} {{2}} gracias.", List.of("a", "b"), null, "juntas");
        rechaza("aviso", "UTILIDAD", "Hola {{1}}{{2}} gracias.", List.of("a", "b"), null, "juntas");
        assertThat(validar("aviso", "UTILIDAD", "Hola {{1}}, {{2}} gracias.", List.of("a", "b"), null))
                .isEqualTo("UTILITY");
    }

    @Test
    @DisplayName("un ejemplo por variable, ni más ni menos, y sin vacíos")
    void ejemplos() {
        rechaza("aviso", "UTILIDAD", CUERPO, List.of("María"), null, "un ejemplo por variable");
        rechaza("aviso", "UTILIDAD", CUERPO, null, null, "un ejemplo por variable");
        rechaza("aviso", "UTILIDAD", CUERPO, List.of("María", " "), null, "Falta el ejemplo de {{2}}");
    }

    @Test
    @DisplayName("el cuerpo no va vacío ni pasa de 1024 caracteres")
    void cuerpo() {
        rechaza("aviso", "UTILIDAD", " ", List.of(), null, "vacío");
        rechaza("aviso", "UTILIDAD", "a".repeat(1025), List.of(), null, "1024");
    }

    @Test
    @DisplayName("hasta 3 botones de respuesta rápida, de hasta 25 caracteres y distintos")
    void botones() {
        rechaza("aviso", "UTILIDAD", CUERPO, List.of("a", "b"), List.of("1", "2", "3", "4"), "Hasta 3");
        rechaza("aviso", "UTILIDAD", CUERPO, List.of("a", "b"), List.of("x".repeat(26)), "25");
        rechaza("aviso", "UTILIDAD", CUERPO, List.of("a", "b"), List.of("Sí", "sí"), "lo mismo");
        rechaza("aviso", "UTILIDAD", CUERPO, List.of("a", "b"), List.of(""), "sin texto");
    }

    @Test
    @DisplayName("cuenta las variables de una plantilla que llega de Meta")
    void contar() {
        assertThat(ValidadorPlantilla.contarVariables(CUERPO)).isEqualTo(2);
        assertThat(ValidadorPlantilla.contarVariables("Sin variables")).isZero();
        assertThat(ValidadorPlantilla.contarVariables(null)).isZero();
    }
}
