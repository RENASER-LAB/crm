package com.renaser.crm.renaser_crm.campanas.flyer.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Las versiones del texto (T009), sin base de datos (specs/003). */
class VersionFlyerTest {

    private static final Instant AHORA = Instant.parse("2026-10-02T15:00:00Z");
    private static final Instant DESPUES = AHORA.plusSeconds(60);

    @Test
    @DisplayName("de la IA o a mano: solo la escrita a mano tiene versión base")
    void origen() {
        UUID campana = UUID.randomUUID();
        VersionFlyer ia = VersionFlyer.deIa(UUID.randomUUID(), campana, 1, VersionFlyer.Angulo.CASO, "{}",
                "Persona en primer plano", true, 2, UUID.randomUUID(), AHORA);
        assertThat(ia.getOrigen()).isEqualTo(VersionFlyer.Origen.IA);
        assertThat(ia.getVersionBaseId()).isNull();
        assertThat(ia.isSinCaso()).isTrue();
        assertThat(ia.getTitularSobra()).isEqualTo(2);

        VersionFlyer mano = VersionFlyer.aMano(UUID.randomUUID(), campana, 2, VersionFlyer.Angulo.CASO, "{}",
                ia.getId(), UUID.randomUUID(), AHORA);
        assertThat(mano.getOrigen()).isEqualTo(VersionFlyer.Origen.PERSONA);
        assertThat(mano.getVersionBaseId()).isEqualTo(ia.getId());
        assertThat(mano.getFotoIdeal()).isNull();
    }

    @Test
    @DisplayName("sin número válido ni contenido no hay versión")
    void invalida() {
        assertThatThrownBy(() -> VersionFlyer.aMano(UUID.randomUUID(), UUID.randomUUID(), 0,
                VersionFlyer.Angulo.ESPEJO, "{}", null, UUID.randomUUID(), AHORA))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> VersionFlyer.aMano(UUID.randomUUID(), UUID.randomUUID(), 1,
                VersionFlyer.Angulo.ESPEJO, " ", null, UUID.randomUUID(), AHORA))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("la valoración: se puede cambiar, con un motivo opcional de hasta 300 caracteres")
    void valorar() {
        VersionFlyer v = VersionFlyer.aMano(UUID.randomUUID(), UUID.randomUUID(), 1,
                VersionFlyer.Angulo.ESPEJO, "{}", null, UUID.randomUUID(), AHORA);
        v.valorar(VersionFlyer.Veredicto.NO_SIRVE, " Suena a promesa mágica ", DESPUES);
        assertThat(v.getVeredicto()).isEqualTo(VersionFlyer.Veredicto.NO_SIRVE);
        assertThat(v.getMotivoValoracion()).isEqualTo("Suena a promesa mágica");
        v.valorar(VersionFlyer.Veredicto.SIRVE, null, DESPUES);
        assertThat(v.getVeredicto()).isEqualTo(VersionFlyer.Veredicto.SIRVE);
        assertThat(v.getMotivoValoracion()).isNull();
        assertThatThrownBy(() -> v.valorar(VersionFlyer.Veredicto.SIRVE, "x".repeat(301), DESPUES))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
