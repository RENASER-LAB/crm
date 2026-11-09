package com.renaser.crm.renaser_crm.interesados;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.interesados.dominio.Etapa;
import com.renaser.crm.renaser_crm.interesados.dominio.TextoDeInteres;
import com.renaser.crm.renaser_crm.interesados.dominio.TextoDeInteres.Evento;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Las palabras del mensaje de interés (specs/026), sin Spring. */
class TextoDeInteresTest {

    @Test
    void juntaLosNombresConOHastaTresYDespuesDiceCuantosMas() {
        assertThat(TextoDeInteres.nombres(List.of("A"))).isEqualTo("A");
        assertThat(TextoDeInteres.nombres(List.of("A", "B"))).isEqualTo("A o B");
        assertThat(TextoDeInteres.nombres(List.of("A", "B", "C"))).isEqualTo("A, B o C");
        assertThat(TextoDeInteres.nombres(List.of("A", "B", "C", "D"))).isEqualTo("A, B o 2 eventos más");
        assertThat(TextoDeInteres.nombres(List.of("A", "B", "C", "D", "E"))).isEqualTo("A, B o 3 eventos más");
    }

    @Test
    void elDiaSeLeeComoSabadoQuinceDeNoviembre() {
        assertThat(TextoDeInteres.dia(LocalDateTime.of(2026, 11, 15, 18, 0))).isEqualTo("dom 15/11 18:00");
        assertThat(TextoDeInteres.dia(LocalDateTime.of(2026, 11, 14, 9, 5))).isEqualTo("sáb 14/11 09:05");
    }

    @Test
    void elPrecioSaleEnSolesConDosDecimalesYNuloSiEsGratis() {
        assertThat(TextoDeInteres.precio(new BigDecimal("30"), "PEN")).isEqualTo("S/ 30.00");
        assertThat(TextoDeInteres.precio(new BigDecimal("30.5"), null)).isEqualTo("S/ 30.50");
        assertThat(TextoDeInteres.precio(new BigDecimal("20"), "usd")).isEqualTo("USD 20.00");
        assertThat(TextoDeInteres.precio(null, "PEN")).isNull();
    }

    @Test
    void elPrimerNombreNoLlevaSaltosNiEspaciosDeMas() {
        assertThat(TextoDeInteres.primerNombre("  Ana\tMaría  Pérez ")).isEqualTo("Ana");
    }

    @Test
    void unEventoEnDiaUsaLaPlantillaDelDia() {
        var t = TextoDeInteres.armar("Ana Pérez", List.of(new Evento("Taller", Etapa.DIA, "sáb 15/11 18:00")));
        assertThat(t.plantilla()).isEqualTo("interes_evento_dia");
        assertThat(t.variables()).containsEntry("1", "Ana").containsEntry("2", "Taller").containsEntry("3", "sáb 15/11 18:00");
        assertThat(t.normal()).isEqualTo("Hola Ana 👋 Vimos que elegiste *Taller* (sáb 15/11 18:00). ¿Te ayudo a terminar tu inscripción?");
    }

    @Test
    void unEventoEnDatosOVariosUsanLaPlantillaDeLaLista() {
        var uno = TextoDeInteres.armar("Ana", List.of(new Evento("Taller", Etapa.DATOS, null)));
        assertThat(uno.plantilla()).isEqualTo("interes_evento");
        assertThat(uno.normal()).isEqualTo("Hola Ana 👋 ¿Te interesa *Taller*? ¿Te ayudo a inscribirte?");
        var dos = TextoDeInteres.armar("Ana", List.of(new Evento("A", Etapa.DIA, "x"), new Evento("B", Etapa.DIA, "y")));
        assertThat(dos.plantilla()).isEqualTo("interes_evento");
        assertThat(dos.variables()).containsEntry("2", "A o B");
    }
}
