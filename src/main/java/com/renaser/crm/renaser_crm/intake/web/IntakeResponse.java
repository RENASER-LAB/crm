package com.renaser.crm.renaser_crm.intake.web;

import com.renaser.crm.renaser_crm.shared.dto.Estado;
import java.util.List;
import java.util.UUID;

/**
 * @param tickets un ticket vigente por día inscrito, para que la landing enseñe
 *                el QR nada más registrarse
 */
public record IntakeResponse(UUID asistenteId, Estado estado, List<UUID> diasInscritos,
                             List<TicketEmitidoDto> tickets) {

    public IntakeResponse {
        diasInscritos = diasInscritos == null ? List.of() : List.copyOf(diasInscritos);
        tickets = tickets == null ? List.of() : List.copyOf(tickets);
    }
}
