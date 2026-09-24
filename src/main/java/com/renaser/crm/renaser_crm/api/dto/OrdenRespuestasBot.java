package com.renaser.crm.renaser_crm.api.dto;

import java.util.List;
import java.util.UUID;

/** El nuevo orden de un grupo de respuestas: todas las del grupo ({@code eventoId} null: generales). */
public record OrdenRespuestasBot(UUID eventoId, List<UUID> ids) {
}
