package com.renaser.crm.renaser_crm.agente.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Spec 042, C-05 (FR-38): {@code captura_rechazada} y {@code acceso_vip} son textos editables, vacíos por defecto, con las mismas variables y largo. */
class TextosDelAgenteTest {

    @Test
    @DisplayName("los dos textos nuevos existen, nacen vacíos y se guardan con sus variables")
    void nuevosTextos() {
        assertThat(TextosDelAgente.vacios()).containsEntry("captura_rechazada", "").containsEntry("acceso_vip", "");
        Map<String, String> limpios = TextosDelAgente.validar(Map.of("acceso_vip", " Hola {nombre}, este es tu grupo de {marca} ",
                "captura_rechazada", "No pudimos validar tu captura, {nombre}."));
        assertThat(limpios).containsEntry("acceso_vip", "Hola {nombre}, este es tu grupo de {marca}");
    }

    @Test
    @DisplayName("una variable desconocida o un texto de más de 600 caracteres se rechazan también en los nuevos")
    void validaIgual() {
        assertThatThrownBy(() -> TextosDelAgente.validar(Map.of("acceso_vip", "Hola {telefono}")))
                .isInstanceOf(TextosDelAgente.VariableDesconocida.class);
        assertThatThrownBy(() -> TextosDelAgente.validar(Map.of("captura_rechazada", "x".repeat(601))))
                .hasMessageContaining("600");
    }

    @Test
    @DisplayName("los cinco textos de siempre siguen siendo la base de lo que se publica")
    void baseDeSiempre() {
        assertThat(TextosDelAgente.BASICOS).containsExactly("es_asistente", "pase_humano", "sin_dato", "captura_recibida", "respaldo");
    }
}
