package com.renaser.crm.renaser_crm.shared.ports;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * El enlace de una pieza de la biblioteca de material para el bot (spec 040, FR-08). Lo implementa {@code material}; lo consume
 * {@code conversationclient} en la ruta de integración. Vacío = la pieza no existe, está inactiva o es de otra marca: es un 404.
 */
public interface EnlacesDeMaterial {

    /**
     * @param kind   {@code image}, {@code video}, {@code audio}, {@code document} o {@code link} (un enlace no firmado)
     * @param nombre el que ve la persona (pie o nombre de archivo)
     */
    record Enlace(String enlace, Instant venceEn, String kind, String mime, String nombre) {
    }

    Optional<Enlace> de(UUID materialId, UUID cuentaId);
}
