package com.renaser.crm.renaser_crm.redes.analisis.aplicacion;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.PedidoDeExplicacion.PublicacionDelPedido;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Spec 050, FR-038: quien lee la pantalla ve títulos, no P1. */
class TitulosEnVezDeRefsTest {

    private static PublicacionDelPedido publicacion(String ref, String texto) {
        return new PublicacionDelPedido(ref, "id-" + ref, "MEJOR", LocalDate.parse("2026-11-12"), texto, Map.of(), null);
    }

    private final TitulosEnVezDeRefs titulos = TitulosEnVezDeRefs.de(new PedidoDeExplicacion("@uno", null, null, Map.of(), List.of(
            publicacion("P1", "La soberbia no grita.\nSegunda línea"),
            publicacion("P2", "Eres creador, pero debes reclamar ese poder. Eres manifestador $1"),
            publicacion("P3", "  "))));

    @Test
    @DisplayName("cada referencia se cambia por la primera línea, recortada en una palabra; sin texto, por su fecha")
    void ponerTitulos() {
        assertThat(titulos.poner("P1 registra 3.49 veces; P2, 3.28; P3, 2.62."))
                .isEqualTo("«La soberbia no grita.» registra 3.49 veces; «Eres creador, pero debes reclamar ese poder…», 3.28; la del 12/11, 2.62.");
    }

    @Test
    @DisplayName("lo que no es una referencia no cambia")
    void noTocaLoDemas() {
        assertThat(titulos.poner("El P10, MP3 y P5 siguen igual")).isEqualTo("El P10, MP3 y P5 siguen igual");
    }
}
