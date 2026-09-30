package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.campanas.revision.LandingLeida;
import com.renaser.crm.renaser_crm.campanas.revision.LectorLanding;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LectorLandingTest {

    private final LectorLanding lector = new LectorLanding();

    @Test
    @DisplayName("de 900 KB con imagenes queda solo el texto visible, sin base64 ni scripts")
    void soloTextoVisible() {
        LandingLeida leida = lector.leer(Fixtures.landing("verde-v2.html"));

        int caracteres = leida.fragmentos().stream().mapToInt(f -> f.texto().length()).sum();
        assertThat(caracteres).isBetween(1_000, 20_000);
        assertThat(leida.fragmentos()).noneMatch(f -> f.texto().contains("base64") || f.texto().contains("function("));
        assertThat(leida.fragmentos()).anyMatch(f -> f.texto().equals("MIÉ. 16"));
    }

    @Test
    @DisplayName("encuentra el selector de sesion y los campos que usa registro.js")
    void formulario() {
        LandingLeida leida = lector.leer(Fixtures.landing("v8-hero.html"));

        assertThat(leida.opciones()).containsExactly(
                "Riqueza con Propósito — Miércoles 16 de septiembre",
                "Relaciones sin perder tu poder — Jueves 17 de septiembre",
                "Dirige tu Vida — Viernes 18 de septiembre",
                "Poder Creador — Sábado 19 de septiembre");
        assertThat(leida.tieneFormulario()).isTrue();
        assertThat(leida.formulario().faltantes(false)).isEmpty();
        assertThat(leida.listaParaRegistro()).isTrue();
    }

    @Test
    @DisplayName("un HTML sin formulario no esta listo para registrar")
    void sinFormulario() {
        LandingLeida leida = lector.leer("<html><body><h1>Jueves 17</h1></body></html>");

        assertThat(leida.tieneFormulario()).isFalse();
        assertThat(leida.formulario().faltantes(false)).contains("formulario", "sesión (fecha)");
        assertThat(leida.listaParaRegistro()).isFalse();
    }

    @Test
    @DisplayName("un dia partido en etiquetas en linea es un solo fragmento")
    void bloquesNoNodos() {
        LandingLeida leida = lector.leer("<p>Mié. <b>16</b> · <span>7 p. m.</span></p><div>Otra</div>");

        assertThat(leida.fragmentos()).extracting(LandingLeida.Fragmento::texto)
                .containsExactly("Mié. 16 · 7 p. m.", "Otra");
    }
}
