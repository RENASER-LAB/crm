package com.renaser.crm.renaser_crm.redes.analisis.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** El cálculo de la spec 050, sin Spring ni base: un caso por criterio de aceptación (AC-01 a AC-06) y por regla. */
class CalculoDeCuentaTest {

    private static final Instant AHORA = Instant.parse("2026-12-14T17:00:00Z");
    private static final ZoneId LIMA = ZoneId.of("America/Lima");

    private static Instant haceDias(long dias) {
        return AHORA.minus(dias, ChronoUnit.DAYS);
    }

    private static Cifras instagram(Long alcance, Long vistas, Long guardados, Long compartidos, Long comentarios) {
        return new Cifras(alcance, vistas, guardados, compartidos, comentarios, null, null, null);
    }

    private static Publicacion reel(String id, long dias, Long vistas, Long alcance) {
        return new Publicacion(id, TipoDePublicacion.REEL, haceDias(dias), "Reel " + id, null, null,
                instagram(alcance, vistas, 1L, 1L, 1L), false);
    }

    private static Publicacion flyer(String id, long dias, Long alcance, Long guardados, Long compartidos, Long comentarios) {
        return new Publicacion(id, TipoDePublicacion.IMAGEN, haceDias(dias), "Flyer " + id, null, null,
                instagram(alcance, alcance, guardados, compartidos, comentarios), false);
    }

    private static CalculoDeCuenta instagram(List<Publicacion> publicaciones, Dias dias) {
        return new CalculoDeCuenta(Red.INSTAGRAM, publicaciones, AHORA, LIMA, dias);
    }

    @Test
    @DisplayName("AC-01: una cuenta con 40 publicaciones en 12 meses cuenta las 40, y 30 días solo las del mes")
    void cuentaTodasLasDelPeriodo() {
        List<Publicacion> cuarenta = IntStream.range(0, 40).mapToObj(i -> reel("p" + i, i * 9L, 100L, 100L)).toList();

        assertThat(instagram(cuarenta, Dias.ANIO).publicaciones()).isEqualTo(40);
        assertThat(instagram(cuarenta, Dias.MES).publicaciones()).isEqualTo(4);
    }

    @Test
    @DisplayName("AC-02: reels de 100, 200 y 900 vistas dan mediana 200, con «3 reels» y muestra chica")
    void medianaDeVistas() {
        CalculoDeCuenta calculo = instagram(List.of(reel("a", 10, 100L, 100L), reel("b", 11, 200L, 100L),
                reel("c", 12, 900L, 100L)), Dias.ANIO);

        Medida vistas = calculo.formato(Formato.VIDEO).vistas();

        assertThat(vistas.valor()).isEqualTo(200.0);
        assertThat(vistas.muestra()).isEqualTo(3);
        assertThat(vistas.muestraChica()).isTrue();
    }

    @Test
    @DisplayName("la mediana de un número par promedia los dos del medio, y con 5 ya no es muestra chica")
    void medianaParYMuestra() {
        assertThat(Medida.deNumeros(List.of(10L, 20L, 30L, 40L)).valor()).isEqualTo(25.0);
        assertThat(Medida.deNumeros(List.of(1L, 2L, 3L, 4L)).muestraChica()).isTrue();
        assertThat(Medida.deNumeros(List.of(1L, 2L, 3L, 4L, 5L)).muestraChica()).isFalse();
    }

    @Test
    @DisplayName("AC-03: una publicación sin alcance sale «No disponible» y la mediana se calcula sin ella")
    void sinAlcanceNoEntra() {
        CalculoDeCuenta calculo = instagram(List.of(reel("a", 10, 100L, 100L), reel("sin", 11, 50L, null),
                reel("c", 12, 300L, 300L)), Dias.ANIO);

        FormatoCalculado video = calculo.formato(Formato.VIDEO);

        assertThat(video.alcance().valor()).isEqualTo(200.0);
        assertThat(video.alcance().muestra()).isEqualTo(2);
        PublicacionCalculada sin = video.todas().stream().filter(c -> c.publicacion().id().equals("sin")).findFirst().orElseThrow();
        assertThat(sin.publicacion().cifras().alcance()).isNull();
        assertThat(sin.interes()).isNull();
        assertThat(sin.vecesLoNormal()).isNull();
    }

    @Test
    @DisplayName("sin ninguna cifra la mediana es nula, no cero")
    void sinDatosEsNulo() {
        Medida vacia = Medida.deNumeros(java.util.Arrays.asList((Long) null, null));

        assertThat(vacia.valor()).isNull();
        assertThat(vacia.muestra()).isZero();
    }

