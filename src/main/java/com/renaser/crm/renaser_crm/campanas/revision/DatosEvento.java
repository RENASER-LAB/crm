package com.renaser.crm.renaser_crm.campanas.revision;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Lo que el CRM dice del evento: contra esto se revisa el HTML (constitución V).
 *
 * <p>{@code sede} y {@code direccion} son las del evento; con una campaña atada a un día
 * ({@link #conDiaCampana}), las de ese día (el suyo o, si no tiene, el del evento): la landing de
 * una campaña con fecha y sede propias se revisa contra esa sede.
 *
 * @param diaCampana el día al que está atada la campaña de la variante que se revisa, o
 *                   {@code null} si la campaña es de todo el evento. Va aquí y no aparte porque
 *                   los detectores solo reciben esto: así añadir uno no cambia la interfaz.
 */
public record DatosEvento(UUID eventoId, String slug, String nombre, String sede, String direccion,
                          ZoneId zona, List<Dia> dias, UUID diaCampana) {

    /** @param sede dónde es ese día, ya resuelta (la suya o la del evento); ídem {@code direccion} */
    public record Dia(UUID id, LocalDate fecha, LocalTime inicio, LocalTime fin, String sede, String direccion) {

        public Dia(UUID id, LocalDate fecha, LocalTime inicio, LocalTime fin) {
            this(id, fecha, inicio, fin, null, null);
        }
    }

    /** Sin campaña: la forma de antes, para quien revisa contra el evento a secas. */
    public DatosEvento(UUID eventoId, String slug, String nombre, String sede, String direccion,
                       ZoneId zona, List<Dia> dias) {
        this(eventoId, slug, nombre, sede, direccion, zona, dias, null);
    }

    public DatosEvento conDiaCampana(UUID dia) {
        Optional<Dia> suyo = dia(dia).filter(d -> d.sede() != null || d.direccion() != null);
        return new DatosEvento(eventoId, slug, nombre, suyo.map(Dia::sede).orElse(sede),
                suyo.map(Dia::direccion).orElse(direccion), zona, dias, dia);
    }

    public Optional<Dia> dia(LocalDate fecha) {
        return dias.stream().filter(d -> d.fecha().equals(fecha)).findFirst();
    }

    public Optional<Dia> dia(UUID id) {
        return id == null ? Optional.empty() : dias.stream().filter(d -> d.id().equals(id)).findFirst();
    }

    /** El día de la campaña, si lo tiene y sigue siendo del evento. */
    public Optional<Dia> diaDeLaCampana() {
        return dia(diaCampana);
    }
}
