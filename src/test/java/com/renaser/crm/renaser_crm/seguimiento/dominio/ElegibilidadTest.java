package com.renaser.crm.renaser_crm.seguimiento.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.seguimiento.dominio.Elegibilidad.Motivo;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Quién se califica y se lista (spec 031, FR-004 y D-09). */
class ElegibilidadTest {

    private static final Instant AHORA = Instant.parse("2026-11-10T15:00:00Z");

    @Test
    @DisplayName("ofrecido hace 4 días y sin inscribirse: elegible")
    void elegible() {
        assertThat(Elegibilidad.evaluar("OFRECIDO", AHORA.minus(Duration.ofDays(4)), false, false, AHORA)).isEqualTo(Motivo.ELEGIBLE);
    }

    @Test
    @DisplayName("ofrecido hace 2 días: todavía no (D-09: más de 3 días)")
    void muyReciente() {
        assertThat(Elegibilidad.evaluar("OFRECIDO", AHORA.minus(Duration.ofDays(2)), false, false, AHORA)).isEqualTo(Motivo.MUY_RECIENTE);
        assertThat(Elegibilidad.evaluar("OFRECIDO", AHORA.minus(Duration.ofDays(3)), false, false, AHORA)).isEqualTo(Motivo.ELEGIBLE);
    }

    @Test
    @DisplayName("BAJA o supresión global nunca entra, aunque cumpla todo lo demás")
    void baja() {
        assertThat(Elegibilidad.evaluar("OFRECIDO", AHORA.minus(Duration.ofDays(10)), true, false, AHORA)).isEqualTo(Motivo.SIN_CONSENTIMIENTO);
        assertThat(Elegibilidad.evaluar("INSCRITO", AHORA.minus(Duration.ofDays(10)), true, true, AHORA)).isEqualTo(Motivo.SIN_CONSENTIMIENTO);
        assertThat(Elegibilidad.evaluar("SUPRIMIDO", AHORA.minus(Duration.ofDays(10)), false, false, AHORA)).isEqualTo(Motivo.SIN_CONSENTIMIENTO);
    }

    @Test
    @DisplayName("quien nunca recibió el mensaje único no entra")
    void sinMensaje() {
        assertThat(Elegibilidad.evaluar("ESPERANDO", null, false, false, AHORA)).isEqualTo(Motivo.SIN_MENSAJE_UNICO);
        assertThat(Elegibilidad.evaluar("OFRECIDO", null, false, false, AHORA)).isEqualTo(Motivo.SIN_MENSAJE_UNICO);
        assertThat(Elegibilidad.evaluar("DESCARTADO", AHORA.minus(Duration.ofDays(9)), false, false, AHORA)).isEqualTo(Motivo.SIN_MENSAJE_UNICO);
        assertThat(Elegibilidad.evaluar("RETIRADO", AHORA.minus(Duration.ofDays(9)), false, false, AHORA)).isEqualTo(Motivo.SIN_MENSAJE_UNICO);
        assertThat(Elegibilidad.evaluar("VENCIDO", AHORA.minus(Duration.ofDays(9)), false, false, AHORA)).isEqualTo(Motivo.SIN_MENSAJE_UNICO);
    }

    @Test
    @DisplayName("inscrito sin deuda sale; inscrito con el pago pendiente sigue")
    void inscrito() {
        assertThat(Elegibilidad.evaluar("INSCRITO", AHORA.minus(Duration.ofDays(9)), false, false, AHORA)).isEqualTo(Motivo.INSCRITO);
        assertThat(Elegibilidad.evaluar("INSCRITO", AHORA.minus(Duration.ofDays(9)), false, true, AHORA)).isEqualTo(Motivo.ELEGIBLE);
    }
}
