/**
 * Cupos por campaña con reserva temporal y lista de espera (specs/023-cupos-y-reserva). La garantía de no vender dos
 * veces el mismo cupo es la base de datos: la fila de la campaña se bloquea con {@code SELECT ... FOR UPDATE} dentro de
 * la transacción que cuenta y reserva. Depende solo de {@code shared}; {@code pagos} y {@code conversationclient}
 * dependen de este módulo.
 */
package com.renaser.crm.renaser_crm.cupos;
