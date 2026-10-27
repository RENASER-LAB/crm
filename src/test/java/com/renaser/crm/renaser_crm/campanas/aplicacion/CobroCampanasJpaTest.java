package com.renaser.crm.renaser_crm.campanas.aplicacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.CondicionesCampana;
import com.renaser.crm.renaser_crm.campanas.dominio.VarianteRepository;
import com.renaser.crm.renaser_crm.shared.ports.CondicionesDeCobro;

/** Si se paga para entrar: por la campaña del código o, sin código, por el evento (specs/018, R0). */
class CobroCampanasJpaTest {

    private static final UUID EVENTO = UUID.randomUUID();

    private final CampanaRepository campanas = mock(CampanaRepository.class);
    private final VarianteRepository variantes = mock(VarianteRepository.class);
    private final CobroCampanasJpa cobro = new CobroCampanasJpa(campanas, variantes);

    @BeforeEach
    void sinVariantes() {
        given(variantes.findByCodigo(anyString())).willReturn(Optional.empty());
    }

    @Test
    void elCodigoDeUnaCampanaDePagoExigePago() {
        Campana pago = campana("pago1", true);
        given(campanas.findByCodigo("pago1")).willReturn(Optional.of(pago));

        assertThat(cobro.esDePago(EVENTO, " PAGO1 ")).isTrue();
    }

    @Test
    void elCodigoDeUnaCampanaGratuitaNoExigePagoAunqueElEventoTengaOtraDePago() {
        Campana gratis = campana("gratis1", false);
        given(campanas.findByCodigo("gratis1")).willReturn(Optional.of(gratis));
        given(campanas.findByEventoIdOrderByCreadoEnAsc(EVENTO)).willReturn(List.of(gratis, campana("pago1", true)));

        assertThat(cobro.esDePago(EVENTO, "gratis1")).isFalse();
    }

    @Test
    void sinCodigoUnEventoConSoloCampanasDePagoExigePago() {
        given(campanas.findByEventoIdOrderByCreadoEnAsc(EVENTO)).willReturn(List.of(campana("a", true), campana("b", true)));

        assertThat(cobro.esDePago(EVENTO, null)).isTrue();
    }

    @Test
    void sinCodigoUnEventoMixtoOSinCampanasNoExigePago() {
        given(campanas.findByEventoIdOrderByCreadoEnAsc(EVENTO)).willReturn(List.of(campana("a", true), campana("b", false)));
        assertThat(cobro.esDePago(EVENTO, "")).isFalse();

        given(campanas.findByEventoIdOrderByCreadoEnAsc(EVENTO)).willReturn(List.of());
        assertThat(cobro.esDePago(EVENTO, null)).isFalse();
    }

    @Test
    void unCodigoDeOtroEventoNoCuentaYDecideElEvento() {
        Campana deOtro = new Campana(UUID.randomUUID(), UUID.randomUUID(), null, "Otra", "otra", null, "test", Instant.EPOCH);
        given(campanas.findByCodigo("otra")).willReturn(Optional.of(deOtro));
        given(campanas.findByEventoIdOrderByCreadoEnAsc(EVENTO)).willReturn(List.of(campana("a", true)));

        assertThat(cobro.esDePago(EVENTO, "otra")).isTrue();
    }

    @Test
    void variasCampanasQueCobranLoMismoSeCobranPorCualquieraYDistintasNo() {
        Campana a = cobradaPorElCrm("a", "30.00");
        Campana b = cobradaPorElCrm("b", "30.0");
        Campana otraOferta = cobradaPorElCrm("c", "50.00");
        List.of(a, b, otraOferta).forEach(c -> given(campanas.findById(c.getId())).willReturn(Optional.of(c)));

        given(campanas.findByEventoIdOrderByCreadoEnAsc(EVENTO)).willReturn(List.of(a, b));
        assertThat(cobro.unicaQueCobraElCrm(EVENTO)).get().extracting(CondicionesDeCobro.Cobro::campanaId)
                .isEqualTo(a.getId());

        given(campanas.findByEventoIdOrderByCreadoEnAsc(EVENTO)).willReturn(List.of(a, b, otraOferta));
        assertThat(cobro.unicaQueCobraElCrm(EVENTO)).isEmpty();
    }

    @Test
    void lasQueNoCobranConElCrmNoCuentanParaElegirLaOferta() {
        Campana conEnlace = campana("enlace", true);
        Campana crm = cobradaPorElCrm("crm", "30.00");
        List.of(conEnlace, crm).forEach(c -> given(campanas.findById(c.getId())).willReturn(Optional.of(c)));
        given(campanas.findByEventoIdOrderByCreadoEnAsc(EVENTO)).willReturn(List.of(conEnlace, crm));

        assertThat(cobro.unicaQueCobraElCrm(EVENTO)).get().extracting(CondicionesDeCobro.Cobro::campanaId)
                .isEqualTo(crm.getId());
    }

    private static Campana cobradaPorElCrm(String codigo, String precio) {
        Campana c = new Campana(UUID.randomUUID(), EVENTO, null, "Campaña " + codigo, codigo, null, "test", Instant.EPOCH);
        c.fijarCondiciones(new CondicionesCampana(null, null, CondicionesCampana.Modalidad.PRESENCIAL,
                CondicionesCampana.Acceso.PAGO, new BigDecimal(precio), "PEN", null, null, null, null,
                CondicionesCampana.ModoCobro.CRM), Instant.EPOCH);
        return c;
    }

    private static Campana campana(String codigo, boolean dePago) {
        Campana c = new Campana(UUID.randomUUID(), EVENTO, null, "Campaña " + codigo, codigo, null, "test", Instant.EPOCH);
        if (dePago) {
            c.fijarCondiciones(new CondicionesCampana(null, null, CondicionesCampana.Modalidad.PRESENCIAL,
                    CondicionesCampana.Acceso.PAGO, new BigDecimal("30.00"), "PEN", "https://pago.example/x",
                    null, null, null), Instant.EPOCH);
        }
        return c;
    }
}
