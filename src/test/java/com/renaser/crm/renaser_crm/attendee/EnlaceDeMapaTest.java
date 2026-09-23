package com.renaser.crm.renaser_crm.attendee;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class EnlaceDeMapaTest {

    @Test
    @DisplayName("con solo la direccion, una busqueda de Google Maps con direccion y sede")
    void soloDireccion() {
        Evento evento = evento();
        evento.actualizarLugar("Arequipa", "Calle Jerusalén 603", null, null, null);

        assertThat(DominioEventoInfoSource.enlaceDeMapa(evento))
                .isEqualTo("https://www.google.com/maps/search/?api=1&query=Calle+Jerusal%C3%A9n+603%2C+Arequipa");
    }

    @Test
    @DisplayName("el enlace que cargo el equipo manda; sin direccion ni enlace, nada")
    void enlaceCargadoOSinNada() {
        Evento conEnlace = evento();
        conEnlace.actualizarLugar("Arequipa", "Calle Jerusalén 603", "https://maps.app.goo.gl/abc", null, null);
        assertThat(DominioEventoInfoSource.enlaceDeMapa(conEnlace)).isEqualTo("https://maps.app.goo.gl/abc");

        Evento soloSede = evento();
        soloSede.actualizarLugar("Arequipa", null, null, -16.4, -71.5);
        assertThat(DominioEventoInfoSource.enlaceDeMapa(soloSede)).isNull();
    }

    private static Evento evento() {
        return new Evento(UUID.randomUUID(), "prueba", "Prueba", "Arequipa", null, null, 15, 8,
                "America/Lima", Instant.now());
    }
}
