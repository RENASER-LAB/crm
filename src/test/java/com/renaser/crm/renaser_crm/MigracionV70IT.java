package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Spec 040, C-01: la migración V70 solo agrega, y sus restricciones hacen lo que el plan dice. */
class MigracionV70IT extends PruebaDeIntegracion {

    private static final UUID MARCA = UUID.fromString("0192a000-0000-7000-8000-000000000001");
    private final Timestamp ahora = Timestamp.from(Instant.parse("2026-11-25T15:00:00Z"));

    private void material(String tipo, String clave, String enlace) {
        jdbc.sql("insert into crm.material (id, marca_id, tipo, nombre, palabras, archivo_clave, enlace_url, creada_en, actualizada_en)"
                + " values (?, ?, ?, 'Pieza', ?, ?, ?, ?, ?)")
                .params(UUID.randomUUID(), MARCA, tipo, new String[] {"ficha"}, clave, enlace, ahora, ahora).update();
    }

    @Test
    @DisplayName("un ENLACE con archivo, o un archivo sin clave, no entran; las formas buenas sí")
    void formaDelMaterial() {
        material("PDF", "marcas/x/material/a.pdf", null);
        material("ENLACE", null, "https://ejemplo.pe/guia");
        assertThatThrownBy(() -> material("ENLACE", "marcas/x/material/a.pdf", "https://ejemplo.pe/guia")).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> material("PDF", null, null)).isInstanceOf(Exception.class);
        assertThat(jdbc.sql("select count(*) from crm.material").query(Long.class).single()).isEqualTo(2);
    }

    private UUID agenda() {
        UUID id = UUID.randomUUID();
        jdbc.sql("insert into crm.agenda (id, marca_id, nombre, responsable, duracion_min, zona, anticipacion_horas, dias_adelante,"
                + " aviso_largo_min, aviso_corto_min, frases, plantillas, textos, creada_en, actualizada_en)"
                + " values (?, ?, 'A', 'R', 30, 'America/Lima', 0, 14, 1440, 60, ?, '{}', '{}', ?, ?)")
                .params(id, MARCA, new String[0], ahora, ahora).update();
        return id;
    }

    private void cita(UUID agenda, String estado, String clave) {
        jdbc.sql("insert into crm.cita (id, agenda_id, telefono_normalizado, inicio, fin, estado, origen, horario_clave, creada_en,"
                + " actualizada_en) values (?, ?, '+51999999001', ?, ?, ?, 'BOT', ?, ?, ?)")
                .params(UUID.randomUUID(), agenda, ahora, ahora, estado, clave, ahora, ahora).update();
    }

    @Test
    @DisplayName("uq_cita_horario rechaza el segundo horario ocupado y admite varios NULL (citas que ya no están AGENDADA)")
    void horarioUnico() {
        UUID agenda = agenda();
        cita(agenda, "AGENDADA", agenda + "|1");
        assertThatThrownBy(() -> cita(agenda, "AGENDADA", agenda + "|1")).isInstanceOf(Exception.class);
        cita(agenda, "CANCELADA", null);
        cita(agenda, "REAGENDADA", null);
        assertThat(jdbc.sql("select count(*) from crm.cita").query(Long.class).single()).isEqualTo(3);
    }

    @Test
    @DisplayName("cliente_marca no repite persona, marca y programa; marca.mensaje_cliente es nula en lo que ya existía")
    void clientesYMarca() {
        jdbc.sql("insert into crm.cliente_marca (id, marca_id, telefono_normalizado, programa, origen, creado_por, creada_en, actualizada_en)"
                + " values (?, ?, '+51999999002', 'Programa', 'MANUAL', 'x', ?, ?)").params(UUID.randomUUID(), MARCA, ahora, ahora).update();
        assertThatThrownBy(() -> jdbc.sql("insert into crm.cliente_marca (id, marca_id, telefono_normalizado, programa, origen,"
                + " creado_por, creada_en, actualizada_en) values (?, ?, '+51999999002', 'Programa', 'IMPORTACION', 'y', ?, ?)")
                .params(UUID.randomUUID(), MARCA, ahora, ahora).update()).isInstanceOf(Exception.class);
        assertThat(jdbc.sql("select count(*) from crm.marca where mensaje_cliente is not null").query(Long.class).single()).isZero();
        assertThat(jdbc.sql("select count(*) from crm.marca").query(Long.class).single()).isEqualTo(4);
    }
}
