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

    @Test
    @DisplayName("el diseño (T055): por ángulo en una generación; las de antes y las fábricas de siempre, editoriales")
    void diseno() {
        assertThat(VersionFlyer.Diseno.deAngulo(VersionFlyer.Angulo.ESPEJO)).isEqualTo(VersionFlyer.Diseno.EDITORIAL);
        assertThat(VersionFlyer.Diseno.deAngulo(VersionFlyer.Angulo.RECUPERA)).isEqualTo(VersionFlyer.Diseno.DORADO);
        assertThat(VersionFlyer.Diseno.deAngulo(VersionFlyer.Angulo.CASO)).isEqualTo(VersionFlyer.Diseno.CLARO);

        UUID campana = UUID.randomUUID();
        VersionFlyer deSiempre = VersionFlyer.deIa(UUID.randomUUID(), campana, 1, VersionFlyer.Angulo.RECUPERA, "{}",
                null, false, null, UUID.randomUUID(), AHORA);
        assertThat(deSiempre.getDiseno()).isEqualTo(VersionFlyer.Diseno.EDITORIAL);
        assertThat(deSiempre.isDesdeChat()).isFalse();

        VersionFlyer dorada = VersionFlyer.deIa(UUID.randomUUID(), campana, 2, VersionFlyer.Angulo.RECUPERA,
                VersionFlyer.Diseno.DORADO, "{}", null, false, null, UUID.randomUUID(), AHORA);
        assertThat(dorada.getDiseno()).isEqualTo(VersionFlyer.Diseno.DORADO);

        VersionFlyer corregida = VersionFlyer.aMano(UUID.randomUUID(), campana, 3, VersionFlyer.Angulo.RECUPERA,
                VersionFlyer.Diseno.DORADO, "{}", null, null, dorada.getId(), UUID.randomUUID(), AHORA);
        assertThat(corregida.getDiseno()).isEqualTo(VersionFlyer.Diseno.DORADO);
        assertThat(corregida.getVersionBaseId()).isEqualTo(dorada.getId());
        assertThat(corregida.isDesdeChat()).isFalse();
    }

    @Test
    @DisplayName("del chat (T055): es de la IA, guarda el ángulo y el diseño que le dan y no lleva versión base")
    void delChat() {
        UUID peticion = UUID.randomUUID();
        VersionFlyer v = VersionFlyer.delChat(UUID.randomUUID(), UUID.randomUUID(), 4, VersionFlyer.Angulo.CASO,
                VersionFlyer.Diseno.CLARO, "{}", "Una sala con luz de tarde", 1, peticion, AHORA);
        assertThat(v.getOrigen()).isEqualTo(VersionFlyer.Origen.IA);
        assertThat(v.isDesdeChat()).isTrue();
        assertThat(v.getVersionBaseId()).isNull();
        assertThat(v.getDiseno()).isEqualTo(VersionFlyer.Diseno.CLARO);
        assertThat(v.getAngulo()).isEqualTo(VersionFlyer.Angulo.CASO);
        assertThat(v.getTitularSobra()).isEqualTo(1);
        assertThat(v.getIdPeticion()).isEqualTo(peticion);
        assertThat(v.isSinCaso()).isFalse();

        assertThatThrownBy(() -> VersionFlyer.delChat(UUID.randomUUID(), UUID.randomUUID(), 1,
                VersionFlyer.Angulo.CASO, null, "{}", null, null, UUID.randomUUID(), AHORA))
                .isInstanceOf(NullPointerException.class);
    }
}
