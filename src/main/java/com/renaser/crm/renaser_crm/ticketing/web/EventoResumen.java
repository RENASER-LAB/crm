package com.renaser.crm.renaser_crm.ticketing.web;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

public record EventoResumen(UUID id, String slug, String nombre, String sede, String direccion,
                            String mapsUrl, Double lat, Double lng, List<Dia> dias) {

    public record Dia(UUID id, LocalDate fecha, LocalTime inicio, LocalTime fin) {
    }
}