    @Test
    @DisplayName("AC-04: reels de alcance mediano 150 e imágenes de 10: el video llega 15 veces más lejos")
    void videoContraFlyer() {
        CalculoDeCuenta calculo = instagram(List.of(
                reel("r1", 10, 1L, 100L), reel("r2", 11, 1L, 150L), reel("r3", 12, 1L, 900L),
                flyer("f1", 10, 10L, 0L, 0L, 0L), flyer("f2", 11, 10L, 0L, 0L, 0L), flyer("f3", 12, 10L, 0L, 0L, 0L)), Dias.ANIO);

        assertThat(calculo.vecesVideoSobreFlyer()).isEqualTo(15.0);
    }

    @Test
    @DisplayName("video contra flyer es nulo si falta uno de los dos formatos")
    void videoContraFlyerSinUnLado() {
        assertThat(instagram(List.of(reel("r1", 10, 1L, 100L)), Dias.ANIO).vecesVideoSobreFlyer()).isNull();
    }

    @Test
    @DisplayName("AC-05: 200 alcanzados, 6 guardados, 3 compartidos, 1 comentario y mediana 2 dan interés 5 y 2.5 veces lo normal")
    void interesYVecesLoNormal() {
        // Interés de cada flyer: 5, 2, 2, 1, 1 → mediana 2.
        List<Publicacion> flyers = List.of(
                flyer("objetivo", 20, 200L, 6L, 3L, 1L),
                flyer("b", 21, 100L, 1L, 1L, 0L), flyer("c", 22, 100L, 1L, 1L, 0L),
                flyer("d", 23, 100L, 0L, 1L, 0L), flyer("e", 24, 100L, 0L, 0L, 1L));

        FormatoCalculado flyer = instagram(flyers, Dias.ANIO).formato(Formato.FLYER);
        PublicacionCalculada objetivo = flyer.todas().stream().filter(c -> c.publicacion().id().equals("objetivo")).findFirst().orElseThrow();

        assertThat(flyer.interes().valor()).isEqualTo(2.0);
        assertThat(objetivo.interes()).isEqualTo(5.0);
        assertThat(objetivo.vecesLoNormal()).isEqualTo(2.5);
        assertThat(flyer.mejores().getFirst().publicacion().id()).isEqualTo("objetivo");
    }

    @Test
    @DisplayName("AC-06: la última publicación fue hace 44 días: dice 44 días sin publicar")
    void diasSinPublicar() {
        CalculoDeCuenta calculo = instagram(List.of(reel("a", 44, 10L, 10L), reel("b", 90, 10L, 10L)), Dias.ANIO);

        assertThat(calculo.diasSinPublicar()).isEqualTo(44);
        assertThat(calculo.ritmo().diasSinPublicar()).isEqualTo(44);
    }

    @Test
    @DisplayName("una cuenta sin publicaciones no tiene días sin publicar ni ritmo inventado")
    void cuentaSinPublicaciones() {
        CalculoDeCuenta calculo = instagram(List.of(), Dias.ANIO);

        assertThat(calculo.publicaciones()).isZero();
        assertThat(calculo.diasSinPublicar()).isNull();
        assertThat(calculo.ritmo().huecoMasLargoDias()).isNull();
        assertThat(calculo.ritmo().diaConMas()).isNull();
        assertThat(calculo.formato(Formato.VIDEO).interes().valor()).isNull();
    }

    @Test
    @DisplayName("interés en Instagram: guardados, compartidos y comentarios entre alcance; nulo si falta una parte o no hay alcance")
    void interesInstagram() {
        assertThat(Interes.de(Red.INSTAGRAM, instagram(200L, null, 6L, 3L, 1L))).isEqualTo(5.0);
        assertThat(Interes.de(Red.INSTAGRAM, instagram(200L, null, null, 3L, 1L))).isNull();
        assertThat(Interes.de(Red.INSTAGRAM, instagram(200L, null, 6L, null, 1L))).isNull();
        assertThat(Interes.de(Red.INSTAGRAM, instagram(null, null, 6L, 3L, 1L))).isNull();
        assertThat(Interes.de(Red.INSTAGRAM, instagram(0L, null, 0L, 0L, 0L))).isNull();
        // Cero guardados dado por Meta sí es un cero de verdad.
        assertThat(Interes.de(Red.INSTAGRAM, instagram(100L, null, 0L, 0L, 0L))).isEqualTo(0.0);
    }

