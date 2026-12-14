package com.renaser.crm.renaser_crm.redes.analisis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;

/**
 * V79 (spec 050) sobre H2: las restricciones que el plan promete caen aquí antes que en producción. Con
 * {@code TEST_CRM_JDBC_URL} corre sobre PostgreSQL, que es la prueba de que sirve en los dos motores.
 */
class MigracionAnalisisIT extends PruebaDeIntegracion {

    private Timestamp ahora;

    @BeforeEach
    void preparar() {
        ahora = Timestamp.from(Instant.parse("2026-12-14T15:00:00Z"));
    }

    private int lectura(String estado, Boolean enCurso) {
        return jdbc.sql("insert into crm.analisis_lectura (id, inicio, estado, origen, en_curso)"
                + " values (:id, :ahora, :estado, 'PROGRAMADA', :enCurso)")
                .param("id", UUID.randomUUID()).param("ahora", ahora).param("estado", estado)
                .param("enCurso", enCurso, java.sql.Types.BOOLEAN).update();
    }

    private void cuenta(String red, String id) {
        jdbc.sql("insert into crm.analisis_cuenta (red, cuenta_id, nombre) values (:red, :id, 'Cuenta')")
                .param("red", red).param("id", id).update();
    }

    private void publicacion(String id) {
        jdbc.sql("insert into crm.analisis_publicacion (red, cuenta_id, publicacion_id, formato, tipo, publicada_en, visto_en)"
                + " values ('INSTAGRAM', 'c1', :id, 'VIDEO', 'REEL', :ahora, :ahora)")
                .param("id", id).param("ahora", ahora).update();
    }

    @Test
    @DisplayName("nunca corren dos lecturas a la vez, pero puede haber todas las terminadas que haga falta")
    void unaSolaEnCurso() {
        lectura("EN_CURSO", true);
        assertThatThrownBy(() -> lectura("EN_CURSO", true)).isInstanceOf(DataIntegrityViolationException.class);

        lectura("COMPLETA", null);
        lectura("COMPLETA", null);
        lectura("PARCIAL", null);
        assertThat(jdbc.sql("select count(*) from crm.analisis_lectura").query(Long.class).single()).isEqualTo(4);
    }

    @Test
    @DisplayName("«en_curso» y «estado» no pueden decir cosas distintas")
    void enCursoCoincideConElEstado() {
        assertThatThrownBy(() -> lectura("COMPLETA", true)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> lectura("EN_CURSO", null)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> lectura("EN_CURSO", false)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("la cifra que Meta no dio queda nula, y una cifra por publicación y día")
    void unaFilaPorDiaYCifrasNulas() {
        cuenta("INSTAGRAM", "c1");
        publicacion("p1");
        String insertar = "insert into crm.analisis_foto_publicacion (red, cuenta_id, publicacion_id, dia, alcance, tomada_en)"
                + " values ('INSTAGRAM', 'c1', 'p1', :dia, null, :ahora)";
        jdbc.sql(insertar).param("dia", LocalDate.parse("2026-12-14")).param("ahora", ahora).update();
        jdbc.sql(insertar).param("dia", LocalDate.parse("2026-12-15")).param("ahora", ahora).update();

        assertThatThrownBy(() -> jdbc.sql(insertar).param("dia", LocalDate.parse("2026-12-14")).param("ahora", ahora).update())
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.sql("select count(*) from crm.analisis_foto_publicacion where alcance is null")
                .query(Long.class).single()).isEqualTo(2);
    }

    @Test
    @DisplayName("una publicación o una foto sin su cuenta no entra, y la red solo es INSTAGRAM o FACEBOOK")
    void clavesAjenasYRedes() {
        assertThatThrownBy(() -> publicacion("huerfana")).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> cuenta("TIKTOK", "x")).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("la explicación solo acepta los estados y los periodos del contrato")
    void explicacion() {
        String insertar = "insert into crm.analisis_explicacion (id, red, cuenta_id, formato, dias, estado, huella, publicaciones,"
                + " pedido, creada_en) values (:id, 'INSTAGRAM', 'c1', :formato, :dias, :estado, 'h', 8, '{}', :ahora)";
        jdbc.sql(insertar).param("id", UUID.randomUUID()).param("formato", "FLYER").param("dias", 90)
                .param("estado", "PENDIENTE").param("ahora", ahora).update();

        assertThatThrownBy(() -> jdbc.sql(insertar).param("id", UUID.randomUUID()).param("formato", "FLYER").param("dias", 7)
                .param("estado", "PENDIENTE").param("ahora", ahora).update()).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.sql(insertar).param("id", UUID.randomUUID()).param("formato", "FLYER").param("dias", 90)
                .param("estado", "ENVIADA").param("ahora", ahora).update()).isInstanceOf(DataIntegrityViolationException.class);
    }
}
