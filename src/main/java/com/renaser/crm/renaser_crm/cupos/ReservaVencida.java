package com.renaser.crm.renaser_crm.cupos;

import java.util.UUID;

/**
 * La reserva de una persona venció sin pago. Se publica dentro de la misma transacción que la suelta: {@code pagos}
 * vence la orden ahí mismo y, ya confirmada, se le avisa a la persona.
 *
 * @param minutos lo que duraba esa reserva en la campaña (es el número que dice el mensaje)
 */
public record ReservaVencida(UUID campanaId, UUID asistenteId, int minutos) {
}
