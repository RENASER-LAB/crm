package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo.Severidad;
import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo.Tipo;
import com.renaser.crm.renaser_crm.campanas.revision.DatosEvento;
import com.renaser.crm.renaser_crm.campanas.revision.DetectorFormulario;
import com.renaser.crm.renaser_crm.campanas.revision.HallazgoPropuesto;
import com.renaser.crm.renaser_crm.campanas.revision.LectorLanding;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class DetectorFormularioTest {

    private final DetectorFormulario detector = new DetectorFormulario();
    private final LectorLanding lector = new LectorLanding();

    private List<HallazgoPropuesto> revisar(String html, DatosEvento evento) {
        return detector.detectar(lector.leer(html), evento);
    }

    @Test
    @DisplayName("las landings reales tienen todo lo que registro.js necesita")
    void completas() {
        assertThat(revisar(Fixtures.landing("v8-hero.html"), Fixtures.renaserWeek())).isEmpty();
        assertThat(revisar(Fixtures.landing("verde-v2.html"), Fixtures.renaserWeek())).isEmpty();
    }

    @Test
    @DisplayName("sin #phone: bloquea y dice que falta phone")
    void sinTelefono() {
        String html = Fixtures.landing("v8-hero.html").replace("id=\"phone\"", "id=\"telefono\"");

        assertThat(revisar(html, Fixtures.renaserWeek())).singleElement().satisfies(h -> {
            assertThat(h.tipo()).isEqualTo(Tipo.FORMULARIO_INCOMPLETO);
            assertThat(h.severidad()).isEqualTo(Severidad.BLOQUEANTE);
            assertThat(h.esperado()).isEqualTo("Faltan: phone");
            assertThat(h.sugerencia()).contains("<input id=\"phone\">");
        });
    }

    @Test
    @DisplayName("sin formulario: una sola incongruencia con todo lo que falta")
    void sinFormulario() {
        assertThat(revisar("<html><body><h1>Jueves 17</h1></body></html>", Fixtures.renaserWeek()))
                .singleElement().extracting(HallazgoPropuesto::esperado)
                .isEqualTo("Faltan: form, fullname, email, phone, session");
    }

    @Test
    @DisplayName("sin selector de sesion: bloquea si la campaña no tiene dia, pasa si lo tiene")
    void sinSelector() {
        String html = "<html><body><form><input id=\"fullname\"><input id=\"email\"><input id=\"phone\"></form></body></html>";
        DatosEvento evento = Fixtures.renaserWeek();

        assertThat(revisar(html, evento)).singleElement().extracting(HallazgoPropuesto::esperado)
                .isEqualTo("Faltan: session");
        assertThat(revisar(html, evento.conDiaCampana(evento.dias().getFirst().id()))).isEmpty();
    }
}
