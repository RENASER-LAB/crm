package com.renaser.crm.renaser_crm.campanas.aplicacion;

import java.util.UUID;

/** Hay una revisión {@code EN_CURSO} esperando al revisor. Se publica dentro de la transacción de la subida. */
public record VersionPorRevisar(UUID varianteId, UUID revisionId) {
}
