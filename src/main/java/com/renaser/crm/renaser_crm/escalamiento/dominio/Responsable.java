package com.renaser.crm.renaser_crm.escalamiento.dominio;

import java.time.LocalTime;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Una persona de la lista de alertas (A-02). El teléfono llega ya normalizado a E.164. El silencio (A-04) es una franja diaria que puede
 * cruzar la medianoche: de 22:00 a 07:00 callan las alertas, sin perder el lugar en la lista.
 *
 * @param id estable entre guardados: la consola edita por id sin volver a ver el teléfono
 * @param cuentaId número de WhatsApp al que aplica; {@code null} = toda la marca
 */
public record Responsable(UUID id, int orden, UUID cuentaId, String nombre, String telefono, Rol rol, LocalTime silencioDesde,
                          LocalTime silencioHasta, boolean activo) {

    public enum Rol { RESPONSABLE, JEFE }

    public static final int ORDEN_MAXIMO = 20;
    public static final int NOMBRE_MAXIMO = 60;
    private static final Pattern E164 = Pattern.compile("\\+[1-9][0-9]{7,14}");

    /** Una persona nueva: recibe su id. */
    public Responsable(int orden, UUID cuentaId, String nombre, String telefono, Rol rol, LocalTime silencioDesde, LocalTime silencioHasta,
                       boolean activo) {
        this(UUID.randomUUID(), orden, cuentaId, nombre, telefono, rol, silencioDesde, silencioHasta, activo);
    }

    public Responsable {
        java.util.Objects.requireNonNull(id, "id");
        if (orden < 1 || orden > ORDEN_MAXIMO) {
            throw new IllegalArgumentException("El orden va de 1 a " + ORDEN_MAXIMO + ".");
        }
        if (nombre == null || nombre.isBlank() || nombre.strip().length() > NOMBRE_MAXIMO) {
            throw new IllegalArgumentException("El nombre es obligatorio y tiene hasta " + NOMBRE_MAXIMO + " caracteres.");
        }
        nombre = nombre.strip();
        if (telefono == null || !E164.matcher(telefono).matches()) {
            throw new IllegalArgumentException("El teléfono de " + nombre + " no está en formato internacional.");
        }
        if (rol == null) {
            throw new IllegalArgumentException("Falta el rol de " + nombre + ".");
        }
        if ((silencioDesde == null) != (silencioHasta == null)) {
            throw new IllegalArgumentException("El silencio de " + nombre + " pide la hora de inicio y la de fin.");
        }
    }

    /** {@code true} si a esa hora (en la zona de la marca) esta persona pidió no recibir alertas. */
    public boolean silenciada(LocalTime hora) {
        if (silencioDesde == null || silencioDesde.equals(silencioHasta)) {
            return false;
        }
        return silencioDesde.isBefore(silencioHasta)
                ? !hora.isBefore(silencioDesde) && hora.isBefore(silencioHasta)
                : !hora.isBefore(silencioDesde) || hora.isBefore(silencioHasta);
    }
}