    @Test
    @DisplayName("interés en Facebook: sin guardados, compartidos y comentarios entre espectadores")
    void interesFacebook() {
        Cifras facebook = new Cifras(400L, 900L, null, 6L, 2L, 30L, null, null);

        assertThat(Interes.de(Red.FACEBOOK, facebook)).isEqualTo(2.0);
        assertThat(Interes.de(Red.FACEBOOK, new Cifras(400L, 900L, null, null, 2L, 30L, null, null))).isNull();
    }

    @Test
    @DisplayName("una mediana de interés 0 no divide: «veces lo normal» es nulo")
    void medianaCeroNoDivide() {
        List<Publicacion> flyers = List.of(flyer("a", 10, 100L, 0L, 0L, 0L), flyer("b", 11, 100L, 0L, 0L, 0L),
                flyer("c", 12, 100L, 5L, 0L, 0L));

        FormatoCalculado flyer = instagram(flyers, Dias.ANIO).formato(Formato.FLYER);

        assertThat(flyer.interes().valor()).isEqualTo(0.0);
        assertThat(flyer.todas()).allSatisfy(c -> assertThat(c.vecesLoNormal()).isNull());
    }

    @Test
    @DisplayName("fuera de mejores y peores: las de menos de 3 días y las vistas por menos de 100 personas")
    void recientesYPocaGenteNoCompiten() {
        List<Publicacion> flyers = new ArrayList<>(List.of(
                flyer("reciente", 2, 1000L, 90L, 9L, 9L),          // interés altísimo pero con 2 días
                flyer("poca", 30, 50L, 40L, 10L, 10L)));          // 50 personas
        IntStream.range(0, 6).forEach(i -> flyers.add(flyer("v" + i, 10 + i, 200L, (long) i, 0L, 0L)));

        FormatoCalculado flyer = instagram(flyers, Dias.ANIO).formato(Formato.FLYER);
        List<String> idsEnListas = new ArrayList<>();
        flyer.mejores().forEach(c -> idsEnListas.add(c.publicacion().id()));
        flyer.peores().forEach(c -> idsEnListas.add(c.publicacion().id()));

        assertThat(idsEnListas).doesNotContain("reciente", "poca");
        assertThat(flyer.todas()).anySatisfy(c -> {
            assertThat(c.publicacion().id()).isEqualTo("reciente");
            assertThat(c.reciente()).isTrue();
        });
        assertThat(flyer.todas()).anySatisfy(c -> {
            assertThat(c.publicacion().id()).isEqualTo("poca");
            assertThat(c.pocaGente()).isTrue();
        });
    }

    @Test
    @DisplayName("con 6 o más válidas salen 3 mejores por interés y 3 peores, de la peor hacia arriba")
    void tresYTres() {
        List<Publicacion> flyers = IntStream.range(0, 8).mapToObj(i -> flyer("v" + i, 10 + i, 200L, (long) i * 2, 0L, 0L)).toList();

        FormatoCalculado flyer = instagram(flyers, Dias.ANIO).formato(Formato.FLYER);

        assertThat(flyer.mejores()).extracting(c -> c.publicacion().id()).containsExactly("v7", "v6", "v5");
        assertThat(flyer.peores()).extracting(c -> c.publicacion().id()).containsExactly("v0", "v1", "v2");
    }

    @Test
    @DisplayName("con menos de 6 válidas ninguna sale en las dos listas a la vez")
    void pocasValidasNoSeRepiten() {
        for (int n = 0; n <= 5; n++) {
            List<Publicacion> flyers = IntStream.range(0, n).mapToObj(i -> flyer("v" + i, 10 + i, 200L, (long) i, 0L, 0L)).toList();

            FormatoCalculado flyer = instagram(flyers, Dias.ANIO).formato(Formato.FLYER);

            List<String> mejores = flyer.mejores().stream().map(c -> c.publicacion().id()).toList();
            List<String> peores = flyer.peores().stream().map(c -> c.publicacion().id()).toList();
            assertThat(java.util.Collections.disjoint(mejores, peores)).as("n=%d", n).isTrue();
            assertThat(mejores.size() + peores.size()).as("n=%d", n).isEqualTo(n);
        }
    }

    @Test
    @DisplayName("ordena por interés y nunca por vistas: el de más vistas no es el mejor")
    void ordenaPorInteres() {
        List<Publicacion> reels = new ArrayList<>(List.of(
                new Publicacion("viral", TipoDePublicacion.REEL, haceDias(10), "", null, null,
                        instagram(10_000L, 50_000L, 1L, 0L, 0L), false),
                new Publicacion("querido", TipoDePublicacion.REEL, haceDias(11), "", null, null,
                        instagram(500L, 600L, 40L, 10L, 5L), false)));

        FormatoCalculado video = instagram(reels, Dias.ANIO).formato(Formato.VIDEO);

        assertThat(video.mejores().getFirst().publicacion().id()).isEqualTo("querido");
    }

