package com.renaser.crm.renaser_crm.pagos;

import java.util.UUID;

/**
 * Una orden ya pagada recibió un segundo cobro por otro camino (Yape y luego el link, CIP más tarjeta): la devolución del
 * segundo cobro está programada (specs/023). Lo publica el núcleo de pagos dentro de la transacción del aviso.
 */
public record PagoDuplicado(UUID ordenId, UUID asistenteId) {
}
