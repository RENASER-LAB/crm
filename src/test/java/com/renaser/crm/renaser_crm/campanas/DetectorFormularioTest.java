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
    @DisplayName("otros ids con el mismo formulario: se reconoce igual, ya no hacen falta #phone ni #fullname")
    void otrosIds() {
        String html = Fixtures.landing("v8-hero.html").replace("\"phone\"", "\"wsp-lead\"")
                .replace("\"fullname\"", "\"campo-1\"");

        assertThat(revisar(html, Fixtures.renaserWeek())).isEmpty();
    }

    @Test
    @DisplayName("un telefono que no dice lo que es: bloquea y explica como marcarlo")
    void sinTelefono() {
        String html = "<html><body><form><label for=\"n\">Nombre</label><input id=\"n\">"
                + "<label for=\"x\">Dato</label><input id=\"x\" type=\"text\"></form></body></html>";
        DatosEvento evento = Fixtures.renaserWeek();

        assertThat(revisar(html, evento.conDiaCampana(evento.dias().getFirst().id()))).singleElement().satisfies(h -> {
            assertThat(h.tipo()).isEqualTo(Tipo.FORMULARIO_INCOMPLETO);
            assertThat(h.severidad()).isEqualTo(Severidad.BLOQUEANTE);
            assertThat(h.esperado()).isEqualTo("Faltan: teléfono / WhatsApp");
            assertThat(h.sugerencia()).contains("WhatsApp");
        });
    }

    @Test
    @DisplayName("sin formulario: una sola incongruencia con todo lo que falta")
    void sinFormulario() {
        assertThat(revisar("<html><body><h1>Jueves 17</h1></body></html>", Fixtures.renaserWeek()))
                .singleElement().extracting(HallazgoPropuesto::esperado)
                .isEqualTo("Faltan: formulario, nombre, teléfono / WhatsApp, sesión (fecha)");
    }

    @Test
    @DisplayName("sin selector de sesion: bloquea si la campaña no tiene dia, pasa si lo tiene")
    void sinSelector() {
        String html = "<html><body><form><input id=\"fullname\"><input id=\"email\"><input id=\"phone\"></form></body></html>";
        DatosEvento evento = Fixtures.renaserWeek();

        assertThat(revisar(html, evento)).singleElement().extracting(HallazgoPropuesto::esperado)
                .isEqualTo("Faltan: sesión (fecha)");
        assertThat(revisar(html, evento.conDiaCampana(evento.dias().getFirst().id()))).isEmpty();
    }
}
