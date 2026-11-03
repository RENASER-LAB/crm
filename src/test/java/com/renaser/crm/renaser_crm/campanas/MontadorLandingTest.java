package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.renaser.crm.renaser_crm.campanas.revision.LectorLanding;
import com.renaser.crm.renaser_crm.campanas.montaje.GuionNoDisponibleException;
import com.renaser.crm.renaser_crm.campanas.montaje.GuionRegistro;
import com.renaser.crm.renaser_crm.campanas.montaje.MontadorLanding;
import com.renaser.crm.renaser_crm.campanas.montaje.MontadorLanding.Modo;
import com.renaser.crm.renaser_crm.campanas.revision.HuellaEvento;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class MontadorLandingTest {

    private static final MontadorLanding.Config CONFIG = new MontadorLanding.Config("https://crm.prueba",
            "https://crm.prueba", "2026-09-v1", "Autorizo a RENASER…", "+51");

    private final MontadorLanding montador = new MontadorLanding(new GuionRegistro(), JsonMapper.builder().build(), new LectorLanding());

    private static Map<String, MontadorLanding.Sesion> sesiones() {
        Map<String, MontadorLanding.Sesion> s = new LinkedHashMap<>();
        s.put("Riqueza con Propósito — Miércoles 16 de septiembre", new MontadorLanding.Sesion("2026-09-16", "renaser-week"));
        s.put("Poder Creador — Sábado 19 de septiembre", new MontadorLanding.Sesion("2026-09-19", "renaser-week"));
        return s;
    }

    private String montar(String html, Modo modo) {
        return montador.montar(new MontadorLanding.Entrada(html, modo, sesiones(), "7k2m9qxa", 2, CONFIG));
    }

    /** Lo inyectado: del {@code <style>} del guion al cierre de su {@code <script>}. */
    private static String sinBloque(String montado) {
        int desde = montado.indexOf("<style>.renaser-listo");
        int hasta = montado.indexOf("</script>\n", desde) + "</script>\n".length();
        return montado.substring(0, desde) + montado.substring(hasta);
    }

    @Test
    @DisplayName("fuera del bloque inyectado, un HTML que no hay que encauzar queda igual byte a byte")
    void intacto() {
        String html = "<!doctype html>\n<html lang=\"es\"><head>\n<meta name=\"viewport\" content=\"width=device-width\">"
                + "<title>X</title></head>\n<body class='a'>  <form><input id=\"fullname\"></form>\n</body>\n</html>\n";

        String montado = montar(html, Modo.FINAL);

        assertThat(sinBloque(montado)).isEqualTo(html);
        assertThat(montado.indexOf("RenaserRegistro.iniciarRegistro(")).isLessThan(montado.indexOf("</body>"));
    }

    @Test
    @DisplayName("landing verde real: solo cambian los enlaces al grupo y la nota de Systeme.io, el resto es identico")
    void landingReal() {
        String html = Fixtures.landing("verde-v2.html");

        String montado = sinBloque(montar(html, Modo.FINAL));

        // El data-whatsapp del <form> se queda: registro.js intercepta el envío antes que diseño.
        assertThat(montado).doesNotContain("href=\"https://chat.whatsapp.com").doesNotContain("configura este");
        assertThat(montado).contains("href=\"#registro\"");
        // Cada trozo entre los puntos tocados aparece tal cual y en orden.
        String[] trozos = html.split("<a[^>]*href=\"https://chat\\.whatsapp\\.com/[^\"]*\"[^>]*>"
                + "|<div class=\"(?:micro|note)\">[^<]*Systeme\\.io[^<]*</div>");
        int desde = 0;
        for (String trozo : trozos) {
            int donde = montado.indexOf(trozo, desde);
            assertThat(donde).as("trozo intacto").isGreaterThanOrEqualTo(desde);
            desde = donde + trozo.length();
        }
        assertThat(desde).isEqualTo(montado.length());
    }

    @Test
    @DisplayName("dos montajes con las mismas entradas dan el mismo sha")
    void reproducible() {
        String html = Fixtures.landing("v8-hero.html");

        String a = montar(html, Modo.FINAL);
        String b = montar(html, Modo.FINAL);

        assertThat(HuellaEvento.sha256(a.getBytes(StandardCharsets.UTF_8)))
                .isEqualTo(HuellaEvento.sha256(b.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    @DisplayName("la configuracion lleva endpoint, sesiones en orden, codigo, version y modo")
    void configuracion() {
        String montado = montar(Fixtures.landing("v8-hero.html"), Modo.FINAL);

        assertThat(montado).contains("RenaserRegistro.iniciarRegistro({\"apiBase\":\"https://crm.prueba\","
                + "\"baseEntrada\":\"https://crm.prueba\",\"sesiones\":{\"Riqueza con Propósito — Miércoles 16 de "
                + "septiembre\":{\"fecha\":\"2026-09-16\",\"eventoSlug\":\"renaser-week\"},");
        assertThat(montado).contains("\"campana\":{\"codigo\":\"7k2m9qxa\",\"version\":2},\"modo\":\"final\","
                + "\"formulario\":{\"formulario\":\"");
        // Qué campo es cada dato va en la configuración: registro.js ya no busca ids fijos.
        assertThat(montado).contains("\"nombre\":\"#fullname\",\"apellido\":null,\"correo\":\"#email\","
                + "\"telefono\":\"#phone\",\"sesion\":{\"tipo\":\"SELECT\",\"selector\":\"#session\"},"
                + "\"envio\":\"#continueBtn\"}});");
        assertThat(montar("<html><body></body></html>", Modo.VISTA_PREVIA)).contains("\"modo\":\"vista-previa\"");
    }

    @Test
    @DisplayName("con numero del bot, la configuracion lleva el boton de WhatsApp; sin numero, no")
    void whatsapp() {
        MontadorLanding.Config conBot = new MontadorLanding.Config("https://crm.prueba", "https://crm.prueba",
                "v1", "Autorizo", "+51", "51928439930", "Hola, ya me registré, quiero mi entrada");
        String montado = montador.montar(new MontadorLanding.Entrada(Fixtures.landing("v8-hero.html"),
                Modo.FINAL, sesiones(), "7k2m9qxa", 2, conBot));

        assertThat(montado).contains("\"whatsapp\":{\"numero\":\"51928439930\","
                + "\"saludo\":\"Hola, ya me registré, quiero mi entrada\"}");
        assertThat(montar(Fixtures.landing("v8-hero.html"), Modo.FINAL)).doesNotContain("\"whatsapp\":{");
    }

    @Test
    @DisplayName("sin meta viewport, se añade dentro del head")
    void viewport() {
        String montado = montar("<html><head><title>X</title></head><body><form></form></body></html>", Modo.FINAL);

        assertThat(montado).startsWith("<html><head>\n<meta name=\"viewport\" content=\"width=device-width, "
                + "initial-scale=1\"><title>X</title></head>");
    }

    @Test
    @DisplayName("una etiqueta con </script> no rompe el bloque")
    void escapado() {
        Map<String, MontadorLanding.Sesion> raras = Map.of("</script><b>", new MontadorLanding.Sesion("2026-09-16", "x"));

        String montado = montador.montar(new MontadorLanding.Entrada("<html><body></body></html>", Modo.FINAL, raras,
                "7k2m9qxa", 1, CONFIG));

        assertThat(montado).contains("<\\/script><b>").containsOnlyOnce("</script>");
    }

    @Test
    @DisplayName("sin registro.js: el HTML final falla con un error claro y la vista previa lleva un aviso")
    void sinGuion() {
        MontadorLanding sinGuion = new MontadorLanding(new GuionRegistro() {
            @Override
            public Optional<Guion> guion() {
                return Optional.empty();
            }
        }, JsonMapper.builder().build(), new LectorLanding());
        MontadorLanding.Entrada entrada = new MontadorLanding.Entrada("<html><body></body></html>", Modo.FINAL,
                sesiones(), "7k2m9qxa", 1, CONFIG);

        assertThatThrownBy(() -> sinGuion.montar(entrada)).isInstanceOf(GuionNoDisponibleException.class)
                .hasMessageContaining("registro.js");
        assertThat(sinGuion.montar(new MontadorLanding.Entrada(entrada.html(), Modo.VISTA_PREVIA, sesiones(),
                "7k2m9qxa", 1, CONFIG))).contains("Vista previa sin el guion de registro").doesNotContain("<script>");
    }

    @Test
    @DisplayName("el codigo del guion conserva sus regex con </ y solo escapa </script (bug visto en la prueba local)")
    void codigoDelGuion() {
        String escaparHtml = "t.replace(/&/g,\"&amp;\").replace(/</g,\"&lt;\")";
        assertThat(MontadorLanding.codigoSeguroEnScript(escaparHtml)).isEqualTo(escaparHtml);
        assertThat(MontadorLanding.codigoSeguroEnScript("var s='</SCRIPT>';")).isEqualTo("var s='<\\/SCRIPT>';");
    }

    @Test
    @DisplayName("con medicion (specs/025): un solo script de medicion, las marcas y el resto igual; reproducible")
    void conMedicion() {
        String html = Fixtures.landing("v8-hero.html");
        MontadorLanding.Entrada entrada = new MontadorLanding.Entrada(html, Modo.FINAL, sesiones(), "7k2m9qxa", 2, CONFIG,
                new MontadorLanding.Medicion("https://pay.hotmart.com/abc"));
        String montado = montador.montar(entrada);

        String guion = "<script src=\"https://crm.prueba/l/7k2m9qxa/medicion.js?v=2\" async></script>";
        assertThat(montado.split(java.util.regex.Pattern.quote("medicion.js"), -1)).hasSize(2);
        assertThat(montado).contains(guion, "data-seccion=\"sesiones\"", "data-seccion=\"postulacion\"",
                "data-rn-clic=\"registro\"");
        // Ni las etapas ni el prefijo van dentro del HTML: cambiarlas no cambia lo descargado.
        assertThat(montado).doesNotContain("Etapa_", "trackCustom");
        // Sin medición sale lo de siempre; quitando las marcas y el guion, es lo mismo byte a byte.
        String sinMedicion = montar(html, Modo.FINAL);
        assertThat(montado.replace(guion + "\n", "").replaceAll(" data-(seccion|rn-clic)=\"[^\"]*\"", ""))
                .isEqualTo(sinMedicion);
        assertThat(HuellaEvento.sha256(montador.montar(entrada).getBytes(StandardCharsets.UTF_8)))
                .isEqualTo(HuellaEvento.sha256(montado.getBytes(StandardCharsets.UTF_8)));

        String previa = montador.montar(new MontadorLanding.Entrada(html, Modo.VISTA_PREVIA, sesiones(), "7k2m9qxa", 2,
                CONFIG, new MontadorLanding.Medicion(null)));
        assertThat(previa).contains("medicion.js?v=2&amp;rn_vista=1");
    }
}
