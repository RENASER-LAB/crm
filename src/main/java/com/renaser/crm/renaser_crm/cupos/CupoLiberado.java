package com.renaser.crm.renaser_crm.cupos;

import java.util.UUID;

/** Se soltó un cupo de la campaña (reserva vencida, «No podré» o cancelación): el primero de la lista de espera puede tomarlo. */
public record CupoLiberado(UUID campanaId) {
}
