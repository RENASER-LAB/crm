package com.renaser.crm.renaser_crm.api.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * El periodo de Inicio (specs/004, data-model.md): una ventana que acaba hoy, en días de Lima,
 * y el bloque igual justo antes para comparar. No es la semana ni el mes de calendario: así un
 * lunes la comparación no se queda en un día suelto (entrevista de T018).
 */
public enum PanelPeriodo {
    SEMANA(7),
    MES(30);

    private final int dias;

    PanelPeriodo(int dias) {
        this.dias = dias;
    }

    /** Los últimos {@code dias} días, contando hoy. */
    public Rango actual(LocalDate hoy) {
        return new Rango(hoy.minusDays(dias - 1L), hoy);
    }

    /** Los {@code dias} días anteriores a {@link #actual}. */
    public Rango anterior(LocalDate hoy) {
        LocalDate desde = actual(hoy).desde();
        return new Rango(desde.minusDays(dias), desde.minusDays(1));
    }

    /** Días de Lima, los dos incluidos. Para consultar se pasa a instantes {@code [inicio, fin)}. */
    public record Rango(LocalDate desde, LocalDate hasta) {

        public Instant inicio(ZoneId zona) {
            return desde.atStartOfDay(zona).toInstant();
        }

        public Instant fin(ZoneId zona) {
            return hasta.plusDays(1).atStartOfDay(zona).toInstant();
        }
    }
}
