package com.renaser.crm.renaser_crm.tablero;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.tablero.dominio.Cifras;
import com.renaser.crm.renaser_crm.tablero.dominio.CostoPorVenta;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Spec 043, C-09 (FR-29, FR-30): una persona cuenta una vez por cifra; el costo por venta es gasto ÷ ventas y nunca finge un 0. */
class CifrasDelTableroTest {

    private static final Cifras.Hechos HECHOS = new Cifras.Hechos(Set.of("1", "2", "3", "9"), Set.of("1", "2"), Set.of("3"), Set.of("1", "3"),
            Set.of("1"), Set.of("2"), Set.of("2"), Map.of("3", new BigDecimal("30.00")));

    @Test
    @DisplayName("cuenta personas, no filas: un teléfono repetido entre leads cuenta una vez, y los hechos de quien no es lead no cuentan")
    void unaVezPorPersona() {
        var c = Cifras.de(List.of("1", "1", "2", "3", "4"), HECHOS);
        assertThat(c.leads()).isEqualTo(4);
        assertThat(c.respuesta()).isEqualTo(3);       // 1, 2, 3 (el 9 no es lead)
        assertThat(c.calientes()).isEqualTo(2);
        assertThat(c.vip()).isEqualTo(1);
        assertThat(c.confirmados()).isEqualTo(2);
        assertThat(c.asistentes()).isEqualTo(1);
        assertThat(c.citas()).isEqualTo(1);
        assertThat(c.ventas()).isEqualTo(2);          // 2 es Cliente y 3 pagó su entrada
        assertThat(c.ingresos()).isEqualByComparingTo("30.00");
        assertThat(c.respuestaPct()).isEqualTo(75.0);
    }

    @Test
    @DisplayName("ventas = órdenes pagadas y etapa Cliente (A-06): quien está en las dos cuenta una sola vez")
    void ventasSinContarDosVeces() {
        var hechos = new Cifras.Hechos(Set.of("1", "2", "3"), Set.of(), Set.of("1", "2"), Set.of(), Set.of(), Set.of(), Set.of("2", "3", "9"), Map.of());
        assertThat(Cifras.de(List.of("1", "2", "3"), hechos).ventas()).isEqualTo(3);   // 1 pagó, 2 pagó y es Cliente, 3 es Cliente; el 9 no es lead
        assertThat(Cifras.de(List.of("2"), hechos).ventas()).isEqualTo(1);
    }

    @Test
    @DisplayName("sin leads todo es cero y el porcentaje de respuesta no divide por cero")
    void sinLeads() {
        var c = Cifras.de(List.of(), HECHOS);
        assertThat(c.leads()).isZero();
        assertThat(c.respuestaPct()).isZero();
        assertThat(c.ingresos()).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("una persona atribuida a dos anuncios cuenta en cada anuncio y una vez en la campaña")
    void dosAnuncios() {
        var anuncioA = Cifras.de(List.of("1", "2"), HECHOS);
        var anuncioB = Cifras.de(List.of("1", "3"), HECHOS);
        var campana = Cifras.de(List.of("1", "2", "1", "3"), HECHOS);
        assertThat(anuncioA.leads() + anuncioB.leads()).isEqualTo(4);
        assertThat(campana.leads()).isEqualTo(3);
        assertThat(anuncioA.respuesta() + anuncioB.respuesta()).isGreaterThan(campana.respuesta());
        assertThat(campana.respuesta()).isEqualTo(3);
    }

    @Test
    @DisplayName("costo por venta = gasto ÷ ventas con dos decimales; sin gasto dice «sin gasto» y sin ventas «sin ventas», nunca 0")
    void costo() {
        assertThat(CostoPorVenta.de(new BigDecimal("400.00"), 2).valor()).isEqualByComparingTo("200.00");
        assertThat(CostoPorVenta.de(new BigDecimal("100.00"), 3).valor()).isEqualByComparingTo("33.33");
        var sinGasto = CostoPorVenta.de(null, 2);
        assertThat(sinGasto.valor()).isNull();
        assertThat(sinGasto.motivo()).isEqualTo("SIN_GASTO");
        var sinVentas = CostoPorVenta.de(new BigDecimal("400.00"), 0);
        assertThat(sinVentas.valor()).isNull();
        assertThat(sinVentas.motivo()).isEqualTo("SIN_VENTAS");
        assertThat(CostoPorVenta.de(null, 0).motivo()).isEqualTo("SIN_GASTO");
        assertThat(CostoPorVenta.de(BigDecimal.ZERO, 2).valor()).isEqualByComparingTo("0.00");
        assertThat(CostoPorVenta.de(BigDecimal.ZERO, 2).motivo()).isNull();
    }
}
