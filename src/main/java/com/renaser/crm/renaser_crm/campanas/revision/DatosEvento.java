package com.renaser.crm.renaser_crm.campanas.revision;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.Set;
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
 * @param diasCampana todas las fechas de la campaña (V18, {@code campana_dia}); incluye
 *                    {@code diaCampana}. Vacío si la campaña es de todo el evento.
 */
public record DatosEvento(UUID eventoId, String slug, String nombre, String sede, String direccion,
                          ZoneId zona, List<Dia> dias, UUID diaCampana, Set<UUID> diasCampana) {

    /** @param sede dónde es ese día, ya resuelta (la suya o la del evento); ídem {@code direccion} */
    public record Dia(UUID id, LocalDate fecha, LocalTime inicio, LocalTime fin, String sede, String direccion) {

        public Dia(UUID id, LocalDate fecha, LocalTime inicio, LocalTime fin) {
            this(id, fecha, inicio, fin, null, null);
        }
    }

    /** Sin campaña: la forma de antes, para quien revisa contra el evento a secas. */
    public DatosEvento(UUID eventoId, String slug, String nombre, String sede, String direccion,
                       ZoneId zona, List<Dia> dias) {
        this(eventoId, slug, nombre, sede, direccion, zona, dias, null, Set.of());
    }

    public DatosEvento(UUID eventoId, String slug, String nombre, String sede, String direccion,
                       ZoneId zona, List<Dia> dias, UUID diaCampana) {
        this(eventoId, slug, nombre, sede, direccion, zona, dias, diaCampana,
                diaCampana == null ? Set.of() : Set.of(diaCampana));
    }

    public DatosEvento conDiaCampana(UUID dia) {
        return conDiasCampana(dia, dia == null ? Set.of() : Set.of(dia));
    }

    /** Una campaña con varias fechas: la sede es la de la primera; las demás no cuentan como «otros días». */
    public DatosEvento conDiasCampana(UUID primero, Set<UUID> todos) {
        UUID dia = primero;
        Optional<Dia> suyo = dia(dia).filter(d -> d.sede() != null || d.direccion() != null);
        return new DatosEvento(eventoId, slug, nombre, suyo.map(Dia::sede).orElse(sede),
                suyo.map(Dia::direccion).orElse(direccion), zona, dias, dia, Set.copyOf(todos));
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

    /** Si ese día es una de las fechas de la campaña. */
    public boolean esDeLaCampana(Dia d) {
        return d.id().equals(diaCampana) || diasCampana.contains(d.id());
    }
}
