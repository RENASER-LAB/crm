package com.renaser.crm.renaser_crm.attendee;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Las coordenadas salen del enlace que pega el equipo, sin escribir latitudes a mano. */
class CoordenadasDeMapsTest {

    /** A donde redirige el enlace corto del evento del 26 (maps.app.goo.gl/bQcc319jPYgqAzki9). */
    private static final String LARGO = "https://www.google.com/maps/place/CLINICA+PSICOEMOCIONAL+RENASER/"
            + "@-16.3872558,-71.5318658,19.79z/data=!4m6!3m5!1s0x91424b0ef7670c67:0x1d87609da7a203db"
            + "!8m2!3d-16.3871816!4d-71.5324042!16s%2Fg%2F11shb3rtky?entry=tts";

    @Test
    void elPuntoDelLugarGanaAlCentroDeLaVista() {
        assertThat(CoordenadasDeMaps.leer(LARGO))
                .contains(new CoordenadasDeMaps.Coordenadas(-16.3871816, -71.5324042));
    }

    @Test
    void sinLugarValeElCentroDeLaVistaOUnaBusquedaPorCoordenadas() {
        assertThat(CoordenadasDeMaps.leer("https://www.google.com/maps/@-16.40,-71.53,15z"))
                .contains(new CoordenadasDeMaps.Coordenadas(-16.40, -71.53));
        assertThat(CoordenadasDeMaps.leer("https://maps.google.com/?q=-16.3871,-71.5324"))
                .contains(new CoordenadasDeMaps.Coordenadas(-16.3871, -71.5324));
    }

    @Test
    void unaBusquedaPorDireccionNoTraeCoordenadas() {
        assertThat(CoordenadasDeMaps.leer("https://www.google.com/maps/search/?api=1&query=Av.+Ejercito+101")).isEmpty();
    }

    @Test
    void reconoceUnEnlaceDeMapsSinConsultarANadie() {
        assertThat(CoordenadasDeMaps.esEnlaceDeMaps(LARGO)).isTrue();
        assertThat(CoordenadasDeMaps.esEnlaceDeMaps("https://maps.app.goo.gl/bQcc319jPYgqAzki9")).isTrue();
        assertThat(CoordenadasDeMaps.esEnlaceDeMaps("https://maps.google.com/?q=-16.3871,-71.5324")).isTrue();
        assertThat(CoordenadasDeMaps.esEnlaceDeMaps("https://www.google.com.pe/maps/place/X")).isTrue();
        // Lo que se ve roto: sin https, de otro sitio, una búsqueda de Google que no es Maps, a medio pegar.
        assertThat(CoordenadasDeMaps.esEnlaceDeMaps("maps.app.goo.gl/abc")).isFalse();
        assertThat(CoordenadasDeMaps.esEnlaceDeMaps("https://ejemplo.com/maps")).isFalse();
        assertThat(CoordenadasDeMaps.esEnlaceDeMaps("https://www.google.com/search?q=hotel")).isFalse();
        assertThat(CoordenadasDeMaps.esEnlaceDeMaps("https://maps.app.goo.gl/")).isFalse();
        assertThat(CoordenadasDeMaps.esEnlaceDeMaps("https://maps app")).isFalse();
    }

    @Test
    void soloSeConsultaAGoogleNuncaAUnHostCualquiera() {
        CoordenadasDeMaps coordenadas = new CoordenadasDeMaps(null); // si intentara salir a la red, fallaría
        assertThat(coordenadas.de("https://ejemplo.com/redirige-a-lo-que-sea")).isEmpty();
        assertThat(coordenadas.de("http://maps.app.goo.gl/sin-https")).isEmpty();
        assertThat(coordenadas.de(null)).isEmpty();
    }
}
