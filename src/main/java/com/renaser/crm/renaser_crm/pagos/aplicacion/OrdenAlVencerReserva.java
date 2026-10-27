package com.renaser.crm.renaser_crm.pagos.aplicacion;

import java.time.Clock;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.renaser.crm.renaser_crm.cupos.ReservaVencida;

/**
 * Cuando vence la reserva sin pago (specs/023), la orden vence con ella. Corre dentro de la transacción que suelta el
 * cupo, así que no queda una orden pendiente de un cupo que ya no existe. Idempotente: {@code vencer} no hace nada si la
 * orden ya no está pendiente.
 */
@Component
public class OrdenAlVencerReserva {

    private final OrdenesPago ordenes;
    private final Clock reloj;

    public OrdenAlVencerReserva(OrdenesPago ordenes, Clock reloj) {
        this.ordenes = ordenes;
        this.reloj = reloj;
    }

    @EventListener
    public void alVencerLaReserva(ReservaVencida evento) {
        ordenes.pendienteDe(evento.asistenteId(), evento.campanaId())
                .flatMap(o -> ordenes.paraActualizar(o.id()))
                .filter(o -> o.vencer(reloj.instant()))
                .ifPresent(ordenes::actualizar);
    }
}
