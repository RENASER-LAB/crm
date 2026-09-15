package com.renaser.crm.renaser_crm.api.dto;

import com.renaser.crm.renaser_crm.shared.dto.Estado;
import java.util.List;
import java.util.UUID;

public record IntakeResponse(UUID asistenteId, Estado estado, List<UUID> diasInscritos) {
}
