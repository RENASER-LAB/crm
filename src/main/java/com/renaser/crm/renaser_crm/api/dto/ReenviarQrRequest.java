package com.renaser.crm.renaser_crm.api.dto;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record ReenviarQrRequest(@NotNull UUID diaEventoId) {
}
