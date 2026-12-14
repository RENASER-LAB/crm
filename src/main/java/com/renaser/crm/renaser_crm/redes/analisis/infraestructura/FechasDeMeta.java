package com.renaser.crm.renaser_crm.redes.analisis.infraestructura;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;

/** Meta escribe las fechas como {@code 2026-10-01T12:00:00+0000}, sin los dos puntos del ISO. */
final class FechasDeMeta {

    private static final DateTimeFormatter FECHA_META = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssZ");

    private FechasDeMeta() {
    }

    /** Nulo si no hay fecha o no se entiende. */
    static Instant instante(String fecha) {
        if (fecha == null) return null;
        try {
            return OffsetDateTime.parse(fecha, FECHA_META).toInstant();
        } catch (RuntimeException e) {
            try {
                return OffsetDateTime.parse(fecha).toInstant();
            } catch (RuntimeException otra) {
                return null;
            }
        }
    }
}
