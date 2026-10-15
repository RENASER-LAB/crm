package com.renaser.crm.renaser_crm.recorridos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.campanas.dominio.CodigosCampana;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.sql.Timestamp;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * V38 y V38.1 (spec 012, data-model.md) aplicadas por Flyway: unicidades y checks que garantiza la propia base, y,
 * solo en Postgres (ensayo en 15435), los triggers de inmutabilidad.
 */
class EsquemaRecorridosTest extends PruebaDeIntegracion {
    @Autowired CodigosCampana codigos;

    @AfterEach
    void limpiar() {
        LimpiaRecorridos.todo(jdbc);
    }

    private UUID campana(String slug) {
        UUID id = Uuid7.nuevo();
        Timestamp t = Timestamp.from(reloj.instant());
        jdbc.sql("insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en)"
                + " values (?, ?, ?, ?, 'ACTIVA', 'test', ?, ?)")
                .params(id, crearEvento(slug, 0, 3).getId(), "C " + id, codigos.nuevo(), t, t).update();
        return id;
    }

    private UUID flujo(UUID campana, String tipo) {
        UUID id = Uuid7.nuevo();
        Timestamp t = Timestamp.from(reloj.instant());
        jdbc.sql("insert into crm.recorrido_flujo (id, campana_id, tipo, creado_por, creado_en, actualizado_en)"
                + " values (?, ?, ?, 'test', ?, ?)").params(id, campana, tipo, t, t).update();
        return id;
    }

    private UUID version(UUID flujo, int numero) {
        UUID id = Uuid7.nuevo();
        jdbc.sql("insert into crm.recorrido_version (id, flujo_id, numero, definicion, huella, aprobada_por, aprobada_en)"
                + " values (?, ?, ?, '{}', ?, 'test', ?)")
                .params(id, flujo, numero, "a".repeat(64), Timestamp.from(reloj.instant())).update();
        return id;
    }

    @Test
    @DisplayName("un flujo por campaña, de tipo GRATUITO o PAGADO, con versiones numeradas sin repetir")
    void unicidades() {
        UUID c = campana("v38-flujo");
        UUID f = flujo(c, "GRATUITO");
        assertThatThrownBy(() -> flujo(c, "PAGADO")).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> flujo(campana("v38-tipo"), "PROGRAMA")).isInstanceOf(DataIntegrityViolationException.class);

        version(f, 1);
        version(f, 2);
        assertThatThrownBy(() -> version(f, 2)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> version(f, 0)).isInstanceOf(DataIntegrityViolationException.class);
        // El puntero solo acepta una versión que existe.
        assertThatThrownBy(() -> jdbc.sql("update crm.recorrido_flujo set version_vigente_id = ? where id = ?")
                .params(UUID.randomUUID(), f).update()).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("la auditoría solo admite acciones conocidas y el motivo hasta 300 caracteres")
    void auditoria() {
        UUID f = flujo(campana("v38-auditoria"), "PAGADO");
        String sql = "insert into crm.recorrido_auditoria (id, flujo_id, accion, actor, motivo, en) values (?, ?, ?, 'ana', ?, ?)";
        Timestamp t = Timestamp.from(reloj.instant());
        jdbc.sql(sql).params(Uuid7.nuevo(), f, "PUBLICADA", "listo", t).update();
        assertThatThrownBy(() -> jdbc.sql(sql).params(Uuid7.nuevo(), f, "BORRADA", null, t).update())
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.sql(sql).params(Uuid7.nuevo(), f, "RETIRADA", "x".repeat(301), t).update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("la proyección por persona deduplica por el último evento")
    void proyeccion() {
        UUID c = campana("v38-persona");
        String sql = "insert into crm.recorrido_persona (recorrido_id, campana_id, conversacion_id, version, paso,"
                + " estado_canonico, abierto, actualizado_en, ultimo_evento_id) values (?, ?, ?, 1, 'bienvenida', 'INTERES', true, ?, ?)";
        UUID evento = Uuid7.nuevo();
        Timestamp t = Timestamp.from(reloj.instant());
        jdbc.sql(sql).params(Uuid7.nuevo(), c, Uuid7.nuevo(), t, evento).update();
        assertThatThrownBy(() -> jdbc.sql(sql).params(Uuid7.nuevo(), c, Uuid7.nuevo(), t, evento).update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("en Postgres, una versión publicada no se modifica ni se borra, salvo el puntero; la auditoría es de solo inserción")
    void inmutables() {
        assumeTrue(LimpiaRecorridos.postgres(jdbc), "los triggers son de PostgreSQL (ensayo en 15435)");
        UUID f = flujo(campana("v38-inmutable"), "GRATUITO");
        UUID v = version(f, 1);
        jdbc.sql("update crm.recorrido_flujo set version_vigente_id = ? where id = ?").params(v, f).update();

        assertThatThrownBy(() -> jdbc.sql("update crm.recorrido_version set definicion = '{\"x\":1}' where id = ?")
                .param(v).update()).hasMessageContaining("recorrido_version_inmutable");
        assertThatThrownBy(() -> jdbc.sql("update crm.recorrido_version set motivo = 'otro' where id = ?")
                .param(v).update()).hasMessageContaining("recorrido_version_inmutable");
        assertThatThrownBy(() -> jdbc.sql("delete from crm.recorrido_version where id = ?").param(v).update())
                .hasMessageContaining("recorrido_version_inmutable");

        UUID a = Uuid7.nuevo();
        jdbc.sql("insert into crm.recorrido_auditoria (id, flujo_id, accion, actor, en) values (?, ?, 'PUBLICADA', 'ana', ?)")
                .params(a, f, Timestamp.from(reloj.instant())).update();
        assertThatThrownBy(() -> jdbc.sql("update crm.recorrido_auditoria set actor = 'otra' where id = ?").param(a).update())
                .hasMessageContaining("recorrido_auditoria_solo_insercion");
        assertThatThrownBy(() -> jdbc.sql("delete from crm.recorrido_auditoria where id = ?").param(a).update())
                .hasMessageContaining("recorrido_auditoria_solo_insercion");
        assertThat(jdbc.sql("select count(*) from crm.recorrido_version").query(Long.class).single()).isEqualTo(1);
    }
}
