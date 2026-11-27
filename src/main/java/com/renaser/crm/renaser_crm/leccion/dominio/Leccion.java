package com.renaser.crm.renaser_crm.leccion.dominio;

import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/**
 * Una lección de una campaña (spec 044, G5): sale {@code diasDespues} días después de la inscripción, a {@code hora}, con su pieza opcional
 * y su pregunta obligatoria. {@code plantillaRespaldo} es la plantilla para cuando la ventana de 24 h está cerrada.
 */
public record Leccion(UUID id, UUID campanaId, int orden, int diasDespues, LocalTime hora, TipoDeLeccion tipo, String titulo,
                      List<String> redacciones, String pregunta, UUID materialId, String plantillaRespaldo, boolean activa,
                      Instant creadaEn, long revision) {

    public Leccion {
        redacciones = List.copyOf(redacciones);
    }
}
