package com.renaser.crm.renaser_crm.pagos;

import java.util.UUID;

/**
 * Llegó un pago confirmado para una orden que ya no tenía cupo (specs/023): la orden quedó {@code REEMBOLSADA} y la
 * devolución está programada. Lo publica el núcleo de pagos dentro de la transacción del aviso; el oyente actúa
 * después de confirmarla.
 */
public record PagoSinCupo(UUID ordenId, UUID asistenteId, UUID campanaId, UUID eventoId) {
}
