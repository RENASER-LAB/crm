package com.renaser.crm.renaser_crm.ticketing.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record CheckinManualRequest(@NotNull UUID asistenteId, @NotNull UUID diaEventoId,
                                   @NotBlank @Size(min = 5) String motivo,
                                   @NotBlank String staffUsuario) {
}
