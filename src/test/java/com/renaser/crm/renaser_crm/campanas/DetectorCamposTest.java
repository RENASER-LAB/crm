package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.campanas.revision.FormularioDetectado;
import com.renaser.crm.renaser_crm.campanas.revision.LectorLanding;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Diseño entrega su HTML tal cual: el formulario se reconoce por lo que dice cada campo, no por un
 * id fijo. Los casos son landings reales de RENASER.
 */
class DetectorCamposTest {

    private final LectorLanding lector = new LectorLanding();

    @Test
    @DisplayName("Alto Rendimiento: formulario por pasos con ids propios, radios y sesion oculta")
    void altoRendimiento() {
        FormularioDetectado f = lector.formulario(Fixtures.landing("alto-rendimiento-26.html"));

        assertThat(f.formulario()).isEqualTo("#rwForm");
        assertThat(f.nombre()).isEqualTo("#rwNombre");
        assertThat(f.correo()).isEqualTo("#rwMail");
        assertThat(f.telefono()).isEqualTo("#rwTel");
        assertThat(f.apellido()).isNull();
        // La sesion es el <select> oculto de una sola opcion, no los radios de «¿como te enteraste?».
        assertThat(f.sesion()).isEqualTo(new FormularioDetectado.Sesion("SELECT", "#sesion"));
        assertThat(f.opciones()).containsExactly("Sistema de Alto Rendimiento — Sábado 26 · 5:00 PM");
        // El boton final, no «Siguiente» ni «Atrás»: en un formulario por pasos solo ese registra.
        assertThat(f.envio()).isEqualTo("#rwBtn");
        assertThat(f.faltantes(false)).isEmpty();
    }

    @Test
    @DisplayName("landings de RENASER WEEK: los ids de siempre siguen funcionando")
    void renaserWeek() {
        FormularioDetectado hero = lector.formulario(Fixtures.landing("v8-hero.html"));
        assertThat(hero.nombre()).isEqualTo("#fullname");
        assertThat(hero.telefono()).isEqualTo("#phone");
        assertThat(hero.correo()).isEqualTo("#email");
        assertThat(hero.sesion()).isEqualTo(new FormularioDetectado.Sesion("SELECT", "#session"));
        // Su boton es type="button" con el guion de diseño detras: se reconoce por lo que dice.
        assertThat(hero.envio()).isEqualTo("#continueBtn");

        FormularioDetectado verde = lector.formulario(Fixtures.landing("verde-v2.html"));
        assertThat(verde.faltantes(false)).isEmpty();
        assertThat(verde.envio()).isNotNull();
    }

    @Test
    @DisplayName("nombre y apellido separados, sesion con radios de fechas")
    void apellidoYRadios() {
        String html = """
                <html><body><form id="f">
                  <input name="first_name" autocomplete="given-name">
                  <label for="ap">Apellidos</label><input id="ap">
                  <input name="cel" inputmode="tel" placeholder="Tu celular">
                  <p>Elige tu fecha</p>
                  <label><input type="radio" name="turno" value="a"> Jueves 2 · 6:00 p. m.</label>
                  <label><input type="radio" name="turno" value="b"> Viernes 3 · 6:00 p. m.</label>
                  <label><input type="radio" name="como" value="x"> Por un anuncio</label>
                  <button>Quiero mi lugar</button>
                </form></body></html>""";
        FormularioDetectado f = lector.formulario(html);
        Document doc = Jsoup.parse(html);

        assertThat(doc.selectFirst(f.nombre()).attr("name")).isEqualTo("first_name");
        assertThat(f.apellido()).isEqualTo("#ap");
        assertThat(doc.selectFirst(f.telefono()).attr("name")).isEqualTo("cel");
        assertThat(f.correo()).isNull();
        assertThat(f.sesion().tipo()).isEqualTo("RADIO");
        assertThat(f.sesion().selector()).endsWith("input[type=radio][name=\"turno\"]");
        assertThat(f.opciones()).containsExactly("Jueves 2 · 6:00 p. m.", "Viernes 3 · 6:00 p. m.");
        assertThat(f.envio()).isNotNull();
    }

    @Test
    @DisplayName("sin señales claras no adivina: mejor bloquear que registrar el correo como telefono")
    void noAdivina() {
        FormularioDetectado f = lector.formulario(
                "<html><body><form><input id=\"a\"><input id=\"b\"></form></body></html>");

        assertThat(f.hayFormulario()).isTrue();
        assertThat(f.nombre()).isNull();
        assertThat(f.telefono()).isNull();
    }
}
