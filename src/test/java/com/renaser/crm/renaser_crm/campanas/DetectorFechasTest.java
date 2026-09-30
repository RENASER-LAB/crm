package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo.Severidad;
import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo.Tipo;
import com.renaser.crm.renaser_crm.campanas.revision.DatosEvento;
import com.renaser.crm.renaser_crm.campanas.revision.DetectorFechas;
import com.renaser.crm.renaser_crm.campanas.revision.HallazgoPropuesto;
import com.renaser.crm.renaser_crm.campanas.revision.LandingLeida;
import com.renaser.crm.renaser_crm.campanas.revision.LectorLanding;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class DetectorFechasTest {

    private final DetectorFechas detector = new DetectorFechas();
    private final LectorLanding lector = new LectorLanding();

    private List<HallazgoPropuesto> revisar(String html, DatosEvento evento) {
        return detector.detectar(lector.leer(html), evento);
    }

    @Test
    @DisplayName("Jueves 18 cuando el 18 es viernes: bloquea y sugiere Viernes 18")
    void diaDeSemanaIncorrecto() {
        List<HallazgoPropuesto> h = revisar("<p>Jueves 18</p>", Fixtures.renaserWeek());

        assertThat(h).singleElement().satisfies(x -> {
            assertThat(x.tipo()).isEqualTo(Tipo.DIA_SEMANA_INCORRECTO);
            assertThat(x.severidad()).isEqualTo(Severidad.BLOQUEANTE);
            assertThat(x.fragmento()).isEqualTo("Jueves 18");
            assertThat(x.sugerencia()).isEqualTo("Viernes 18");
            assertThat(x.esperado()).contains("viernes");
        });
    }

    @Test
    @DisplayName("abreviado en mayusculas con punto y tilde conserva la forma: SÁB. 18 -> VIE. 18")
    void abreviado() {
        List<HallazgoPropuesto> h = revisar("<span>SÁB. 18</span>", Fixtures.renaserWeek());

        assertThat(h).singleElement().extracting(HallazgoPropuesto::sugerencia).isEqualTo("VIE. 18");
    }

    @Test
    @DisplayName("fecha que no es del evento pero el dia de la semana si: sugiere cambiar el numero")
    void numeroEquivocado() {
        // El 20/09/2026 es domingo; «Sábado 20» debería ser «Sábado 19».
        List<HallazgoPropuesto> h = revisar("<p>Sábado 20 de septiembre</p>", Fixtures.renaserWeek());

        assertThat(h).singleElement().satisfies(x -> {
            assertThat(x.tipo()).isEqualTo(Tipo.DIA_SEMANA_INCORRECTO);
            assertThat(x.sugerencia()).isEqualTo("Sábado 19 de septiembre");
        });
    }

    @Test
    @DisplayName("año distinto del evento: bloquea")
    void anioIncorrecto() {
        List<HallazgoPropuesto> h = revisar("<p>sábado 19 de septiembre de 2025</p>", Fixtures.renaserWeek());

        assertThat(h).singleElement().satisfies(x -> {
            assertThat(x.tipo()).isEqualTo(Tipo.ANIO_INCORRECTO);
            assertThat(x.sugerencia()).isEqualTo("sábado 19 de septiembre de 2026");
        });
    }

    @Test
    @DisplayName("fecha suelta fuera del evento: solo aviso; dentro de una sesion: bloquea")
    void fueraDelEvento() {
        DatosEvento evento = Fixtures.renaserWeek();

        assertThat(revisar("<p>Inscripciones hasta el 15 de septiembre</p>", evento))
                .singleElement().satisfies(x -> {
                    assertThat(x.tipo()).isEqualTo(Tipo.FECHA_FUERA_DEL_EVENTO);
                    assertThat(x.severidad()).isEqualTo(Severidad.AVISO);
                    assertThat(x.fragmento()).isEqualTo("15 de septiembre");
                });

        String conSelect = "<form><select id=\"session\"><option>Sesión — 21/09</option></select></form>";
        assertThat(revisar(conSelect, evento)).singleElement()
                .extracting(HallazgoPropuesto::severidad).isEqualTo(Severidad.BLOQUEANTE);
    }

    @Test
    @DisplayName("una fecha imposible bloquea")
    void fechaImposible() {
        assertThat(revisar("<p>31 de septiembre</p>", Fixtures.renaserWeek()))
                .singleElement().extracting(HallazgoPropuesto::tipo).isEqualTo(Tipo.FECHA_FUERA_DEL_EVENTO);
    }

    @Test
    @DisplayName("las dos landings reales de RENASER WEEK no tienen falsos positivos contra 16-19/09/2026")
    void landingsReales() {
        DatosEvento evento = Fixtures.renaserWeek();

        assertThat(revisar(Fixtures.landing("v8-hero.html"), evento)).isEmpty();
        assertThat(revisar(Fixtures.landing("verde-v2.html"), evento)).isEmpty();
    }

    @Test
    @DisplayName("la landing verde contra un evento corrido un dia: cada dia sale como incongruencia")
    void landingRealDesfasada() {
        // Mismo evento una semana después: 23–26/09 (mié–sáb). «MIÉ. 16» ya no es del evento.
        DatosEvento evento = Fixtures.semana("2026-09-23", "2026-09-24", "2026-09-25", "2026-09-26");

        List<HallazgoPropuesto> h = revisar(Fixtures.landing("verde-v2.html"), evento);

        // Las sesiones bloquean; una fecha suelta del mismo mes (el hero «16–19 septiembre») es aviso.
        assertThat(h).filteredOn(x -> x.severidad() == Severidad.BLOQUEANTE)
                .extracting(HallazgoPropuesto::fragmento).contains("MIÉ. 16", "Jueves 17");
        assertThat(h).filteredOn(x -> x.severidad() == Severidad.AVISO)
                .allMatch(x -> x.tipo() == Tipo.FECHA_FUERA_DEL_EVENTO);
    }

    @Test
    @DisplayName("el fragmento es literal del texto visible, para que la consola lo pueda resaltar")
    void fragmentoLiteral() {
        LandingLeida leida = lector.leer("<p>Nos vemos el JUEVES 18 a las 7</p>");

        assertThat(detector.detectar(leida, Fixtures.renaserWeek()))
                .allMatch(x -> leida.fragmentos().stream().anyMatch(f -> f.texto().contains(x.fragmento())));
    }

    @Test
    @DisplayName("cada opcion del selector cae en su dia del evento")
    void mapeoDeOpciones() {
        DatosEvento evento = Fixtures.renaserWeek();

        assertThat(detector.diaDeOpcion("Poder Creador — Sábado 19", evento))
                .get().extracting(DatosEvento.Dia::fecha).isEqualTo(LocalDate.of(2026, 9, 19));
        assertThat(detector.diaDeOpcion("Sesión especial", evento)).isEmpty();
    }

    @Test
    @DisplayName("hero sin «de» y en otro mes: «16–19 SEPTIEMBRE» en un evento de octubre bloquea (visto en la prueba local)")
    void heroDeOtroMes() {
        DatosEvento octubre = Fixtures.semana("2026-10-14", "2026-10-15", "2026-10-16", "2026-10-17");

        assertThat(revisar("<p>AREQUIPA · 16–19 SEPTIEMBRE</p>", octubre)).singleElement().satisfies(x -> {
            assertThat(x.tipo()).isEqualTo(Tipo.MES_INCORRECTO);
            assertThat(x.severidad()).isEqualTo(Severidad.BLOQUEANTE);
            assertThat(x.fragmento()).isEqualTo("19 SEPTIEMBRE");
        });
        assertThat(revisar("<p>Solo el 19 SEP</p>", octubre)).extracting(HallazgoPropuesto::tipo)
                .containsExactly(Tipo.MES_INCORRECTO);
        // El mismo hero en su evento de septiembre no dice nada.
        assertThat(revisar("<p>AREQUIPA · 16–19 SEPTIEMBRE</p>", Fixtures.renaserWeek())).isEmpty();
    }
}
