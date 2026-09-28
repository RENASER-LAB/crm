package com.renaser.crm.renaser_crm.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** Pausar o reanudar el bot. {@code staffUsuario}: quién lo hace, para la auditoría. */
public record EstadoBotGuardar(@NotNull Boolean activo, @NotBlank String staffUsuario) {
}
