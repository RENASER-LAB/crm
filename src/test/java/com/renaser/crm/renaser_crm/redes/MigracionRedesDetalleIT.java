package com.renaser.crm.renaser_crm.redes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataIntegrityViolationException;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;

/**
 * La migración de las fichas (specs/008, T012; {@code V28__redes_copia_detalle.sql}, número provisional)
 * sobre H2: la tabla nueva admite las cinco familias de clave y ninguna otra, y {@code redes_copia} de la
 * 006 sigue igual.
 */
class MigracionRedesDetalleIT extends PruebaDeIntegracion {

    private static final String DETALLE = "insert into crm.redes_copia_detalle (clave, datos, generado_en) values (:c, '{}', :a)";
    private static final String COPIA = "insert into crm.redes_copia (clave, datos, generado_en) values (:c, '{}', :a)";

    private Timestamp ahora;

    @BeforeEach
    void preparar() {
        ahora = Timestamp.from(reloj.instant());
    }

    private int insertar(String sql, String clave) {
        return jdbc.sql(sql).param("c", clave).param("a", ahora).update();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"paginas", "publicaciones:fb:1234567890", "ficha:ig:17900000000000001",
            "ficha:fb:1234567890_987654321", "resumen:fb:1234567890:30"})
    @DisplayName("las cinco familias de clave de la 008 entran en redes_copia_detalle")
    void familias(String clave) {
        assertThat(insertar(DETALLE, clave)).isEqualTo(1);
        assertThat(jdbc.sql("select datos from crm.redes_copia_detalle where clave = :c").param("c", clave)
                .query(String.class).single()).isEqualTo("{}");
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"cuentas", "resumen:17841400000000000:30", "estado", "ficha:tiktok:1", "pagina"})
    @DisplayName("otra clave no entra: las de la 006 siguen en redes_copia")
    void otrasNo(String clave) {
        assertThatThrownBy(() -> insertar(DETALLE, clave)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("una fila por clave, y sin datos o sin fecha no entra")
    void unaPorClave() {
        insertar(DETALLE, "ficha:ig:1");
        assertThatThrownBy(() -> insertar(DETALLE, "ficha:ig:1")).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.sql("insert into crm.redes_copia_detalle (clave, generado_en) values ('paginas', :a)")
                .param("a", ahora).update()).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.sql("insert into crm.redes_copia_detalle (clave, datos) values ('paginas', '{}')")
                .update()).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("redes_copia no cambió: admite lo de la 006 y sigue rechazando las claves de las fichas")
    void redesCopiaIgual() {
        assertThat(insertar(COPIA, "cuentas")).isEqualTo(1);
        assertThat(insertar(COPIA, "resumen:17841400000000000:30")).isEqualTo(1);

        assertThatThrownBy(() -> insertar(COPIA, "ficha:ig:1")).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertar(COPIA, "paginas")).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertar(COPIA, "publicaciones:fb:1")).isInstanceOf(DataIntegrityViolationException.class);
    }
}
