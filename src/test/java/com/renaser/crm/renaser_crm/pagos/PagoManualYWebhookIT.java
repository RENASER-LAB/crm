package com.renaser.crm.renaser_crm.pagos;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.renaser.crm.renaser_crm.pagos.aplicacion.RecibirAvisoPago;
import com.renaser.crm.renaser_crm.pagos.dominio.AvisoPago;
import com.renaser.crm.renaser_crm.pagos.dominio.EstadoOrden;
import com.renaser.crm.renaser_crm.pagos.dominio.OrdenPago;
import com.renaser.crm.renaser_crm.pagos.dominio.ResultadoAviso;

/**
 * Spec 042, R22: la validación a mano y el webhook pueden llegar a la vez por la misma orden. Gane quien gane, es un solo pago: el que llega
 * segundo es «ya estaba», nunca un pago duplicado con devolución.
 */
class PagoManualYWebhookIT extends CapturaDePagoBase {

    @Autowired private RecibirAvisoPago recibir;

    private AvisoPago pago(OrdenPago orden, String id, String medio) {
        return new AvisoPago(id, null, orden.codigo().valor(), AvisoPago.Tipo.PAGADO, orden.importe(), medio, "op-" + id, Instant.now());
    }

    @Test
    @DisplayName("el webhook paga primero y la validación manual llega después: YA_ESTABA, sin devolución")
    void webhookYLuegoManual() throws Exception {
        OrdenPago orden = ordenPendiente(inscrita());
        assertThat(recibir.aplicar(orden.proveedor(), pago(orden, "w1", "YAPE")).orElseThrow()).isEqualTo(ResultadoAviso.PAGADA);

        assertThat(recibir.aplicar(orden.proveedor(), pago(orden, "manual:c1", "MANUAL")).orElseThrow()).isEqualTo(ResultadoAviso.YA_ESTABA);

        assertThat(recargada(orden).estado()).isEqualTo(EstadoOrden.PAGADA);
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'PAGO_DUPLICADO'").query(Long.class).single()).isZero();
    }

    @Test
    @DisplayName("la validación manual paga primero y el webhook llega después: YA_ESTABA, sin devolución")
    void manualYLuegoWebhook() throws Exception {
        OrdenPago orden = ordenPendiente(inscrita());
        assertThat(recibir.aplicar(orden.proveedor(), pago(orden, "manual:c2", "MANUAL")).orElseThrow()).isEqualTo(ResultadoAviso.PAGADA);

        assertThat(recibir.aplicar(orden.proveedor(), pago(orden, "w2", "YAPE")).orElseThrow()).isEqualTo(ResultadoAviso.YA_ESTABA);

        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'PAGO_DUPLICADO'").query(Long.class).single()).isZero();
    }

    @Test
    @DisplayName("dos cobros reales por caminos distintos siguen siendo un pago duplicado (no cambia)")
    void dosCobrosRealesSiguenSiendoDuplicado() throws Exception {
        OrdenPago orden = ordenPendiente(inscrita());
        recibir.aplicar(orden.proveedor(), pago(orden, "w3", "YAPE"));
        assertThat(recibir.aplicar(orden.proveedor(), pago(orden, "w4", "CIP")).orElseThrow()).isEqualTo(ResultadoAviso.PAGO_DUPLICADO);
    }
}
