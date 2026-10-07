package com.renaser.crm.renaser_crm.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Fechas y horas para personas (specs/003, T005), las mismas en WhatsApp y en el flyer. */
class FormatoParaPersonasTest {

    private static LocalDate d(String iso) {
        return LocalDate.parse(iso);
    }

    @ParameterizedTest
    @CsvSource({
            "17:00,5:00 p. m.",
            "09:30,9:30 a. m.",
            "12:00,12:00 p. m.",
            "00:15,12:15 a. m.",
            "21:05,9:05 p. m."
    })
    @DisplayName("hora: como se dice en Perú, con «a. m.» y «p. m.»")
    void hora(String hora, String esperado) {
        assertThat(FormatoParaPersonas.hora(LocalTime.parse(hora))).isEqualTo(esperado);
    }

    @Test
    @DisplayName("fecha: «sábado 26 de setiembre», con el mes 9 como en Perú")
    void fecha() {
        assertThat(FormatoParaPersonas.fecha(d("2026-09-26"))).isEqualTo("sábado 26 de setiembre");
        assertThat(FormatoParaPersonas.fecha(d("2026-10-01"))).isEqualTo("jueves 1 de octubre");
    }

    @Test
    @DisplayName("fecha: igual que el formato que usaba ParametrosPlantilla, día por día de un año bisiesto")
    void mismaSalidaQueAntes() {
        DateTimeFormatter antes = DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", Locale.forLanguageTag("es-PE"));
        for (LocalDate dia = d("2028-01-01"); dia.getYear() == 2028; dia = dia.plusDays(1)) {
            assertThat(FormatoParaPersonas.fecha(dia)).isEqualTo(dia.format(antes));
        }
    }

    @Test
    @DisplayName("fecha: no depende del idioma configurado en la máquina")
    void sinDependerDelLocaleDeLaJvm() {
        Locale original = Locale.getDefault();
        try {
            Locale.setDefault(Locale.US);
            assertThat(FormatoParaPersonas.fecha(d("2026-09-26"))).isEqualTo("sábado 26 de setiembre");
            assertThat(FormatoParaPersonas.hora(LocalTime.of(17, 0))).isEqualTo("5:00 p. m.");
        } finally {
            Locale.setDefault(original);
        }
    }

    @Test
    @DisplayName("fechas: cada día con su nombre y el mes una sola vez")
    void fechasDelMismoMes() {
        assertThat(FormatoParaPersonas.fechas(List.of(d("2026-09-26"))))
                .isEqualTo("sábado 26 de setiembre");
        assertThat(FormatoParaPersonas.fechas(List.of(d("2026-09-25"), d("2026-09-26"))))
                .isEqualTo("viernes 25 y sábado 26 de setiembre");
        assertThat(FormatoParaPersonas.fechas(List.of(d("2026-09-25"), d("2026-09-26"), d("2026-09-27"))))
                .isEqualTo("viernes 25, sábado 26 y domingo 27 de setiembre");
        assertThat(FormatoParaPersonas.fechas(List.of(d("2026-12-04"), d("2026-12-11"))))
                .isEqualTo("viernes 4 y viernes 11 de diciembre");
    }

    @Test
    @DisplayName("fechas: si cambia el mes, cada mes va con sus días")
    void fechasEntreMeses() {
        assertThat(FormatoParaPersonas.fechas(List.of(d("2026-09-30"), d("2026-10-01"))))
                .isEqualTo("miércoles 30 de setiembre y jueves 1 de octubre");
        assertThat(FormatoParaPersonas.fechas(List.of(d("2026-09-29"), d("2026-09-30"), d("2026-10-01"))))
                .isEqualTo("martes 29, miércoles 30 de setiembre y jueves 1 de octubre");
        assertThat(FormatoParaPersonas.fechas(List.of(d("2026-12-31"), d("2027-01-01"))))
                .isEqualTo("jueves 31 de diciembre y viernes 1 de enero");
    }

    @Test
    @DisplayName("fechas: ordena, quita repetidos y nulos; sin ninguna fecha no inventa nada")
    void fechasDesordenadas() {
        assertThat(FormatoParaPersonas.fechas(Arrays.asList(d("2026-09-27"), null, d("2026-09-25"), d("2026-09-27"))))
                .isEqualTo("viernes 25 y domingo 27 de setiembre");
        assertThatThrownBy(() -> FormatoParaPersonas.fechas(List.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FormatoParaPersonas.fechas(null)).isInstanceOf(IllegalArgumentException.class);
    }
}
