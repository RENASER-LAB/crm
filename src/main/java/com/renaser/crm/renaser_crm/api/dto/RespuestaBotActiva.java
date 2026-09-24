package com.renaser.crm.renaser_crm.api.dto;

import jakarta.validation.constraints.NotNull;

/** Encender o apagar una respuesta sin reenviarla entera. */
public record RespuestaBotActiva(@NotNull Boolean activo) {
}
