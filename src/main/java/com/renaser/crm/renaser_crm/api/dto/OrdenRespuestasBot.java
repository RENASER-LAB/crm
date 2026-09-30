package com.renaser.crm.renaser_crm.api.dto;

import java.util.List;
import java.util.UUID;

/**
 * El nuevo orden de un grupo de respuestas: todas las del grupo ({@code eventoId} null: generales;
 * {@code campanaId}: la ruta de esa campaña, V17).
 */
public record OrdenRespuestasBot(UUID eventoId, List<UUID> ids, UUID campanaId) {

    public OrdenRespuestasBot(UUID eventoId, List<UUID> ids) {
        this(eventoId, ids, null);
    }
}
