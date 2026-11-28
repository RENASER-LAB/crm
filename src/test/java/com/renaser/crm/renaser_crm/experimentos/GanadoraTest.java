package com.renaser.crm.renaser_crm.experimentos;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.experimentos.dominio.Ganadora;
import com.renaser.crm.renaser_crm.experimentos.dominio.Ganadora.Veredicto;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Spec 043, C-01 (FR-14, Q-B2): ganadora solo con 100 medidos por variante, z de dos proporciones al 95 % y 5 puntos de diferencia. */
class GanadoraTest {

    @Test
    @DisplayName("con 99 medidos en una variante faltan envíos: dice cuántos y no declara ganadora aunque la diferencia sea enorme")
    void faltanEnvios() {
        var r = Ganadora.decidir(99, 10, 100, 90);
        assertThat(r.veredicto()).isEqualTo(Veredicto.FALTAN_ENVIOS);
        assertThat(r.faltan()).isEqualTo(1);
        assertThat(Ganadora.decidir(40, 1, 50, 2).faltan()).isEqualTo(60);
    }

    @Test
    @DisplayName("con 100 y 100 y una diferencia clara gana la mejor")
    void ganaB() {
        assertThat(Ganadora.decidir(100, 20, 100, 45).veredicto()).isEqualTo(Veredicto.GANADORA_B);
        assertThat(Ganadora.decidir(100, 45, 100, 20).veredicto()).isEqualTo(Veredicto.GANADORA_A);
        assertThat(Ganadora.decidir(100, 20, 100, 45).faltan()).isZero();
    }

    @Test
    @DisplayName("límite de los 5 puntos: 5,0 puntos con z suficiente gana; 4,9 no")
    void cincoPuntos() {
        assertThat(Ganadora.decidir(1000, 500, 1000, 550).veredicto()).isEqualTo(Veredicto.GANADORA_B);
        assertThat(Ganadora.decidir(1000, 500, 1000, 549).veredicto()).isEqualTo(Veredicto.SIN_DIFERENCIA);
    }

    @Test
    @DisplayName("diez puntos con pocos envíos no alcanzan z de 1,96: no es ganadora")
    void zInsuficiente() {
        assertThat(Ganadora.decidir(100, 50, 100, 60).veredicto()).isEqualTo(Veredicto.SIN_DIFERENCIA);
    }

    @Test
    @DisplayName("un empate, o nadie avanzando, no declara ganadora y no divide por cero")
    void empate() {
        assertThat(Ganadora.decidir(100, 30, 100, 30).veredicto()).isEqualTo(Veredicto.SIN_DIFERENCIA);
        assertThat(Ganadora.decidir(100, 0, 100, 0).veredicto()).isEqualTo(Veredicto.SIN_DIFERENCIA);
        assertThat(Ganadora.decidir(100, 100, 100, 100).veredicto()).isEqualTo(Veredicto.SIN_DIFERENCIA);
    }
}
