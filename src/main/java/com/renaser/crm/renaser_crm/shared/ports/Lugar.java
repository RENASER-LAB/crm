package com.renaser.crm.renaser_crm.shared.ports;

import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Dónde es algo: la sede de un día o, si el día no tiene la suya, la del evento. Lo resuelve
 * {@code attendee} ({@code LugarDeDia}); quien lo recibe ya no tiene que decidir de dónde sale.
 *
 * @param sede      nombre del lugar («Auditorio Umacollo»)
 * @param direccion calle y número; {@code null} si no se cargó
 * @param mapsUrl   enlace de Google Maps que cargó el equipo
 * @param lat       del pin; {@code null} si no se conoce
 * @param lng       ídem
 * @param enlaceVirtual enlace de la sesión en línea del día (spec 039); {@code null} si no hay
 */
public record Lugar(String sede, String direccion, String mapsUrl, Double lat, Double lng, String enlaceVirtual) {

    public static final Lugar VACIO = new Lugar(null, null, null, null, null, null);

    /** Sin enlace de la sesión: la forma de antes de la spec 039. */
    public Lugar(String sede, String direccion, String mapsUrl, Double lat, Double lng) {
        this(sede, direccion, mapsUrl, lat, lng, null);
    }

    public Lugar conEnlaceVirtual(String enlace) {
        return new Lugar(sede, direccion, mapsUrl, lat, lng, enlace);
    }

    public boolean tieneEnlaceVirtual() {
        return presente(enlaceVirtual);
    }

    /** Tiene algo que decir de dónde es: sede o dirección. El enlace solo no basta para nombrarlo. */
    public boolean conocido() {
        return presente(sede) || presente(direccion);
    }

    public boolean tieneCoordenadas() {
        return lat != null && lng != null;
    }

    /** «Auditorio Umacollo, Av. Víctor Andrés Belaúnde 117»: sede y dirección, sin repetir. Vacío si no hay ninguna. */
    public String texto() {
        return Stream.of(sede, direccion)
                .filter(Lugar::presente)
                .map(String::strip)
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.joining(", "));
    }

    private static boolean presente(String texto) {
        return texto != null && !texto.isBlank();
    }
}
