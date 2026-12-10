package com.renaser.crm.renaser_crm.shared;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LectorCsvTest {

    @Test
    void leeComasComillasYSaltosDentroDeUnaCelda() {
        var tabla = LectorCsv.leer("a,b\n\"uno, dos\",\"tres\ncuatro\"\n\"con \"\"comillas\"\"\",x\n");

        assertThat(tabla).hasSize(3);
        assertThat(tabla.get(1)).containsExactly("uno, dos", "tres\ncuatro");
        assertThat(tabla.get(2)).containsExactly("con \"comillas\"", "x");
    }

    @Test
    void elSeparadorSeDecideConLaCabeceraYElBomSeIgnora() {
        var tabla = LectorCsv.leer("﻿telefono;acepto\r\n987654321;sí\r\n");

        assertThat(tabla).containsExactly(java.util.List.of("telefono", "acepto"), java.util.List.of("987654321", "sí"));
    }

    @Test
    void ignoraLasFilasEnBlancoSueltas() {
        assertThat(LectorCsv.leer("a,b\n\n1,2\n")).hasSize(2);
    }
}
