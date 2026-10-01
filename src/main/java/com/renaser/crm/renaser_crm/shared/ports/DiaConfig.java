package com.renaser.crm.renaser_crm.shared.ports;

import java.time.LocalDate;
import java.time.LocalTime;

/**
 * Un día de evento tal como viene del frontmatter de {@code vault/eventos/<slug>.md} o de la base.
 *
 * @param lugar dónde es ese día, ya resuelto; {@code null} si no se sabe (las notas del vault no lo traen)
 */
public record DiaConfig(LocalDate fecha, LocalTime inicio, LocalTime fin, Lugar lugar) {

    public DiaConfig(LocalDate fecha, LocalTime inicio, LocalTime fin) {
        this(fecha, inicio, fin, null);
    }
}
