package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.campanas.aplicacion.GestionVariantes;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Las landings de marketing llegan como el bloque que se pega en Systeme.io, sin <html> ni <body>. */
class FragmentoHtmlTest {

    private static String completar(String html) {
        return new String(GestionVariantes.completarDocumento(html.getBytes(StandardCharsets.UTF_8)),
                StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("un fragmento se envuelve en un documento con UTF-8 y viewport")
    void fragmento() {
        String doc = completar("<style>.a{}</style>\n<div id=\"renaser-week\">Sábado 26</div>\n<script>x()</script>");

        assertThat(doc).startsWith("<!doctype html>\n<html lang=\"es\">\n<head>\n<meta charset=\"utf-8\">");
        assertThat(doc).contains("name=\"viewport\"").contains("<body>\n<style>.a{}</style>").endsWith("</body>\n</html>\n");
    }

    @Test
    @DisplayName("la landing real de Alto Rendimiento se acepta y la revisión encuentra su formulario")
    void landingReal() {
        String doc = completar(Fixtures.landing("alto-rendimiento-26.html"));
        assertThat(doc).contains("<body>").contains("id=\"rwForm\"");
    }

    @Test
    @DisplayName("un documento completo o un texto sin etiquetas no se tocan")
    void noSeToca() {
        String completo = "<html><body><h1>Hola</h1></body></html>";
        assertThat(completar(completo)).isEqualTo(completo);
        assertThat(completar("hola, esto no es html")).isEqualTo("hola, esto no es html");
    }
}
