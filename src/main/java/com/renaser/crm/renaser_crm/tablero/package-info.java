/**
 * Tablero por campaña y por anuncio (spec 043, R28): leads, respuesta, calientes, VIP, confirmados, asistentes, citas, ventas y costo por venta,
 * con una sola definición por cifra y el gasto cargado a mano (la lectura desde Meta está lista pero apagada). Solo lee: no cambia etapas, ni
 * envía, ni toca pagos. Cuenta personas por teléfono, no filas.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Tablero de campañas")
package com.renaser.crm.renaser_crm.tablero;
