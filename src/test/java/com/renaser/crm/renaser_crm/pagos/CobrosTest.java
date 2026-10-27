package com.renaser.crm.renaser_crm.pagos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.pagos.aplicacion.OrdenesPago;
import com.renaser.crm.renaser_crm.pagos.aplicacion.SolicitarCobro;
import com.renaser.crm.renaser_crm.pagos.dominio.CuentaCobro;
import com.renaser.crm.renaser_crm.pagos.dominio.Dinero;
import com.renaser.crm.renaser_crm.pagos.dominio.EstadoOrden;
import com.renaser.crm.renaser_crm.pagos.dominio.OrdenPago;
import com.renaser.crm.renaser_crm.shared.ports.AtribucionSink;
import com.renaser.crm.renaser_crm.shared.ports.CondicionesDeCobro;

/** Elegir una oferta de pago suelta la orden pendiente de otra oferta del mismo evento (specs/021). */
class CobrosTest {

    private static final Instant T0 = Instant.parse("2026-10-26T15:00:00Z");
    private static final UUID EVENTO = UUID.randomUUID();

    private final UUID persona = UUID.randomUUID();
    private final UUID basica = UUID.randomUUID();
    private final UUID completa = UUID.randomUUID();
    private SolicitarCobro solicitar;
    private OrdenesPago ordenes;
    private Cobros cobros;

    @BeforeEach
    void preparar() {
        solicitar = mock(SolicitarCobro.class);
        ordenes = mock(OrdenesPago.class);
        AsistenteRepository asistentes = mock(AsistenteRepository.class);
        Asistente a = mock(Asistente.class);
        given(a.getEventoId()).willReturn(EVENTO);
        given(asistentes.findById(persona)).willReturn(Optional.of(a));
        CondicionesDeCobro condiciones = mock(CondicionesDeCobro.class);
        given(condiciones.de(basica)).willReturn(Optional.of(
                new CondicionesDeCobro.Cobro(basica, EVENTO, true, true, new BigDecimal("30.00"), "PEN")));
        given(condiciones.de(completa)).willReturn(Optional.of(
                new CondicionesDeCobro.Cobro(completa, EVENTO, true, true, new BigDecimal("50.00"), "PEN")));
        given(solicitar.para(any(), any(), any(), any())).willReturn(
                new SolicitarCobro.Resultado(SolicitarCobro.Estado.PROVEEDOR_NO_RESPONDE, null));
        cobros = new Cobros(solicitar, asistentes, mock(AtribucionSink.class), condiciones, ordenes,
                mock(com.renaser.crm.renaser_crm.pagos.aplicacion.ElegirMetodoDePago.class),
                mock(com.renaser.crm.renaser_crm.pagos.aplicacion.CuentasCobro.class),
                mock(com.renaser.crm.renaser_crm.cupos.Cupos.class),
                mock(com.renaser.crm.renaser_crm.shared.ports.PoliticaDeCupos.class), java.time.Clock.systemUTC());
    }

    private OrdenPago pendiente(UUID campana, UUID evento) {
        CuentaCobro cuenta = CuentaCobro.nueva("SIMULADOR", "Cuenta", "SECRETO", null, T0.minusSeconds(60));
        return OrdenPago.nueva(persona, campana, evento, cuenta, Dinero.soles("30"), persona + ":" + campana, null,
                T0, Duration.ofHours(24));
    }

    @Test
    void alElegirOtraOfertaLaOrdenPendienteDeLaAnteriorDejaDeEstarViva() {
        OrdenPago anterior = pendiente(basica, EVENTO);
        given(ordenes.deAsistente(persona)).willReturn(List.of(anterior));

        cobros.instruccionPara(persona, completa);

        assertThat(anterior.estado()).isEqualTo(EstadoOrden.VENCIDA);
        verify(ordenes).actualizar(anterior);
        verify(solicitar).para(persona, completa, null, com.renaser.crm.renaser_crm.cupos.Cupos.Medio.LINK);
    }

    @Test
    void lasOrdenesDeLaMismaOfertaOdeOtroEventoNoSeTocan() {
        OrdenPago laMisma = pendiente(completa, EVENTO);
        OrdenPago deOtroEvento = pendiente(basica, UUID.randomUUID());
        given(ordenes.deAsistente(persona)).willReturn(List.of(laMisma, deOtroEvento));

        cobros.instruccionPara(persona, completa);

        assertThat(laMisma.estado()).isEqualTo(EstadoOrden.PENDIENTE);
        assertThat(deOtroEvento.estado()).isEqualTo(EstadoOrden.PENDIENTE);
        verify(ordenes, never()).actualizar(any());
    }

    @Test
    void unaOfertaQueNoAplicaNoSueltaNada() {
        OrdenPago anterior = pendiente(basica, EVENTO);
        given(ordenes.deAsistente(persona)).willReturn(List.of(anterior));

        assertThat(cobros.instruccionPara(persona, UUID.randomUUID()).estado())
                .isEqualTo(SolicitarCobro.Estado.NO_COBRA_EL_CRM.name());

        assertThat(anterior.estado()).isEqualTo(EstadoOrden.PENDIENTE);
    }
}
