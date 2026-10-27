package com.renaser.crm.renaser_crm.campanas.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.renaser.crm.renaser_crm.campanas.dominio.CondicionesCampana.Acceso;
import com.renaser.crm.renaser_crm.campanas.dominio.CondicionesCampana.Modalidad;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalTime;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Las reglas de cuándo, dónde y cuánto de una campaña (V37, specs/011 data-model.md), sin base. */
class CondicionesCampanaTest {

    private static CondicionesCampana pago(BigDecimal precio, String enlace) {
        return new CondicionesCampana("Arequipa", null, null, Acceso.PAGO, precio, null, enlace, null, null, null)
                .normalizada();
    }

    @Test
    @DisplayName("sin decir nada: presencial, gratis y sin límite de cupos")
    void porDefecto() {
        CondicionesCampana c = new CondicionesCampana(" Arequipa ", null, null, null, null, null, null, " ", null, null)
                .normalizada();

        assertThat(c.ciudad()).isEqualTo("Arequipa");
        assertThat(c.modalidad()).isEqualTo(Modalidad.PRESENCIAL);
        assertThat(c.acceso()).isEqualTo(Acceso.GRATIS);
        assertThat(c.cupos()).isNull();
        assertThat(c.comoLlegar()).isNull();
        assertThat(c.errores()).isEmpty();
    }

    @Test
    @DisplayName("una de pago exige precio mayor que cero y enlace https; la moneda por defecto es PEN")
    void pagoExigePrecioYEnlace() {
        assertThat(pago(null, null).errores()).containsOnlyKeys("precio", "enlacePago");
        assertThat(pago(BigDecimal.ZERO, "https://pay.hotmart.com/x").errores()).containsOnlyKeys("precio");
        assertThat(pago(new BigDecimal("150"), "http://pay.hotmart.com/x").errores()).containsOnlyKeys("enlacePago");
        assertThat(pago(new BigDecimal("149.999"), "https://pay.hotmart.com/x").errores()).containsOnlyKeys("precio");

        CondicionesCampana bien = pago(new BigDecimal("149.90"), "https://pay.hotmart.com/x");
        assertThat(bien.errores()).isEmpty();
        assertThat(bien.moneda()).isEqualTo("PEN");
        assertThat(bien.errores().values()).allMatch(m -> !m.contains("PAGO"));
    }

    @Test
    @DisplayName("una gratis no guarda precio ni enlace de pago aunque lleguen de un cambio a medias")
    void gratisSinPrecio() {
        CondicionesCampana c = new CondicionesCampana("Cusco", 40, Modalidad.MIXTA, Acceso.GRATIS,
                new BigDecimal("10"), "USD", "https://x", null, null, LocalTime.of(17, 30)).normalizada();

        assertThat(c.precio()).isNull();
        assertThat(c.moneda()).isNull();
        assertThat(c.enlacePago()).isNull();
        assertThat(c.cupos()).isEqualTo(40);
        assertThat(c.errores()).isEmpty();
    }

    @Test
    @DisplayName("cupos de 1 a 100 000, ciudad hasta 80 y quién dirige de 2 a 120, con mensajes en llano")
    void limites() {
        CondicionesCampana c = new CondicionesCampana("x".repeat(81), 0, null, null, null, null, null,
                "y".repeat(1001), "A", null).normalizada();

        assertThat(c.errores()).containsOnlyKeys("ciudad", "cupos", "comoLlegar", "quienDirige");
        assertThat(c.errores().get("cupos")).contains("Déjalo vacío si no hay límite");
    }

    @Test
    @DisplayName("la campaña guarda sus condiciones y rechaza las que la base rechazaría")
    void campanaGuarda() {
        Campana campana = new Campana(UUID.randomUUID(), UUID.randomUUID(), null, "Arequipa · octubre", "abc123",
                null, "test", Instant.EPOCH);

        campana.fijarCondiciones(pago(new BigDecimal("150"), "https://pay.hotmart.com/x"), Instant.EPOCH);

        assertThat(campana.dePago()).isTrue();
        assertThat(campana.condiciones().precio()).isEqualByComparingTo("150");
        assertThat(campana.getCiudad()).isEqualTo("Arequipa");
        assertThatThrownBy(() -> campana.fijarCondiciones(pago(null, null), Instant.EPOCH))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("cobrando con el CRM (spec 018) el enlace no hace falta y no se guarda; con enlace externo sí hace falta")
    void cobroDelCrmSinEnlace() {
        CondicionesCampana crm = new CondicionesCampana(null, null, Modalidad.PRESENCIAL, Acceso.PAGO,
                new BigDecimal("30.00"), null, "https://pay.hotmart.com/x", null, null, null,
                CondicionesCampana.ModoCobro.CRM).normalizada();
        assertThat(crm.errores()).isEmpty();
        assertThat(crm.enlacePago()).isNull();
        assertThat(crm.modoCobro()).isEqualTo(CondicionesCampana.ModoCobro.CRM);

        CondicionesCampana externo = new CondicionesCampana(null, null, Modalidad.PRESENCIAL, Acceso.PAGO,
                new BigDecimal("30.00"), null, null, null, null, null,
                CondicionesCampana.ModoCobro.ENLACE_EXTERNO).normalizada();
        assertThat(externo.errores()).containsKey("enlacePago");

        // Sin decir el modo (una consola de antes): como siempre, enlace externo.
        assertThat(new CondicionesCampana(null, null, Modalidad.PRESENCIAL, Acceso.PAGO, new BigDecimal("30.00"), null,
                "https://pay.hotmart.com/x", null, null, null).normalizada().modoCobro())
                .isEqualTo(CondicionesCampana.ModoCobro.ENLACE_EXTERNO);

        // Una gratuita nunca cobra con el CRM.
        assertThat(new CondicionesCampana(null, null, Modalidad.PRESENCIAL, Acceso.GRATIS, null, null, null, null, null,
                null, CondicionesCampana.ModoCobro.CRM).normalizada().modoCobro())
                .isEqualTo(CondicionesCampana.ModoCobro.ENLACE_EXTERNO);
    }
}
