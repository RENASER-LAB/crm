package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Spec 041, C-01: la migración V72 solo agrega, y sus restricciones hacen lo que el plan dice. */
class MigracionV72IT extends PruebaDeIntegracion {

    private static final UUID MARCA = UUID.fromString("0192a000-0000-7000-8000-000000000001");
    private final Timestamp ahora = Timestamp.from(Instant.parse("2026-11-25T15:00:00Z"));

    private void version(int numero, String instrucciones) {
        jdbc.sql("insert into crm.marca_agente_version (id, marca_id, version, instrucciones, textos, creada_por, creada_en)"
                + " values (?, ?, ?, ?, '{}', 'prueba', ?)").params(UUID.randomUUID(), MARCA, numero, instrucciones, ahora).update();
    }

    @Test
    @DisplayName("uq_marca_agente_version rechaza una versión repetida, y una versión de 0 o instrucciones de más de 12 000 no entran")
    void versiones() {
        version(1, "uno");
        version(2, "dos");
        assertThatThrownBy(() -> version(2, "otra vez")).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> version(0, "cero")).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> version(3, "x".repeat(12001))).isInstanceOf(Exception.class);
        version(3, "x".repeat(12000));
        assertThat(jdbc.sql("select count(*) from crm.marca_agente_version").query(Long.class).single()).isEqualTo(3);
    }

    private void calificacion(String telefono, String temperatura, String origen) {
        jdbc.sql("insert into crm.lead_calificacion (marca_id, telefono_normalizado, temperatura, origen, actualizada_en)"
                + " values (?, ?, ?, ?, ?)").params(MARCA, telefono, temperatura, origen, ahora).update();
    }

    @Test
    @DisplayName("lead_calificacion rechaza una temperatura o un origen inválidos y no repite persona y marca")
    void calificacion() {
        calificacion("+51999999101", "TIBIO", "AGENTE");
        calificacion("+51999999102", null, "PANEL");
        assertThatThrownBy(() -> calificacion("+51999999103", "HELADO", "AGENTE")).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> calificacion("+51999999104", "FRIO", "BOT")).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> calificacion("+51999999101", "FRIO", "AGENTE")).isInstanceOf(Exception.class);
        assertThat(jdbc.sql("select count(*) from crm.lead_calificacion").query(Long.class).single()).isEqualTo(2);
    }

    private void documento(String tipo, String titulo, int palabras) {
        jdbc.sql("insert into crm.conocimiento_doc (id, marca_id, tipo, titulo, texto, palabras, creada_en, actualizada_en)"
                + " values (?, ?, ?, ?, 'Texto', ?, ?, ?)")
                .params(UUID.randomUUID(), MARCA, tipo, titulo, new String[palabras], ahora, ahora).update();
    }

    @Test
    @DisplayName("conocimiento_doc: tipo CEREBRO u OBJECION, título de 1 a 120 y hasta 20 palabras; nace activo, sin «siempre» y en la revisión 1")
    void documentos() {
        documento("CEREBRO", "Qué es el taller", 3);
        documento("OBJECION", "Está caro", 20);
        assertThatThrownBy(() -> documento("OTRO", "Tipo malo", 1)).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> documento("CEREBRO", "", 1)).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> documento("CEREBRO", "x".repeat(121), 1)).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> documento("CEREBRO", "Muchas palabras", 21)).isInstanceOf(Exception.class);
        var fila = jdbc.sql("select siempre, activo, revision from crm.conocimiento_doc where titulo = 'Está caro'")
                .query((rs, n) -> new Object[] {rs.getBoolean(1), rs.getBoolean(2), rs.getInt(3)}).single();
        assertThat(fila).containsExactly(false, true, 1);
    }

    @Test
    @DisplayName("lo que ya existía queda intacto: las marcas sin agente_version y las agendas con agente_solo_tras_evento en true")
    void loQueYaExistia() {
        assertThat(jdbc.sql("select count(*) from crm.marca").query(Long.class).single()).isEqualTo(4);
        assertThat(jdbc.sql("select count(*) from crm.marca where agente_version is not null").query(Long.class).single()).isZero();
        UUID agenda = UUID.randomUUID();
        jdbc.sql("insert into crm.agenda (id, marca_id, nombre, responsable, duracion_min, zona, anticipacion_horas, dias_adelante,"
                + " aviso_largo_min, aviso_corto_min, frases, plantillas, textos, creada_en, actualizada_en)"
                + " values (?, ?, 'A', 'R', 30, 'America/Lima', 0, 14, 1440, 60, ?, '{}', '{}', ?, ?)")
                .params(agenda, MARCA, new String[0], ahora, ahora).update();
        assertThat(jdbc.sql("select agente_solo_tras_evento from crm.agenda where id = ?").param(agenda).query(Boolean.class).single()).isTrue();
        assertThat(jdbc.sql("select count(*) from crm.conocimiento_faq").query(Long.class).single()).isGreaterThanOrEqualTo(0);
    }
}
