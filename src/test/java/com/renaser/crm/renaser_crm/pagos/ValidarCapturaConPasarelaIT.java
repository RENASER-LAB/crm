package com.renaser.crm.renaser_crm.pagos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

import com.renaser.crm.renaser_crm.cupos.Cupos;
import com.renaser.crm.renaser_crm.pagos.aplicacion.ValidarCapturaDePago;
import com.renaser.crm.renaser_crm.pagos.aplicacion.ValidarCapturaDePago.Resultado;
import com.renaser.crm.renaser_crm.pagos.dominio.EstadoOrden;
import com.renaser.crm.renaser_crm.pagos.dominio.OrdenPago;
import com.renaser.crm.renaser_crm.shared.ports.CapturasDelBot;

/**
 * Spec 042, C-03 (R22, A-07): con la pasarela activa, validar una captura la confirma con la pasarela por el código único de la orden de esa
 * persona. Si la pasarela no lo confirma, la orden se anula y el cupo se libera con lo que ya existe; si lo confirma, se aplica como cualquier pago.
 */
@TestPropertySource(properties = "renaser.pagos.pasarela-confirma=true")
class ValidarCapturaConPasarelaIT extends CapturaDePagoBase {

    @Autowired private ValidarCapturaDePago validar;
    @Autowired private Cupos cupos;
    @Autowired private com.renaser.crm.renaser_crm.pagos.aplicacion.AnulacionDeOrdenDeCaptura anulacion;

    @Test
    @DisplayName("la pasarela no confirma: la orden se anula, el cupo se libera, no hay entrada y la captura se cierra sin validar")
    void siLaPasarelaNoConfirmaSeAnulaYSeLiberaElCupo() throws Exception {
        UUID ana = inscrita();
        OrdenPago orden = ordenPendiente(ana);
        assertThat(cupos.resumen(campana.getId(), Instant.now()).reservados()).isEqualTo(1);
        UUID captura = capturaPendiente(ana, campana.getId());

        var hecho = validar.validar(captura, "Lucía", "k");

        assertThat(hecho.resultado()).isEqualTo(Resultado.ORDEN_ANULADA);
        assertThat(recargada(orden).estado()).isEqualTo(EstadoOrden.ANULADA);
        assertThat(cupos.resumen(campana.getId(), Instant.now()).reservados()).isZero();
        assertThat(cupos.resumen(campana.getId(), Instant.now()).libres()).isEqualTo(2);
        assertThat(entradas(ana)).isZero();
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'PAGO_NO_CONFIRMADO' and actor = 'Lucía'")
                .query(Long.class).single()).isEqualTo(1);
        verify(bot).resolver(captura, CapturasDelBot.Estado.RECHAZADA, "Lucía", "orden_anulada", "k");
    }

    @Test
    @DisplayName("la pasarela sí lo confirma: se aplica como un pago real (medio de la pasarela, no MANUAL), con cupo y entrada")
    void siLaPasarelaLoConfirmaSeAplicaComoUnPagoReal() throws Exception {
        UUID ana = inscrita();
        OrdenPago orden = ordenPendiente(ana);
        // La persona pagó en la pasarela, pero el aviso (webhook) no llegó.
        mvc.perform(post("/api/admin/simulador-pagos/" + orden.codigo().valor() + "/pagar").contentType(MediaType.APPLICATION_JSON)
                .content("{\"conAviso\":false}")).andExpect(status().isOk());
        UUID captura = capturaPendiente(ana, campana.getId());

        assertThat(validar.validar(captura, "Lucía", "k").resultado()).isEqualTo(Resultado.VALIDADA);

        OrdenPago pagada = recargada(orden);
        assertThat(pagada.estado()).isEqualTo(EstadoOrden.PAGADA);
        assertThat(pagada.medio()).isEqualTo("YAPE");
        assertThat(cupos.resumen(campana.getId(), Instant.now()).ocupados()).isEqualTo(1);
        assertThat(entradas(ana)).isEqualTo(1);
        // Con la pasarela activa también queda quién validó (A-08): con su acción propia y no la del pago a mano.
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'PAGO_VALIDADO_MANUAL'").query(Long.class).single()).isZero();
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'PAGO_VALIDADO_CON_PASARELA' and actor = 'Lucía'")
                .query(Long.class).single()).isEqualTo(1);
        verify(bot).resolver(captura, CapturasDelBot.Estado.VALIDADA, "Lucía", null, "k");
    }

    @Test
    @DisplayName("la pasarela ya aplicó el aviso (ganó el webhook): no se anula a quien sí pagó, se devuelve VALIDADA")
    void siElWebhookGanoNoSeAnulaAQuienPago() throws Exception {
        UUID ana = inscrita();
        OrdenPago vieja = ordenPendiente(ana); // lo que leyó la validación antes de que llegara el webhook
        mvc.perform(post("/api/admin/simulador-pagos/" + vieja.codigo().valor() + "/pagar").contentType(MediaType.APPLICATION_JSON)
                .content("{\"conAviso\":true}")).andExpect(status().isOk());
        assertThat(recargada(vieja).estado()).isEqualTo(EstadoOrden.PAGADA);
        UUID captura = capturaPendiente(ana, campana.getId());

        var hecho = anulacion.anular(vieja, bot.obtener(captura).orElseThrow(), "Lucía");

        assertThat(hecho.resultado()).isEqualTo(Resultado.VALIDADA);
        assertThat(recargada(vieja).estado()).isEqualTo(EstadoOrden.PAGADA);
        assertThat(entradas(ana)).isEqualTo(1);
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'PAGO_NO_CONFIRMADO'").query(Long.class).single()).isZero();
    }

    @Test
    @DisplayName("reintentar tras una anulación no crea otra orden ni reserva el cupo otra vez")
    void reintentarTrasAnularNoReservaDeNuevo() throws Exception {
        UUID ana = inscrita();
        ordenPendiente(ana);
        UUID captura = capturaPendiente(ana, campana.getId());
        assertThat(validar.validar(captura, "Lucía", "k1").resultado()).isEqualTo(Resultado.ORDEN_ANULADA);
        long ordenes = jdbc.sql("select count(*) from crm.orden_pago").query(Long.class).single();

        assertThat(validar.validar(captura, "Lucía", "k2").resultado()).isEqualTo(Resultado.ORDEN_ANULADA);

        assertThat(jdbc.sql("select count(*) from crm.orden_pago").query(Long.class).single()).isEqualTo(ordenes);
        assertThat(cupos.resumen(campana.getId(), Instant.now()).reservados()).isZero();
    }

    @Test
    @DisplayName("una orden anulada por OTRA captura no bloquea la validación nueva: se pide una orden nueva y se reserva el cupo")
    void unaAnuladaPorOtraCapturaNoBloquea() throws Exception {
        UUID ana = inscrita();
        ordenPendiente(ana);
        UUID vieja = capturaPendiente(ana, campana.getId());
        assertThat(validar.validar(vieja, "Lucía", "k1").resultado()).isEqualTo(Resultado.ORDEN_ANULADA);
        long ordenes = jdbc.sql("select count(*) from crm.orden_pago").query(Long.class).single();
        UUID nueva = capturaPendiente(ana, campana.getId());

        validar.validar(nueva, "Lucía", "k2");

        assertThat(jdbc.sql("select count(*) from crm.orden_pago").query(Long.class).single()).isEqualTo(ordenes + 1);
    }
}