    @Test
    @DisplayName("el múltiplo de vistas de un reel es sus vistas entre la mediana de los reels de su cuenta")
    void multiploDeVistas() {
        CalculoDeCuenta calculo = instagram(List.of(reel("a", 10, 100L, 100L), reel("b", 11, 200L, 100L),
                reel("c", 12, 400L, 100L)), Dias.ANIO);

        List<PublicacionCalculada> todas = calculo.formato(Formato.VIDEO).todas();

        assertThat(todas).filteredOn(c -> c.publicacion().id().equals("c")).singleElement()
                .satisfies(c -> assertThat(c.multiploVistas()).isEqualTo(2.0));
    }

    @Test
    @DisplayName("FR-037: si casi nadie vio los flyers no se puede explicar, aunque haya muchos")
    void pocaGenteNoSeExplica() {
        List<Publicacion> flyers = new ArrayList<>(IntStream.range(0, 20).mapToObj(i -> flyer("x" + i, 10 + i, 18L, 1L, 0L, 0L)).toList());
        flyers.add(flyer("visto", 40, 300L, 2L, 0L, 0L));

        FormatoCalculado f = instagram(flyers, Dias.ANIO).formato(Formato.FLYER);

        assertThat(f.publicaciones()).isEqualTo(21);
        assertThat(f.comparables()).isEqualTo(1);
        assertThat(f.sePuedeExplicar()).isFalse();
    }

    @Test
    @DisplayName("una publicación que nadie guardó, compartió ni comentó nunca es de las mejores")
    void sinInteresNoEsMejor() {
        List<Publicacion> sinInteres = IntStream.range(0, 9).mapToObj(i -> flyer("c" + i, 10 + i, 200L, 0L, 0L, 0L)).toList();
        FormatoCalculado nadie = instagram(sinInteres, Dias.ANIO).formato(Formato.FLYER);
        assertThat(nadie.mejores()).isEmpty();
        assertThat(nadie.peores()).hasSize(3);
        assertThat(nadie.sePuedeExplicar()).isFalse();

        FormatoCalculado sola = instagram(sinInteres.subList(0, 1), Dias.ANIO).formato(Formato.FLYER);
        assertThat(sola.mejores()).isEmpty();
        assertThat(sola.peores()).hasSize(1);

        List<Publicacion> unaSola = new ArrayList<>(sinInteres);
        unaSola.add(flyer("buena", 30, 200L, 4L, 0L, 0L));
        FormatoCalculado una = instagram(unaSola, Dias.ANIO).formato(Formato.FLYER);
        assertThat(una.mejores()).extracting(c -> c.publicacion().id()).containsExactly("buena");
        assertThat(una.sePuedeExplicar()).isTrue();
    }

    @Test
    @DisplayName("solo se puede pedir la explicación con 8 o más publicaciones del formato (AC-15)")
    void minimoParaExplicar() {
        List<Publicacion> siete = IntStream.range(0, 7).mapToObj(i -> flyer("f" + i, 10 + i, 200L, 1L, 1L, 1L)).toList();
        List<Publicacion> ocho = IntStream.range(0, 8).mapToObj(i -> flyer("f" + i, 10 + i, 200L, 1L, 1L, 1L)).toList();

        assertThat(instagram(siete, Dias.ANIO).formato(Formato.FLYER).sePuedeExplicar()).isFalse();
        assertThat(instagram(ocho, Dias.ANIO).formato(Formato.FLYER).sePuedeExplicar()).isTrue();
        assertThat(instagram(ocho, Dias.ANIO).formato(Formato.VIDEO).sePuedeExplicar()).isFalse();
    }

    @Test
    @DisplayName("el ritmo: publicaciones por semana, el hueco más largo y el día con más")
    void ritmo() {
        // 2026-12-14 es lunes. Publicaciones hace 1, 8 (lunes anterior), 9 y 50 días.
        CalculoDeCuenta calculo = instagram(List.of(reel("a", 1, 1L, 1L), reel("b", 8, 1L, 1L), reel("c", 9, 1L, 1L),
                reel("d", 50, 1L, 1L)), Dias.TRIMESTRE);

        Ritmo ritmo = calculo.ritmo();

        assertThat(ritmo.porSemana()).isEqualTo(0.31);
        assertThat(ritmo.huecoMasLargoDias()).isEqualTo(41);
        assertThat(ritmo.diasSinPublicar()).isEqualTo(1);
        assertThat(ritmo.diaConMas()).isEqualTo("2026-12-13");
    }

