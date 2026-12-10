package com.renaser.crm.renaser_crm.difusiones.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ColumnasDeListaTest {

    @Test
    @DisplayName("reconoce las columnas sin importar mayúsculas ni tildes")
    void reconoceSinMayusculasNiTildes() {
        var c = ColumnasDeLista.reconocer(List.of("Nombre", "TELÉFONO", "Aceptó", "Fecha_Aceptación"));

        assertThat(c.telefono()).isEqualTo(1);
        assertThat(c.acepto()).isEqualTo(2);
        assertThat(c.nombre()).isEqualTo(0);
        assertThat(c.fechaAceptacion()).isEqualTo(3);
    }

    @Test
    @DisplayName("acepta los sinónimos de teléfono y de acepto")
    void sinonimos() {
        assertThat(ColumnasDeLista.reconocer(List.of("celular", "acepta")).telefono()).isZero();
        assertThat(ColumnasDeLista.reconocer(List.of("Número", "consentimiento")).acepto()).isEqualTo(1);
        assertThat(ColumnasDeLista.reconocer(List.of("WhatsApp", "acepto")).telefono()).isZero();
    }

    @Test
    @DisplayName("nombre y fecha_aceptacion son opcionales: quedan en -1")
    void opcionales() {
        var c = ColumnasDeLista.reconocer(List.of("telefono", "acepto"));

        assertThat(c.nombre()).isEqualTo(-1);
        assertThat(c.fechaAceptacion()).isEqualTo(-1);
    }

    @Test
    @DisplayName("sin teléfono o sin acepto se rechaza diciendo cuáles faltan")
    void obligatorias() {
        assertThatThrownBy(() -> ColumnasDeLista.reconocer(List.of("nombre", "acepto")))
                .isInstanceOf(ColumnasDeLista.Faltan.class).hasMessageContaining("telefono");
        assertThatThrownBy(() -> ColumnasDeLista.reconocer(List.of("telefono", "nombre")))
                .isInstanceOf(ColumnasDeLista.Faltan.class).hasMessageContaining("acepto");
    }
}
