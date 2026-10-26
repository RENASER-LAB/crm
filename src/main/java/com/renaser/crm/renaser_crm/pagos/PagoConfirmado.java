package com.renaser.crm.renaser_crm.pagos;

import java.util.UUID;

/**
 * Una orden del CRM quedó pagada (specs/018). Lo publica el núcleo de pagos después de entregar la entrada; sirve a
 * quien quiera enterarse (más adelante, el emisor de comprobantes) sin que pagos lo conozca.
 *
 * @param tarde se pagó después del vencimiento (el dinero entró y se respetó)
 */
public record PagoConfirmado(UUID ordenId, UUID asistenteId, UUID eventoId, UUID campanaId, boolean tarde) {
}
