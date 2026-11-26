package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Spec 042, T00: la migración V73 solo agrega, y sus restricciones hacen lo que el plan dice. */
class MigracionV73IT extends PruebaDeIntegracion {

    private static final UUID MARCA = UUID.fromString("0192a000-0000-7000-8000-000000000001");
    private final Timestamp ahora = Timestamp.from(Instant.parse("2026-11-26T15:00:00Z"));

    private void regla(int siguiente, int jefe) {
        jdbc.sql("insert into crm.escalamiento_regla (marca_id, minutos_siguiente, minutos_jefe, actualizada_en) values (?, ?, ?, ?)")
                .params(MARCA, siguiente, jefe, ahora).update();
    }

    private void responsable(UUID cuenta, int orden, String rol) {
        jdbc.sql("insert into crm.escalamiento_responsable (id, marca_id, cuenta_id, orden, nombre, telefono, rol) values (?, ?, ?, ?, 'Ana', ?, ?)")
                .params(UUID.randomUUID(), MARCA, cuenta, orden, "+5190000000" + orden, rol).update();
    }

    @Test
    @DisplayName("la regla nace apagada y el jefe siempre espera más que el siguiente")
    void reglaApagadaYMinutos() {
        regla(5, 15);
        assertThat(jdbc.sql("select activo from crm.escalamiento_regla").query(Boolean.class).single()).isFalse();
        assertThatThrownBy(() -> regla(15, 5)).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> regla(0, 15)).isInstanceOf(Exception.class);
    }

    @Test
    @DisplayName("el orden es único por marca y número, y el rol es RESPONSABLE o JEFE")
    void ordenYRol() {
        UUID cuenta = UUID.randomUUID();
        responsable(cuenta, 1, "RESPONSABLE");
        responsable(cuenta, 2, "JEFE");
        responsable(null, 1, "RESPONSABLE");
        assertThatThrownBy(() -> responsable(cuenta, 1, "JEFE")).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> responsable(cuenta, 3, "OTRO")).isInstanceOf(Exception.class);
    }
}
