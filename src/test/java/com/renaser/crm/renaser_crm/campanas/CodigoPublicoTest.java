package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.renaser.crm.renaser_crm.campanas.dominio.CodigoPublico;
import com.renaser.crm.renaser_crm.shared.ports.OrigenDelContacto;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class CodigoPublicoTest {

    @Test
    @DisplayName("8 caracteres de Crockford base32, sin i, l, o ni u, y sin repetirse en 2.000")
    void forma() {
        Set<String> vistos = new HashSet<>();
        for (int i = 0; i < 2_000; i++) {
            String c = CodigoPublico.nuevo(vistos::contains);
            assertThat(CodigoPublico.valido(c)).isTrue();
            assertThat(c).doesNotContainPattern("[ilou]");
            vistos.add(c);
        }
        assertThat(vistos).hasSize(2_000);
    }

    @Test
    @DisplayName("si todos chocan, falla en vez de repetir")
    void agotado() {
        assertThatThrownBy(() -> CodigoPublico.nuevo(c -> true)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("el codigo que genera es el que reconoce el bot en (c:…)")
    void reconociblePorElBot() {
        String c = CodigoPublico.nuevo(x -> false);
        assertThat(OrigenDelContacto.codigoEn("Hola, quiero info de Riqueza (c:" + c.toUpperCase() + ")"))
                .contains(c);
        assertThat(OrigenDelContacto.codigoEn("Hola, quiero mi entrada (renaser-riqueza-16)")).isEmpty();
    }
}
