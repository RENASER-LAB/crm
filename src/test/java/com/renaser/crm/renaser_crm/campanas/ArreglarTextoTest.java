package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo.Tipo;
import com.renaser.crm.renaser_crm.campanas.montaje.ReemplazoEnHtml;
import com.renaser.crm.renaser_crm.campanas.revision.DatosEvento;
import com.renaser.crm.renaser_crm.campanas.revision.DetectorFechas;
import com.renaser.crm.renaser_crm.campanas.revision.PropuestasDeArreglo;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** El botón «Arreglar»: la fecha nueva en el estilo de la vieja, y cambiada solo donde se lee. */
class ArreglarTextoTest {

    private static final LocalDate MIE_30 = LocalDate.of(2026, 9, 30);

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource(delimiter = '|', value = {
            "Vie. 18 | Mié. 30",
            "SÁB. 19 | MIÉ. 30",
            "Sábado 19 de septiembre | Miércoles 30 de septiembre",
            "Jueves 17 de setiembre de 2026 | Miércoles 30 de setiembre de 2026",
            "19 SEPTIEMBRE | 30 SEPTIEMBRE",
            "19/09 | 30/09",
            "09/09/2026 | 30/09/2026",
    })
    @DisplayName("la fecha nueva sale con el mismo estilo que la vieja")
    void mismoEstilo(String antes, String despues) {
        assertThat(DetectorFechas.reescribir(antes, MIE_30)).isEqualTo(despues);
    }

    @Test
    @DisplayName("cambia de mes con la misma forma: completo, abreviado y mayusculas")
    void otroMes() {
        LocalDate vie2 = LocalDate.of(2026, 10, 2);
        assertThat(DetectorFechas.reescribir("Sábado 26 de septiembre", vie2)).isEqualTo("Viernes 2 de octubre");
        assertThat(DetectorFechas.reescribir("26 SEP", vie2)).isEqualTo("2 OCT");
        assertThat(DetectorFechas.reescribir("hola", vie2)).isEqualTo("hola");
    }

    @Test
    @DisplayName("reemplaza en el texto y en el selector, nunca en scripts, estilos ni comentarios")
    void soloDondeSeLee() {
        String html = "<h1>Vie.&nbsp;18</h1><!-- Vie. 18 --><script>var d='Vie. 18'</script>"
                + "<style>/* Vie. 18 */</style><option value=\"Vie. 18\">Vie.\n  18</option>";

        ReemplazoEnHtml.Resultado r = ReemplazoEnHtml.reemplazar(html, "Vie. 18", "Mié. 30");

        assertThat(r.reemplazos()).isEqualTo(3);
        assertThat(r.html()).isEqualTo("<h1>Mié. 30</h1><!-- Vie. 18 --><script>var d='Vie. 18'</script>"
                + "<style>/* Vie. 18 */</style><option value=\"Mié. 30\">Mié. 30</option>");
    }

    @Test
    @DisplayName("lo escrito en la consola va como texto: no puede meter etiquetas en la landing")
    void escapa() {
        assertThat(ReemplazoEnHtml.reemplazar("<p>Sede X</p>", "Sede X", "<b>Sede</b> & más").html())
                .isEqualTo("<p>&lt;b&gt;Sede&lt;/b&gt; &amp; más</p>");
    }

    @Test
    @DisplayName("un fragmento partido por etiquetas no se encuentra: se informa, no se adivina")
    void partido() {
        assertThat(ReemplazoEnHtml.reemplazar("<p>Mié. <b>16</b></p>", "Mié. 16", "Mié. 30").reemplazos()).isZero();
    }

    @Test
    @DisplayName("propuestas: una por dia del evento, la del dia de la campaña primero; el formulario no se arregla asi")
    void propuestas() {
        UUID d30 = UUID.randomUUID();
        UUID d2 = UUID.randomUUID();
        DatosEvento evento = new DatosEvento(UUID.randomUUID(), "ar", "Alto Rendimiento", "Arequipa", null,
                ZoneId.of("America/Lima"), List.of(
                        new DatosEvento.Dia(d30, MIE_30, LocalTime.of(18, 0), LocalTime.of(23, 59)),
                        new DatosEvento.Dia(d2, LocalDate.of(2026, 10, 2), LocalTime.of(18, 0), LocalTime.of(23, 59))))
                .conDiaCampana(d2);
        PropuestasDeArreglo propuestas = new PropuestasDeArreglo(new DetectorFechas());

        assertThat(propuestas.de(Tipo.FECHA_FUERA_DEL_EVENTO, "Sáb. 26", "Usa uno de los días del evento", evento))
                .extracting(PropuestasDeArreglo.Propuesta::texto, PropuestasDeArreglo.Propuesta::etiqueta)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("Vie. 2", "Viernes 02/10"),
                        org.assertj.core.groups.Tuple.tuple("Mié. 30", "Miércoles 30/09"));
        assertThat(propuestas.de(Tipo.DIA_SEMANA_INCORRECTO, "Jueves 30", "Miércoles 30", evento))
                .extracting(PropuestasDeArreglo.Propuesta::texto).startsWith("Miércoles 30");
        // Visto con la landing real: «Sábado 26» en un evento de octubre. El detector lee «26 de
        // octubre» (lunes) y sugiere «Lunes 26», que no es del evento: no se ofrece.
        assertThat(propuestas.de(Tipo.DIA_SEMANA_INCORRECTO, "Sábado 26", "Lunes 26", evento))
                .extracting(PropuestasDeArreglo.Propuesta::texto).containsExactly("Viernes 2", "Miércoles 30");
        assertThat(propuestas.de(Tipo.SEDE_DISTINTA, "Lima", "Usa la sede del evento", evento)).isEmpty();
        assertThat(propuestas.de(Tipo.FORMULARIO_INCOMPLETO, "Formulario de registro", "x", evento)).isEmpty();
        assertThat(PropuestasDeArreglo.arreglable(Tipo.FORMULARIO_INCOMPLETO)).isFalse();
    }
}
