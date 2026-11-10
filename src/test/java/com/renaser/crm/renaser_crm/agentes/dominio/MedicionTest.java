package com.renaser.crm.renaser_crm.agentes.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** La comparación antes y después (spec 032, D-03): por día, con el umbral de 15 % y la muestra mínima. */
class MedicionTest {

    private static final CriteriosDeEvidencia C = CriteriosDeEvidencia.POR_DEFECTO;

    @Test
    @DisplayName("una mejora de 15 % o más, por día, FUNCIONÓ")
    void funciono() {
        // 28 en 14 días = 2 por día; 16 en 7 días = 2.2857 por día (+14.29 %): todavía no.
        var no = Medicion.evaluar("inscritos", BigDecimal.valueOf(28), BigDecimal.valueOf(16), 7, true, C);
        assertThat(no.veredicto()).isEqualTo(Veredicto.NO_FUNCIONO);
        // 17 en 7 días = 2.4286 por día (+21.43 %).
        var si = Medicion.evaluar("inscritos", BigDecimal.valueOf(28), BigDecimal.valueOf(17), 7, true, C);
        assertThat(si.veredicto()).isEqualTo(Veredicto.FUNCIONO);
        assertThat(si.mejoraPct()).isEqualByComparingTo("21.43");
    }

    @Test
    @DisplayName("exactamente 15 % cuenta como funcionó")
    void justoElUmbral() {
        // 14 en 14 días = 1 por día; 8.05 en 7 días no; usamos 14 días de después: 16.1 en 14 = 1.15 por día.
        var r = Medicion.evaluar("inscritos", BigDecimal.valueOf(14), new BigDecimal("16.1"), 14, true, C);
        assertThat(r.mejoraPct()).isEqualByComparingTo("15.00");
        assertThat(r.veredicto()).isEqualTo(Veredicto.FUNCIONO);
    }

    @Test
    @DisplayName("sin muestra suficiente es SIN_EVIDENCIA aunque la cifra suba")
    void sinMuestra() {
        var r = Medicion.evaluar("inscritos", BigDecimal.valueOf(28), BigDecimal.valueOf(30), 7, false, C);
        assertThat(r.veredicto()).isEqualTo(Veredicto.SIN_EVIDENCIA);
        assertThat(r.mejoraPct()).isNotNull();
    }

    @Test
    @DisplayName("sin línea base (cero o ausente) es SIN_EVIDENCIA y no hay mejora")
    void sinBase() {
        assertThat(Medicion.evaluar("inscritos", BigDecimal.ZERO, BigDecimal.TEN, 7, true, C).veredicto())
                .isEqualTo(Veredicto.SIN_EVIDENCIA);
        var nula = Medicion.evaluar("inscritos", null, BigDecimal.TEN, 7, true, C);
        assertThat(nula.veredicto()).isEqualTo(Veredicto.SIN_EVIDENCIA);
        assertThat(nula.mejoraPct()).isNull();
    }

    @Test
    @DisplayName("una tasa (Pct) se compara tal cual, sin dividir por días")
    void tasa() {
        var r = Medicion.evaluar("conversionPct", new BigDecimal("20.0"), new BigDecimal("24.0"), 7, true, C);
        assertThat(r.mejoraPct()).isEqualByComparingTo("20.00");
        assertThat(r.veredicto()).isEqualTo(Veredicto.FUNCIONO);
    }

    @Test
    @DisplayName("los criterios son configurables")
    void configurable() {
        var estricto = new CriteriosDeEvidencia(100, 50, BigDecimal.valueOf(50));
        assertThat(estricto.muestraSuficiente(BigDecimal.valueOf(99), BigDecimal.valueOf(49))).isFalse();
        assertThat(estricto.muestraSuficiente(BigDecimal.valueOf(100), BigDecimal.ZERO)).isTrue();
        var r = Medicion.evaluar("inscritos", BigDecimal.valueOf(28), BigDecimal.valueOf(17), 7, true, estricto);
        assertThat(r.veredicto()).isEqualTo(Veredicto.NO_FUNCIONO);
    }

    @Test
    @DisplayName("una propuesta solo avanza PENDIENTE → APROBADA → HECHA")
    void estados() {
        assertThat(EstadoDePropuesta.PENDIENTE.puedePasarA(EstadoDePropuesta.APROBADA)).isTrue();
        assertThat(EstadoDePropuesta.PENDIENTE.puedePasarA(EstadoDePropuesta.HECHA)).isFalse();
        assertThat(EstadoDePropuesta.APROBADA.puedePasarA(EstadoDePropuesta.HECHA)).isTrue();
        assertThat(EstadoDePropuesta.APROBADA.puedePasarA(EstadoDePropuesta.DESCARTADA)).isFalse();
        assertThat(EstadoDePropuesta.HECHA.puedePasarA(EstadoDePropuesta.APROBADA)).isFalse();
    }
}
