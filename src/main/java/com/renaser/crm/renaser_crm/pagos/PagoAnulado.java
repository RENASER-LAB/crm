package com.renaser.crm.renaser_crm.pagos;

import java.util.UUID;

/** Una orden pagada se reembolsó: la entrada se quitó, salvo que haya otro pago (specs/018). */
public record PagoAnulado(UUID ordenId, UUID asistenteId, UUID eventoId) {
}
