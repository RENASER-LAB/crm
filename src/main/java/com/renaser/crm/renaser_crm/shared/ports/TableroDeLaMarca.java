package com.renaser.crm.renaser_crm.shared.ports;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

/** Los totales del tablero de todas las campañas de una marca (spec 043, FR-18), para citarlos en el informe. Lo implementa {@code tablero}. */
public interface TableroDeLaMarca {

    /** Leads, respuesta, calientes, VIP, confirmados, asistentes, citas, ventas, ingresos y gasto, con prefijo {@code tablero_}. Sin costo por venta si no hay. */
    Map<String, BigDecimal> totales(UUID marcaId, LocalDate desde, LocalDate hasta);
}
