package com.renaser.crm.renaser_crm.escalamiento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.renaser.crm.renaser_crm.escalamiento.dominio.ReglaDeEscalamiento;
import com.renaser.crm.renaser_crm.escalamiento.dominio.Responsable;
import com.renaser.crm.renaser_crm.escalamiento.dominio.Responsable.Rol;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Spec 042, C-01 (FR-08, FR-09, A-02, A-04): las reglas de la lista de responsables son puras y se validan al entrar. */
class ReglaDeEscalamientoTest {

    private static final UUID NUMERO = UUID.fromString("0192a000-0000-7000-8000-0000000000aa");

    private static Responsable persona(int orden, String telefono, Rol rol) {
        return new Responsable(orden, null, "Persona " + orden, telefono, rol, null, null, true);
    }

    private static ReglaDeEscalamiento regla(int siguiente, int jefe, Responsable... gente) {
        return new ReglaDeEscalamiento(false, siguiente, jefe, List.of(gente));
    }

    @Test
    @DisplayName("una lista ordenada con un jefe es válida y se lee por orden")
    void listaValida() {
        ReglaDeEscalamiento r = regla(5, 15, persona(2, "+51900000002", Rol.JEFE), persona(1, "+51900000001", Rol.RESPONSABLE));
        assertThat(r.responsables()).extracting(Responsable::orden).containsExactly(1, 2);
    }

    @Test
    @DisplayName("los minutos van de 1 a 60 y el jefe espera más que el siguiente")
    void minutos() {
        assertThatThrownBy(() -> regla(0, 15)).hasMessageContaining("minutos");
        assertThatThrownBy(() -> regla(61, 90)).hasMessageContaining("minutos");
        assertThatThrownBy(() -> regla(15, 15)).hasMessageContaining("jefe");
        assertThatThrownBy(() -> regla(10, 5)).hasMessageContaining("jefe");
        assertThat(regla(1, 2).minutosJefe()).isEqualTo(2);
    }

    @Test
    @DisplayName("un teléfono no se repite en la misma lista, pero sí puede estar en la lista de otro número")
    void telefonoUnicoPorLista() {
        assertThatThrownBy(() -> regla(5, 15, persona(1, "+51900000001", Rol.RESPONSABLE), persona(2, "+51900000001", Rol.JEFE)))
                .hasMessageContaining("repite");
        Responsable deOtroNumero = new Responsable(1, NUMERO, "Otra", "+51900000001", Rol.RESPONSABLE, null, null, true);
        assertThat(regla(5, 15, persona(1, "+51900000001", Rol.RESPONSABLE), deOtroNumero).responsables()).hasSize(2);
    }

    @Test
    @DisplayName("el orden no se repite en una lista y a lo más hay un jefe por lista")
    void ordenYJefe() {
        assertThatThrownBy(() -> regla(5, 15, persona(1, "+51900000001", Rol.RESPONSABLE), persona(1, "+51900000002", Rol.RESPONSABLE)))
                .hasMessageContaining("orden");
        assertThatThrownBy(() -> regla(5, 15, persona(1, "+51900000001", Rol.JEFE), persona(2, "+51900000002", Rol.JEFE)))
                .hasMessageContaining("jefe");
    }

    @Test
    @DisplayName("el teléfono llega en E.164 y el nombre no va vacío ni de más de 60")
    void datosDeLaPersona() {
        assertThatThrownBy(() -> persona(1, "999 888 777", Rol.RESPONSABLE)).hasMessageContaining("teléfono");
        assertThatThrownBy(() -> new Responsable(1, null, " ", "+51900000001", Rol.RESPONSABLE, null, null, true)).hasMessageContaining("nombre");
        assertThatThrownBy(() -> new Responsable(1, null, "x".repeat(61), "+51900000001", Rol.RESPONSABLE, null, null, true))
                .hasMessageContaining("nombre");
        assertThatThrownBy(() -> persona(21, "+51900000001", Rol.RESPONSABLE)).hasMessageContaining("orden");
    }

    @Test
    @DisplayName("el silencio de 22:00 a 07:00 cruza la medianoche y pide las dos horas o ninguna")
    void silencio() {
        Responsable duerme = new Responsable(1, null, "Ana", "+51900000001", Rol.RESPONSABLE, LocalTime.of(22, 0), LocalTime.of(7, 0), true);
        assertThat(duerme.silenciada(LocalTime.of(23, 30))).isTrue();
        assertThat(duerme.silenciada(LocalTime.of(2, 0))).isTrue();
        assertThat(duerme.silenciada(LocalTime.of(7, 0))).isFalse();
        assertThat(duerme.silenciada(LocalTime.of(12, 0))).isFalse();
        assertThat(persona(1, "+51900000001", Rol.RESPONSABLE).silenciada(LocalTime.of(3, 0))).isFalse();
        assertThatThrownBy(() -> new Responsable(1, null, "Ana", "+51900000001", Rol.RESPONSABLE, LocalTime.of(22, 0), null, true))
                .hasMessageContaining("silencio");
    }

    @Test
    @DisplayName("hasta 20 personas por lista")
    void tope() {
        Responsable[] veintiuna = new Responsable[21];
        for (int i = 0; i < 21; i++) {
            veintiuna[i] = new Responsable(Math.min(i + 1, 20), null, "P", String.format("+5190000%04d", i), Rol.RESPONSABLE, null, null, true);
        }
        assertThatThrownBy(() -> regla(5, 15, veintiuna)).isInstanceOf(IllegalArgumentException.class);
    }
}
