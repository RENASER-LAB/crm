package com.renaser.crm.renaser_crm.campanas.flyer.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** El uso de IA y su costo (T011), sin base de datos (specs/003). */
class UsoIaTest {

    private static final Instant AHORA = Instant.parse("2026-10-02T15:00:00Z");

    @Test
    @DisplayName("el costo puede ser nulo (desconocido), nunca negativo; en USD")
    void costo() {
        UsoIa sinCosto = new UsoIa(UUID.randomUUID(), UUID.randomUUID(), null, UsoIa.Tipo.TEXTO_FLYER,
                " deepseek-flash ", null, null, null, null, AHORA);
        assertThat(sinCosto.getCosto()).isNull();
        assertThat(sinCosto.getModelo()).isEqualTo("deepseek-flash");
        assertThat(sinCosto.getMoneda()).isEqualTo("USD");
        assertThatThrownBy(() -> new UsoIa(UUID.randomUUID(), UUID.randomUUID(), null, UsoIa.Tipo.TEXTO_FLYER,
                "m", 10, 0, 5, new BigDecimal("-0.01"), AHORA)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("tokens no negativos, y la caché no supera a toda la entrada")
    void tokens() {
        assertThatThrownBy(() -> new UsoIa(UUID.randomUUID(), UUID.randomUUID(), null, UsoIa.Tipo.TEXTO_FLYER,
                "m", -1, null, null, null, AHORA)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new UsoIa(UUID.randomUUID(), UUID.randomUUID(), null, UsoIa.Tipo.TEXTO_FLYER,
                "m", 100, 101, 5, null, AHORA)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new UsoIa(UUID.randomUUID(), UUID.randomUUID(), null, UsoIa.Tipo.FONDO_FLYER,
                " ", null, null, null, null, AHORA)).isInstanceOf(IllegalArgumentException.class);
    }
}
