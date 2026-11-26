package com.renaser.crm.renaser_crm.pagos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import com.renaser.crm.renaser_crm.cupos.Cupos;
import com.renaser.crm.renaser_crm.pagos.aplicacion.ValidarCapturaDePago;
import com.renaser.crm.renaser_crm.pagos.aplicacion.ValidarCapturaDePago.Resultado;
import com.renaser.crm.renaser_crm.pagos.dominio.EstadoOrden;
import com.renaser.crm.renaser_crm.pagos.dominio.OrdenPago;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.ports.CapturasDelBot;
import com.renaser.crm.renaser_crm.shared.ports.CapturasDelBot.Captura;

/**
 * Spec 042, C-03 y C-04 (R22, A-08): con la pasarela sin activar, cualquier usuario de la consola valida la captura con un botón y el pago entra
 * por {@code RecibirAvisoPago} como un aviso {@code MANUAL}: orden pagada, cupo −1, entrada y etapa Confirmado, con quién validó en la auditoría.
 */
class ValidarCapturaDePagoIT extends CapturaDePagoBase {

    @Autowired private ValidarCapturaDePago validar;
    @Autowired private Cupos cupos;

    @Test
    @DisplayName("validar: la orden queda PAGADA como MANUAL, el cupo baja en 1, sale la entrada, queda Confirmado y se audita quién validó")
    void validaYEntregaComoUnPagoReal() throws Exception {
        UUID ana = inscrita();
        OrdenPago orden = ordenPendiente(ana);
        long libresAntes = cupos.resumen(campana.getId(), Instant.now()).libres();
        UUID captura = capturaPendiente(ana, campana.getId());

        var hecho = validar.validar(captura, "Lucía", "clave-1");

        assertThat(hecho.resultado()).isEqualTo(Resultado.VALIDADA);
        OrdenPago pagada = recargada(orden);
        assertThat(pagada.estado()).isEqualTo(EstadoOrden.PAGADA);
        assertThat(pagada.medio()).isEqualTo("MANUAL");
        assertThat(cupos.resumen(campana.getId(), Instant.now()).ocupados()).isEqualTo(1);
        assertThat(libresAntes - cupos.resumen(campana.getId(), Instant.now()).libres()).isZero(); // reservado → ocupado: no cuenta dos veces
        assertThat(entradas(ana)).isEqualTo(1);
        assertThat(asistentes.findById(ana).orElseThrow().getEstado()).isEqualTo(Estado.CONFIRMADO);
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'PAGO_VALIDADO_MANUAL' and actor = 'Lucía'")
                .query(Long.class).single()).isEqualTo(1);
        verify(bot).resolver(captura, CapturasDelBot.Estado.VALIDADA, "Lucía", null, "clave-1");
    }

    @Test
    @DisplayName("un reintento tras caerse el bot, o un doble clic, no paga dos veces ni da otra entrada")
    void esIdempotente() throws Exception {
        UUID ana = inscrita();
        OrdenPago orden = ordenPendiente(ana);
        UUID captura = capturaPendiente(ana, campana.getId());
        org.mockito.Mockito.doThrow(new RechazoConCodigoException(503, "bandeja_no_disponible", "caído"))
                .doNothing().when(bot).resolver(any(), any(), any(), any(), any());

        assertThatThrownBy(() -> validar.validar(captura, "Lucía", "k")).isInstanceOf(RechazoConCodigoException.class);
        assertThat(recargada(orden).estado()).isEqualTo(EstadoOrden.PAGADA);

        // El bot sigue diciendo PENDIENTE: el reintento reconoce la orden ya pagada y solo cierra la captura.
        assertThat(validar.validar(captura, "Lucía", "k").resultado()).isEqualTo(Resultado.VALIDADA);
        assertThat(entradas(ana)).isEqualTo(1);
        assertThat(cupos.resumen(campana.getId(), Instant.now()).ocupados()).isEqualTo(1);
        verify(bot, times(2)).resolver(captura, CapturasDelBot.Estado.VALIDADA, "Lucía", null, "k");

        // Otra persona abre la misma captura ya resuelta: no hace nada.
        given(bot.obtener(captura)).willReturn(Optional.of(new Captura(captura, ana, campana.getId(), CapturasDelBot.Estado.VALIDADA,
                Instant.now(), true)));
        assertThat(validar.validar(captura, "Otra", "k2").resultado()).isEqualTo(Resultado.YA_RESUELTA);
        verify(bot, never()).resolver(eq(captura), any(), eq("Otra"), any(), any());
    }

    @Test
    @DisplayName("quien no tiene orden recibe una al precio de la campaña y se valida; sin campaña no hay qué validar")
    void sinOrdenPendiente() throws Exception {
        UUID ana = inscrita();
        UUID captura = capturaPendiente(ana, campana.getId());

        assertThat(validar.validar(captura, "Lucía", "k").resultado()).isEqualTo(Resultado.VALIDADA);
        assertThat(jdbc.sql("select count(*) from crm.orden_pago where estado = 'PAGADA'").query(Long.class).single()).isEqualTo(1);
        assertThat(entradas(ana)).isEqualTo(1);

        UUID sinCampana = capturaPendiente(inscrita(), null);
        assertThatThrownBy(() -> validar.validar(sinCampana, "Lucía", "k"))
                .isInstanceOfSatisfying(RechazoConCodigoException.class, e -> assertThat(e.getCodigo()).isEqualTo("sin_orden"));
    }

    @Test
    @DisplayName("sin cupo: el pago se devuelve, no sale entrada y la captura queda cerrada como no validada")
    void sinCupo() throws Exception {
        UUID ana = inscrita();
        OrdenPago orden = ordenPendiente(ana);
        // Otras dos personas se quedan con los dos cupos antes de que llegue el pago de Ana (su reserva venció).
        cupos.soltar(campana.getId(), ana, Instant.now());
        cupos.ocupar(campana.getId(), inscrita(), Instant.now());
        cupos.ocupar(campana.getId(), inscrita(), Instant.now());
        UUID captura = capturaPendiente(ana, campana.getId());

        assertThat(validar.validar(captura, "Lucía", "k").resultado()).isEqualTo(Resultado.DEVUELTA_SIN_CUPO);

        assertThat(recargada(orden).estado()).isEqualTo(EstadoOrden.REEMBOLSADA);
        assertThat(entradas(ana)).isZero();
        verify(bot).resolver(captura, CapturasDelBot.Estado.RECHAZADA, "Lucía", "devuelta_sin_cupo", "k");
    }

    @Test
    @DisplayName("la consola: la lista trae primer nombre, monto y código; validar y rechazar con X-Operador; sin motivo es 422")
    void rutasDeLaConsola() throws Exception {
        UUID ana = inscrita();
        OrdenPago orden = ordenPendiente(ana);
        UUID captura = capturaPendiente(ana, campana.getId());
        given(bot.pendientes()).willReturn(List.of(new Captura(captura, ana, campana.getId(), CapturasDelBot.Estado.PENDIENTE,
                Instant.parse("2026-11-26T15:00:00Z"), true)));

        mvc.perform(get("/api/admin/pagos/por-validar")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].persona").value("Ana"))
                .andExpect(jsonPath("$.items[0].ordenCodigo").value(orden.codigo().valor()))
                .andExpect(jsonPath("$.items[0].monto").value(30.00))
                .andExpect(jsonPath("$.items[0].evento").isNotEmpty());
        mvc.perform(get("/api/admin/pagos/por-validar").param("marcaId", UUID.randomUUID().toString()))
                .andExpect(jsonPath("$.items.length()").value(0));

        mvc.perform(post("/api/admin/pagos/capturas/" + captura + "/rechazar").header("Idempotency-Key", "r")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\":\" \"}"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("motivo_invalido"));
        mvc.perform(post("/api/admin/pagos/capturas/" + captura + "/validar").header("Idempotency-Key", "v")
                        .header("X-Operador", "Lucía"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.resultado").value("VALIDADA"))
                .andExpect(jsonPath("$.ordenCodigo").value(orden.codigo().valor()));
        verify(bot).resolver(captura, CapturasDelBot.Estado.VALIDADA, "Lucía", null, "v");

        mvc.perform(post("/api/admin/pagos/capturas/" + captura + "/validar").header("Idempotency-Key", "v"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/admin/pagos/capturas/" + UUID.randomUUID() + "/validar").header("Idempotency-Key", "v"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("captura_no_existe"));
    }

    @Test
    @DisplayName("rechazar: la orden no cambia, el bot recibe el motivo y queda auditado quién rechazó")
    void rechazar() throws Exception {
        UUID ana = inscrita();
        OrdenPago orden = ordenPendiente(ana);
        UUID captura = capturaPendiente(ana, campana.getId());

        mvc.perform(post("/api/admin/pagos/capturas/" + captura + "/rechazar").header("Idempotency-Key", "r")
                        .header("X-Operador", "Lucía").contentType(MediaType.APPLICATION_JSON).content("{\"motivo\":\"Monto distinto\"}"))
                .andExpect(status().isOk()).andExpect(content().json("{\"resultado\":\"RECHAZADA\"}"));

        assertThat(recargada(orden).estado()).isEqualTo(EstadoOrden.PENDIENTE);
        verify(bot).resolver(captura, CapturasDelBot.Estado.RECHAZADA, "Lucía", "Monto distinto", "r");
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'PAGO_CAPTURA_RECHAZADA' and actor = 'Lucía'")
                .query(Long.class).single()).isEqualTo(1);
    }
}
