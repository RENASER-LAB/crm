package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.campanas.aplicacion.GestionVariantes;
import com.renaser.crm.renaser_crm.campanas.montaje.FragmentoHtml;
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

    // ------------------------------------------------------------------ para pegar en Systeme.io

    private static final String IMG = "data:image/webp;base64," + "UklGRlARAQBXRUJQVlA4IEQRAQCw".repeat(20_000) + "==";

    @Test
    @DisplayName("la página final completa queda como el bloque de Systeme.io: estilos, div y guiones, sin envoltorio")
    void paraPegarDesdeDocumento() {
        String cuerpo = "<style>#renaser-week{--img-hero:url(" + IMG + ")}</style>\n"
                + "<style id=\"kelin-fix\">#renaser-week .hero{min-height:100vh}</style>\n"
                + "<div id=\"renaser-week\"><img src=\"" + IMG + "\" alt=\"\"><header>Sábado 26</header></div>\n"
                + "<script>var RenaserRegistro=1;</script>\n"
                + "<script src=\"https://crm.prueba/l/abc/medicion.js?v=2\" async></script>";
        String doc = completar(cuerpo);

        String fragmento = FragmentoHtml.paraPegar(doc);

        assertThat(fragmento).isEqualTo(cuerpo + "\n");
        assertThat(fragmento).startsWith("<style>#renaser-week{").endsWith("</script>\n");
        assertThat(fragmento).doesNotContainPattern("(?i)<!doctype|<html|<head[\\s>]|</head\\s*>|<body|</body|<meta");
        assertThat(fragmento).contains("<style id=\"kelin-fix\">").contains(IMG);
    }

    @Test
    @DisplayName("del <head> pasan los estilos, las fuentes y los guiones; charset, viewport, title y meta no")
    void paraPegarRescataElHead() {
        String doc = "<!DOCTYPE html>\n<HTML lang=\"es\">\n<head>\n<meta charset=\"utf-8\">\n"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n<title>RENASER</title>\n"
                + "<link rel=\"preconnect\" href=\"https://fonts.gstatic.com\" crossorigin>\n"
                + "<link href=\"https://fonts.googleapis.com/css2?family=Inter\" rel=\"stylesheet\">\n"
                + "<style>.a{background:url(" + IMG + ")}</style>\n<script>window.x=1</script>\n"
                + "</head>\n<body class=\"oscuro\">\n<header class=\"top\">Hola</header>\n"
                + "<div id=\"renaser-week\"></div>\n</body>\n</html>\n";

        String fragmento = FragmentoHtml.paraPegar(doc);

        assertThat(fragmento).startsWith("<link rel=\"preconnect\"")
                .contains("<link href=\"https://fonts.googleapis.com/css2?family=Inter\" rel=\"stylesheet\">")
                .contains("<style>.a{background:url(" + IMG + ")}</style>\n<script>window.x=1</script>\n"
                        + "<header class=\"top\">Hola</header>\n<div id=\"renaser-week\"></div>\n")
                .doesNotContain("<title>").doesNotContain("<meta").doesNotContainIgnoringCase("<html")
                .doesNotContain("<body").doesNotContain("</body>");
        assertThat(fragmento.indexOf("<style>")).isLessThan(fragmento.indexOf("<header"));
    }

    @Test
    @DisplayName("un fragmento ya listo, con un <header> dentro, se deja igual")
    void paraPegarFragmentoNoSeToca() {
        String fragmento = "<style>.a{}</style>\n<header>Hola</header>\n<script>x()</script>";
        assertThat(FragmentoHtml.paraPegar(fragmento)).isEqualTo(fragmento);
    }

    @Test
    @DisplayName("la landing real envuelta y montada vuelve a ser el bloque que se pegó")
    void paraPegarLandingReal() {
        String real = Fixtures.landing("alto-rendimiento-26.html");
        String fragmento = FragmentoHtml.paraPegar(completar(real));
        assertThat(fragmento.toLowerCase()).doesNotContain("<body").doesNotContain("</html>");
        assertThat(fragmento).isEqualTo(real.strip() + "\n").contains("id=\"rwForm\"");
    }
}
