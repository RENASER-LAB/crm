package com.renaser.crm.renaser_crm.pagos;

import java.util.Optional;

/** Estado de una compra de Hotmart en el CRM, según el último aviso aplicado. */
public enum EstadoCompra {
    /** Pago aprobado ({@code PURCHASE_APPROVED} o {@code PURCHASE_COMPLETE}): da la entrada. */
    APROBADA,
    /** Esperando el pago ({@code PURCHASE_BILLET_PRINTED}, {@code PURCHASE_DELAYED}). */
    PENDIENTE,
    CANCELADA,
    REEMBOLSADA,
    CONTRACARGO,
    /** El comprador pidió el reembolso o abrió una disputa ({@code PURCHASE_PROTEST}): se espera. */
    EN_DISPUTA,
    VENCIDA;

    /** El estado al que lleva un aviso; vacío si el aviso no es de compra (se ignora). */
    public static Optional<EstadoCompra> deAviso(String aviso) {
        if (aviso == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(switch (aviso) {
            case "PURCHASE_APPROVED", "PURCHASE_COMPLETE" -> APROBADA;
            case "PURCHASE_BILLET_PRINTED", "PURCHASE_DELAYED" -> PENDIENTE;
            case "PURCHASE_CANCELED" -> CANCELADA;
            case "PURCHASE_REFUNDED" -> REEMBOLSADA;
            case "PURCHASE_CHARGEBACK" -> CONTRACARGO;
            case "PURCHASE_PROTEST" -> EN_DISPUTA;
            case "PURCHASE_EXPIRED" -> VENCIDA;
            default -> null;
        });
    }

    /** Deshace la entrada: el dinero volvió al comprador o el pago no se concretó. */
    public boolean anulaLaEntrada() {
        return this == REEMBOLSADA || this == CONTRACARGO || this == CANCELADA;
    }
}
