package com.renaser.crm.renaser_crm.difusiones.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ValoresDeVariablesTest {

    @Test
    @DisplayName("{nombre} es el primer nombre y un texto fijo queda tal cual")
    void llenaConNombreYTextoFijo() {
        var valores = ValoresDeVariables.de(Map.of("1", "{nombre}", "2", "Taller del sábado"), "hola", 2);

        assertThat(valores.para("Ana Pérez López")).containsEntry("1", "Ana").containsEntry("2", "Taller del sábado");
    }

    @Test
    @DisplayName("sin nombre usa el texto de respaldo")
    void sinNombreUsaElRespaldo() {
        var valores = ValoresDeVariables.de(Map.of("1", "{nombre}"), "hola", 1);

        assertThat(valores.para(null)).containsEntry("1", "hola");
        assertThat(valores.para("   ")).containsEntry("1", "hola");
    }

    @Test
    @DisplayName("el nombre puede ir dentro de un texto más largo")
    void nombreDentroDeUnTexto() {
        var valores = ValoresDeVariables.de(Map.of("1", "Hola {nombre}, bienvenida"), "amiga", 1);

        assertThat(valores.para("Rosa Díaz")).containsEntry("1", "Hola Rosa, bienvenida");
        assertThat(valores.para("")).containsEntry("1", "Hola amiga, bienvenida");
    }

    @Test
    @DisplayName("ninguna variable puede quedar vacía: falta una o está en blanco")
    void ningunaVacia() {
        assertThatThrownBy(() -> ValoresDeVariables.de(Map.of("1", "x"), "hola", 2))
                .isInstanceOf(ValoresDeVariables.Invalidos.class).hasMessageContaining("{{2}}");
        assertThatThrownBy(() -> ValoresDeVariables.de(Map.of("1", "  "), "hola", 1))
                .isInstanceOf(ValoresDeVariables.Invalidos.class).hasMessageContaining("{{1}}");
    }

    @Test
    @DisplayName("usar {nombre} sin texto de respaldo se rechaza")
    void nombreSinRespaldo() {
        assertThatThrownBy(() -> ValoresDeVariables.de(Map.of("1", "{nombre}"), " ", 1))
                .isInstanceOf(ValoresDeVariables.Invalidos.class).hasMessageContaining("respaldo");
    }

    @Test
    @DisplayName("sin variables en la plantilla no hace falta nada")
    void sinVariables() {
        assertThat(ValoresDeVariables.de(Map.of(), null, 0).para("Ana")).isEmpty();
    }

    @Test
    @DisplayName("el valor no lleva saltos de línea ni tabulaciones, que Meta no admite")
    void sinSaltos() {
        var valores = ValoresDeVariables.de(Map.of("1", "uno\ndos\t tres"), "x", 1);

        assertThat(valores.para("Ana")).containsEntry("1", "uno dos tres");
    }
}
