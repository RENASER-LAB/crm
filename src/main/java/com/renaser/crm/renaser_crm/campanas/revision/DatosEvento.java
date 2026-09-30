package com.renaser.crm.renaser_crm.campanas.revision;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Lo que el CRM dice del evento: contra esto se revisa el HTML (constitución V). */
public record DatosEvento(UUID eventoId, String slug, String nombre, String sede, String direccion,
                          ZoneId zona, List<Dia> dias) {

    public record Dia(UUID id, LocalDate fecha, LocalTime inicio, LocalTime fin) {
    }

    public Optional<Dia> dia(LocalDate fecha) {
        return dias.stream().filter(d -> d.fecha().equals(fecha)).findFirst();
    }
}
