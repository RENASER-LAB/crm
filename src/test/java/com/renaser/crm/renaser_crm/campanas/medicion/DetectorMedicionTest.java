package com.renaser.crm.renaser_crm.campanas.medicion;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.campanas.Fixtures;
import com.renaser.crm.renaser_crm.campanas.montaje.MontadorLanding;

/** Lo que tiene un HTML subido para medirlo y las marcas del montaje (specs/025, AC-01…AC-05). */
class DetectorMedicionTest {

    static final String CON_PIXEL = "<!doctype html><html><head><script>!function(f,b,e,v,n,t,s){}(window,document,"
            + "'script','https://connect.facebook.net/en_US/fbevents.js');fbq('init', '778440021931735');"
            + "fbq('track', 'PageView');</script><noscript><img height=\"1\" width=\"1\" style=\"display:none\" "
            + "src=\"https://www.facebook.com/tr?id=778440021931735&amp;ev=PageView&amp;noscript=1\"/></noscript></head>"
            + "<body><h1>Hola</h1></body></html>";

    static final String CON_SECCIONES = "<!doctype html>\r\n<html><head><title>x</title></head><body>\r\n"
            + "<SECTION class=\"hero\" id=\"Inicio\"><h1>Reserva <b>tu</b> lugar gratis</h1>"
            + "<a class=\"cta\" href=\"#registro\">Quiero ir</a></SECTION>\r\n"
            + "<section><h2>Ponentes</h2><p>Kelin</p></section>\n"
            + "<div id=\"precios\"><h3>Entradas — ñandú</h3><a href=\"https://pay.hotmart.com/X123?off=1\">Pagar</a></div>\n"
            + "<section id=\"registro\"><form><input id=\"fullname\"><input id=\"phone\"><button>Enviar</button></form></section>\n"
            + "<a href=\"https://wa.me/51999000111?text=Hola\" target=\"_blank\">WhatsApp</a>\n"
            + "<a href=\"https://renaser.pe/pago\">Pago de la campaña</a>\n"
            + "<template><section id=\"oculta\"></section></template></body></html>";

    @Test
    void detectaElPixelYLosEventosEstandarQueEnviaLaPagina() {
        Deteccion d = MedicionVariantes.detectar(CON_PIXEL, null);
        assertThat(d.pixeles()).containsExactly("778440021931735");
        assertThat(d.eventos()).containsExactly("PageView");
        assertThat(MedicionVariantes.detectar("<html><body><img src=\"https://facebook.com/tr/?id=1556298582507183&ev=Lead\">"
                + "</body></html>", null).pixeles()).containsExactly("1556298582507183");
        assertThat(MedicionVariantes.detectar("<html><body><script>fbq('trackCustom','Etapa_X')</script></body></html>", null)
                .pixeles()).isEmpty();
    }

    @Test
    void detectaSeccionesConSuTituloYLosEnlacesDeWhatsappPagoYRegistro() {
        Deteccion d = MedicionVariantes.detectar(CON_SECCIONES, "https://renaser.pe/pago/");
        assertThat(d.secciones()).extracting(Deteccion.Seccion::id)
                .containsExactly("inicio", "ponentes", "precios", "registro");
        assertThat(d.secciones()).extracting(Deteccion.Seccion::titulo)
                .containsExactly("Reserva tu lugar gratis", "Ponentes", "Entradas — ñandú", null);
        assertThat(d.whatsapp()).isEqualTo(1);
        assertThat(d.pago()).isEqualTo(2);
        assertThat(d.registro()).isEqualTo(1);
        assertThat(d.formulario()).isNotBlank();
        // Sin el enlace de la campaña, solo Hotmart cuenta como pago.
        assertThat(MedicionVariantes.detectar(CON_SECCIONES, null).pago()).isEqualTo(1);
    }

    @Test
    void lasMarcasNoTocanNadaMasQueLasEtiquetasYSonDeterministas() {
        String marcado = DetectorMedicion.marcar(CON_SECCIONES, "https://renaser.pe/pago");
        assertThat(marcado).contains("<SECTION data-seccion=\"inicio\" class=\"hero\" id=\"Inicio\">",
                "<section data-seccion=\"ponentes\"><h2>", "<div data-seccion=\"precios\" id=\"precios\">",
                "<a data-rn-clic=\"registro\" class=\"cta\" href=\"#registro\">",
                "<a data-rn-clic=\"pago\" href=\"https://pay.hotmart.com/X123?off=1\">",
                "<a data-rn-clic=\"whatsapp\" href=\"https://wa.me/51999000111?text=Hola\" target=\"_blank\">",
                "<template><section id=\"oculta\"></section></template>");
        // Quitando las marcas queda el original byte a byte (CRLF incluido).
        assertThat(marcado.replaceAll(" data-(seccion|rn-clic)=\"[^\"]*\"", "")).isEqualTo(CON_SECCIONES);
        assertThat(DetectorMedicion.marcar(CON_SECCIONES, "https://renaser.pe/pago")).isEqualTo(marcado);
    }

    @Test
    void unaLandingRealSeMarcaSinCambiarElRestoYSusEnlacesAlGrupoCuentanComoRegistro() {
        String html = MontadorLanding.encauzar(Fixtures.landing("verde-v2.html"));
        Deteccion d = DetectorMedicion.detectar(html, null);
        assertThat(d.secciones()).extracting(Deteccion.Seccion::id).contains("sesiones", "registro");
        assertThat(d.whatsapp()).isZero();
        assertThat(d.registro()).isGreaterThanOrEqualTo(2);
        String marcado = DetectorMedicion.marcar(html, null);
        assertThat(marcado.replaceAll(" data-(seccion|rn-clic)=\"[^\"]*\"", "")).isEqualTo(html);
    }

    @Test
    void lasEtapasPropuestasSonLasDeLaMarcaQueLaPaginaPuedeCumplir() {
        Deteccion d = MedicionVariantes.detectar(CON_SECCIONES, null);
        assertThat(MedicionVariantes.propuestas(d)).extracting(MedicionVariantes.EtapaGuardada::nombre)
                .containsExactly("Entró", "Vio ponentes", "Empezó formulario", "Se registró", "Tocó pagar");
        Deteccion sinNada = MedicionVariantes.detectar("<html><body><p>Hola</p></body></html>", null);
        assertThat(MedicionVariantes.propuestas(sinNada)).extracting(MedicionVariantes.EtapaGuardada::disparador)
                .containsExactly("entro", "formulario", "registro");
        // Un HTML sin secciones solo ofrece entrar, bajar, el formulario, el registro y los clics que existan.
        List<Disparadores.Opcion> opciones = Disparadores.posibles(sinNada);
        assertThat(opciones).filteredOn(Disparadores.Opcion::disponible).extracting(Disparadores.Opcion::valor)
                .containsExactly("entro", "bajo:25", "bajo:50", "bajo:75", "bajo:100", "formulario", "registro");
        assertThat(Disparadores.falta("clic:pago", sinNada)).contains("Esta página no tiene enlace de pago: elige otro momento.");
        assertThat(Disparadores.falta("seccion:planes", d)).contains("Esta página no tiene esa sección: elige otro momento.");
        assertThat(Disparadores.falta("paso:1", d)).isPresent();
        assertThat(Disparadores.etiqueta("seccion:inicio", d)).isEqualTo("Al ver «Reserva tu lugar gratis»");
    }
}
