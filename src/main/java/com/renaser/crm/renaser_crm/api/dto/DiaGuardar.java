package com.renaser.crm.renaser_crm.api.dto;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.time.LocalTime;

/**
 * Un día del evento. {@code sede}, {@code direccion}, {@code mapsUrl}, {@code lat} y {@code lng} son
 * opcionales (V18): si el día trae sede o dirección, es en ese lugar; si no, en el del evento. Las
 * coordenadas salen del enlace de Maps cuando lo hay.
 */
public record DiaGuardar(@NotNull LocalDate fecha, @NotNull LocalTime inicio, @NotNull LocalTime fin,
                         String sede, String direccion, String mapsUrl, Double lat, Double lng) {

    /** Sin lugar propio: la forma de antes de V18. */
    public DiaGuardar(LocalDate fecha, LocalTime inicio, LocalTime fin) {
        this(fecha, inicio, fin, null, null, null, null, null);
    }
}
