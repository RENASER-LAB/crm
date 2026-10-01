package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo.Severidad;
import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo.Tipo;
import com.renaser.crm.renaser_crm.campanas.revision.DatosEvento;
import com.renaser.crm.renaser_crm.campanas.revision.DetectorDiaDeCampana;
import com.renaser.crm.renaser_crm.campanas.revision.DetectorFechas;
import com.renaser.crm.renaser_crm.campanas.revision.HallazgoPropuesto;
import com.renaser.crm.renaser_crm.campanas.revision.LectorLanding;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class DetectorDiaDeCampanaTest {

    private final DetectorDiaDeCampana detector = new DetectorDiaDeCampana(new DetectorFechas());
    private final LectorLanding lector = new LectorLanding();

    private static DatosEvento campanaDel(int dia) {
        DatosEvento week = Fixtures.renaserWeek();
        return week.conDiaCampana(week.dias().get(dia - 16).id());
    }

    private List<HallazgoPropuesto> revisar(String html, DatosEvento evento) {
        return detector.detectar(lector.leer(html), evento);
    }

    @Test
    @DisplayName("v8-hero en la campaña del 16: menciona el 16 y ofrece 17-19, un aviso y ningun bloqueo")
    void v8HeroEnElDia16() {
        List<HallazgoPropuesto> h = revisar(Fixtures.landing("v8-hero.html"), campanaDel(16));

        assertThat(h).singleElement().satisfies(x -> {
            assertThat(x.tipo()).isEqualTo(Tipo.OFRECE_OTROS_DIAS);
            assertThat(x.severidad()).isEqualTo(Severidad.AVISO);
            assertThat(x.fragmento()).contains("Jueves 17", "Viernes 18", "Sábado 19").doesNotContain("Miércoles 16");
        });
    }

    @Test
    @DisplayName("campaña con varias fechas (16 a 19): el selector con esas fechas no es «otros días»")
    void campanaDeVariasFechas() {
        DatosEvento week = Fixtures.renaserWeek();
        DatosEvento campana = week.conDiasCampana(week.dias().getFirst().id(),
                Set.copyOf(week.dias().stream().map(DatosEvento.Dia::id).toList()));

        assertThat(revisar(Fixtures.landing("v8-hero.html"), campana)).isEmpty();
    }

    @Test
    @DisplayName("campaña del 17 y 18: menciona solo el 18 y no bloquea; ofrecer el 16 y el 19 sí avisa")
    void otraFechaDeLaCampanaCuentaComoMencionada() {
        DatosEvento week = Fixtures.renaserWeek();
        DatosEvento campana = week.conDiasCampana(week.dias().get(1).id(),
                Set.of(week.dias().get(1).id(), week.dias().get(2).id()));
        String html = "<html><body><h1>Viernes 18</h1><form><select id=\"session\">"
                + "<option>Miércoles 16</option><option>Viernes 18</option><option>Sábado 19</option></select></form></body></html>";

        assertThat(revisar(html, campana)).singleElement().satisfies(x -> {
            assertThat(x.tipo()).isEqualTo(Tipo.OFRECE_OTROS_DIAS);
            assertThat(x.fragmento()).contains("Miércoles 16", "Sábado 19").doesNotContain("Viernes 18");
        });
    }

    @Test
    @DisplayName("una landing que no menciona el dia de su campaña bloquea")
    void diaAusente() {
        String html = "<html><body><h1>Poder Creador — Sábado 19</h1><form><select id=\"session\">"
                + "<option>Sábado 19</option></select></form></body></html>";

        List<HallazgoPropuesto> h = revisar(html, campanaDel(16));

        // Además avisa de que el selector ofrece el 19: son dos problemas distintos.
        assertThat(h).extracting(HallazgoPropuesto::tipo)
                .containsExactly(Tipo.DIA_DE_CAMPANA_AUSENTE, Tipo.OFRECE_OTROS_DIAS);
        assertThat(h.getFirst()).satisfies(x -> {
            assertThat(x.tipo()).isEqualTo(Tipo.DIA_DE_CAMPANA_AUSENTE);
            assertThat(x.severidad()).isEqualTo(Severidad.BLOQUEANTE);
            assertThat(x.esperado()).contains("miércoles 16");
        });
    }

    @Test
    @DisplayName("una campaña de todo el evento no se revisa por dia")
    void sinDia() {
        assertThat(revisar(Fixtures.landing("v8-hero.html"), Fixtures.renaserWeek())).isEmpty();
    }

    @Test
    @DisplayName("un selector que solo ofrece el dia de la campaña no avisa")
    void soloSuDia() {
        String html = "<html><body><h1>Riqueza · MIÉ. 16</h1><form><select id=\"session\">"
                + "<option>Miércoles 16 — 7 p. m.</option></select></form></body></html>";

        assertThat(revisar(html, campanaDel(16))).isEmpty();
    }
}
