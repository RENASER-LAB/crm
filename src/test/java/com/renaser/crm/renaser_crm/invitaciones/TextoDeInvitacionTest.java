package com.renaser.crm.renaser_crm.invitaciones;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.invitaciones.dominio.TextoDeInvitacion;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

/** T003: el texto de la invitación es el que aprobó Meta (A-02). */
class TextoDeInvitacionTest {

    @Test
    void armaLaPlantillaConSusTresVariables() {
        var t = TextoDeInvitacion.armar("Ana Pérez", "Taller de Respiración", "sáb 28/11 17:00");
        assertThat(t.plantilla()).isEqualTo("invitacion_evento");
        assertThat(t.idioma()).isEqualTo("es");
        assertThat(t.variables()).containsOnly(org.assertj.core.api.Assertions.entry("1", "Ana"),
                org.assertj.core.api.Assertions.entry("2", "Taller de Respiración"),
                org.assertj.core.api.Assertions.entry("3", "sáb 28/11 17:00"));
    }

    @Test
    void elTextoNormalEsElMismoDeLaPlantilla() {
        var t = TextoDeInvitacion.armar("Ana Pérez", "Taller de Respiración", "sáb 28/11 17:00");
        assertThat(t.normal()).isEqualTo("Hola Ana 👋\n\nTe invitamos a *Taller de Respiración*, el sáb 28/11 17:00. "
                + "Nos encantaría verte ahí.\n\n¿Te reservamos un lugar?");
    }

    @Test
    void sinNombreNoDejaLaVariableVacia() {
        assertThat(TextoDeInvitacion.armar("  ", "Taller", "sáb 28/11 17:00").variables().get("1")).isNotBlank();
        assertThat(TextoDeInvitacion.armar(null, "Taller", "sáb 28/11 17:00").normal()).startsWith("Hola amigo(a) 👋");
    }

    @Test
    void elDiaSeDiceComoEnElMensajeDeInteres() {
        assertThat(TextoDeInvitacion.dia(LocalDateTime.of(2026, 11, 28, 17, 0))).isEqualTo("sáb 28/11 17:00");
    }

    @Test
    void unNombreConSaltosDeLineaSeLimpia() {
        assertThat(TextoDeInvitacion.armar("Ana\nPérez", "Taller\t2", "sáb 28/11 17:00").variables())
                .containsEntry("1", "Ana").containsEntry("2", "Taller 2");
    }
}
