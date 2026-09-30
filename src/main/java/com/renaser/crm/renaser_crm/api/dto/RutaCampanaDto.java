package com.renaser.crm.renaser_crm.api.dto;

import jakarta.validation.constraints.NotNull;

/** Cuerpo y respuesta de {@code PUT /api/admin/campanas/{id}/ruta}: la ruta propia, encendida o no. */
public record RutaCampanaDto(@NotNull Boolean activa) {
}
