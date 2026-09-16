package com.renaser.crm.renaser_crm.whatsapp.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Reconocimiento de los botones de {@code confirmacion_registro}.
 *
 * <p>El caso que motiva todo esto: <b>Meta borra el guion bajo del texto visible de un botón de
 * respuesta rápida</b>. Se escribe {@code NO_PODRE} en el editor de plantillas y se guarda
 * {@code NOPODRE}, que es lo que después llega como {@code button.payload}. Con comparación
 * estricta ese botón no hacía nada y no dejaba ni un error en el log.
 */
class BotonIdTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "NO_PODRE",   // lo que dice el contrato
            "NOPODRE",    // lo que Meta guarda de verdad al quitar el guion bajo
            "No podré",   // el texto legible que sí puede llevar el botón
            "NO PODRÉ",
            "no_podre",
            "  No Podre  "
    })
    @DisplayName("todas las formas del boton de cancelar resuelven al mismo id")
    void reconoceNoPodre(String payload) {
        assertThat(BotonId.esNoPodre(payload)).isTrue();
        assertThat(BotonId.esConfirmo(payload)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"CONFIRMO", "Confirmo", "confirmo", " CONFIRMO "})
    @DisplayName("todas las formas del boton de confirmar resuelven al mismo id")
    void reconoceConfirmo(String payload) {
        assertThat(BotonId.esConfirmo(payload)).isTrue();
        assertThat(BotonId.esNoPodre(payload)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "SI", "CANCELAR", "CONFIRMAR", "NO", "PODRE"})
    @DisplayName("nada parecido cuenta como uno de los dos botones")
    void noConfundeOtrosTextos(String payload) {
        assertThat(BotonId.esConfirmo(payload)).isFalse();
        assertThat(BotonId.esNoPodre(payload)).isFalse();
    }

    @Test
    @DisplayName("un payload nulo no revienta ni cuenta como boton")
    void nuloNoRevienta() {
        assertThat(BotonId.esConfirmo(null)).isFalse();
        assertThat(BotonId.esNoPodre(null)).isFalse();
    }

    @Test
    @DisplayName("normalizar deja solo letras sin tildes en mayusculas")
    void normalizaComoSeEspera() {
        assertThat(BotonId.normalizar("No podré")).isEqualTo("NOPODRE");
        assertThat(BotonId.normalizar("NO_PODRE")).isEqualTo("NOPODRE");
        assertThat(BotonId.normalizar(null)).isEmpty();
    }
}