    @Test
    @DisplayName("la evolución: la mediana de vistas por mes; un mes sin reels no es cero")
    void evolucion() {
        // Hoy es 14/12/2026. Reels en diciembre (200 y 400) y en octubre (50); noviembre sin ninguno.
        CalculoDeCuenta calculo = instagram(List.of(reel("a", 2, 200L, 1L), reel("b", 5, 400L, 1L), reel("c", 55, 50L, 1L)),
                Dias.TRIMESTRE);

        List<MesDeVideos> meses = calculo.evolucion();

        assertThat(meses).extracting(MesDeVideos::mes).contains(YearMonth.of(2026, 10), YearMonth.of(2026, 11), YearMonth.of(2026, 12));
        MesDeVideos noviembre = meses.stream().filter(m -> m.mes().equals(YearMonth.of(2026, 11))).findFirst().orElseThrow();
        MesDeVideos diciembre = meses.stream().filter(m -> m.mes().equals(YearMonth.of(2026, 12))).findFirst().orElseThrow();
        assertThat(noviembre.reels()).isZero();
        assertThat(noviembre.medianaVistas()).isNull();
        assertThat(diciembre.reels()).isEqualTo(2);
        assertThat(diciembre.medianaVistas()).isEqualTo(300.0);
    }

    @Test
    @DisplayName("el periodo recorta: una publicación de hace 100 días no cuenta en 90 ni en 30")
    void periodo() {
        List<Publicacion> publicaciones = List.of(reel("a", 100, 1L, 1L), reel("b", 20, 1L, 1L));

        assertThat(instagram(publicaciones, Dias.ANIO).publicaciones()).isEqualTo(2);
        assertThat(instagram(publicaciones, Dias.TRIMESTRE).publicaciones()).isEqualTo(1);
        assertThat(instagram(publicaciones, Dias.MES).publicaciones()).isEqualTo(1);
        // Los días sin publicar miran toda la historia, no el periodo.
        assertThat(instagram(List.of(reel("a", 100, 1L, 1L)), Dias.MES).diasSinPublicar()).isEqualTo(100);
    }

    @Test
    @DisplayName("la red y el periodo se leen bien o fallan con un mensaje claro")
    void valoresDeEntrada() {
        assertThat(Dias.de(90)).isEqualTo(Dias.TRIMESTRE);
        assertThat(Red.de("instagram")).isEqualTo(Red.INSTAGRAM);
        assertThat(Formato.de("flyer")).isEqualTo(Formato.FLYER);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> Dias.de(7)).isInstanceOf(IllegalArgumentException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> Red.de("tiktok")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("FR-023: el ritmo da publicaciones por semana y por mes de cada formato, además del total")
    void ritmoPorFormato() {
        // Periodo de 90 días: 3 reels y 1 flyer. Un mes es de 30 días.
        CalculoDeCuenta calculo = instagram(List.of(reel("a", 3, 1L, 1L), reel("b", 20, 1L, 1L), reel("c", 40, 1L, 1L),
                flyer("f", 10, 100L, 1L, 1L, 1L)), Dias.TRIMESTRE);

        Ritmo ritmo = calculo.ritmo();

        assertThat(ritmo.porSemana()).isEqualTo(0.31);
        assertThat(ritmo.porFormato()).extracting(RitmoDeFormato::formato).containsExactly(Formato.VIDEO, Formato.FLYER);
        RitmoDeFormato video = ritmo.porFormato().get(0);
        assertThat(video.porSemana()).isEqualTo(0.23);
        assertThat(video.porMes()).isEqualTo(1.0);
        RitmoDeFormato flyer = ritmo.porFormato().get(1);
        assertThat(flyer.porSemana()).isEqualTo(0.08);
        assertThat(flyer.porMes()).isEqualTo(0.33);
    }

    @Test
    @DisplayName("un formato sin publicaciones da ritmo 0, no nulo: es una cuenta que no lo publicó")
    void ritmoDeUnFormatoSinPublicaciones() {
        Ritmo ritmo = instagram(List.of(reel("a", 3, 1L, 1L)), Dias.MES).ritmo();

        assertThat(ritmo.porFormato().get(1).porSemana()).isZero();
        assertThat(ritmo.porFormato().get(1).porMes()).isZero();
    }
}
