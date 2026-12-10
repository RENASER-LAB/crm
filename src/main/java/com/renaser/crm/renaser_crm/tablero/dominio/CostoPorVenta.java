package com.renaser.crm.renaser_crm.tablero.dominio;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Costo por venta = gasto ÷ ventas (spec 043, FR-30). Sin gasto cargado no es 0: dice {@code SIN_GASTO}; sin ventas, {@code SIN_VENTAS}. Un gasto de
 * cero con ventas sí es 0,00 (se cargó que no se gastó).
 */
public record CostoPorVenta(BigDecimal valor, String motivo) {

    public static CostoPorVenta de(BigDecimal gasto, int ventas) {
        if (gasto == null) return new CostoPorVenta(null, "SIN_GASTO");
        if (ventas <= 0) return new CostoPorVenta(null, "SIN_VENTAS");
        return new CostoPorVenta(gasto.divide(BigDecimal.valueOf(ventas), 2, RoundingMode.HALF_UP), null);
    }
}
