package com.renaser.crm.renaser_crm.redes.aplicacion;

import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.PAGINA_DOS;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.PAGINA_UNO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.IntFunction;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.redes.aplicacion.CacheRedesTest.RelojAMano;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.AvisoFicha;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Cifra;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Desglose;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Motivo;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Parte;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Publico;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorFacebook.DatosPagina;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorFacebook.Dia;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorFacebook.Rango;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorFacebook.Serie;
import com.renaser.crm.renaser_crm.redes.aplicacion.ResumenPagina.Indicadores;
import com.renaser.crm.renaser_crm.redes.aplicacion.ResumenPagina.ParIndicador;
import com.renaser.crm.renaser_crm.redes.dominio.CopiaDetalle;
import com.renaser.crm.renaser_crm.redes.dominio.CopiaDetalleRepository;
import com.renaser.crm.renaser_crm.redes.dominio.CopiaRedes;
import com.renaser.crm.renaser_crm.redes.dominio.CopiaRedesRepository;
import com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso;
import com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;

import tools.jackson.databind.json.JsonMapper;

/**
 * El Resumen de una página (specs/008, T043) con el falso de Facebook (o con datos armados a mano), la caché de
 * verdad y las tablas de copias en memoria. Lo central: <b>ninguna cifra de personas distintas sale de una suma</b>
 * (FR-029, SC-010); el periodo y el anterior se separan por el fin de cada día; nada que Meta no dio es un 0.
 */
class ResumenesDePaginaTest {

    /** El falso, apuntando con qué se le pregunta; con {@link #armado} responde lo que diga la prueba. */
    static final class LectorDePrueba extends LectorFacebookFalso {
        final AtomicInteger resumenes = new AtomicInteger();
        final AtomicReference<Boolean> conEspectadores = new AtomicReference<>();
        final AtomicReference<Boolean> conEstadisticas = new AtomicReference<>();
        Function<Rango, DatosPagina> armado;

        LectorDePrueba(RelojAMano reloj) {
            super(reloj);
        }

        @Override
        public DatosPagina datosPagina(String paginaId, Rango rango, boolean espectadores, boolean estadisticas) {
            resumenes.incrementAndGet();
            conEspectadores.set(espectadores);
            conEstadisticas.set(estadisticas);
            return armado != null ? armado.apply(rango) : super.datosPagina(paginaId, rango, espectadores, estadisticas);
        }
    }

    private final RelojAMano reloj = new RelojAMano();
    private final LectorInstagramFalso instagram = new LectorInstagramFalso(reloj);
    private final LectorDePrueba facebook = new LectorDePrueba(reloj);
    private final Map<String, String> tabla = new ConcurrentHashMap<>();
    private final Map<String, String> tablaDetalle = new ConcurrentHashMap<>();
    private final CacheRedes cache = new CacheRedes(new ResumenesDeCuenta(instagram, reloj), instagram, copias(),
            copiasDetalle(), JsonMapper.builder().build(), reloj);
    private final ResumenesDePagina servicio = new ResumenesDePagina(facebook,
            new PaginasDeFacebook(facebook, cache, reloj), cache, reloj);

    private CopiaRedesRepository copias() {
        CopiaRedesRepository repo = mock(CopiaRedesRepository.class);
        when(repo.save(any(CopiaRedes.class))).thenAnswer(i -> {
            CopiaRedes c = i.getArgument(0);
            tabla.put(c.getClave(), c.getDatos());
            return c;
        });
        when(repo.findById(anyString())).thenAnswer(i -> Optional.ofNullable(tabla.get((String) i.getArgument(0)))
                .map(d -> new CopiaRedes(i.getArgument(0), d, reloj.instant())));
        when(repo.existsById(anyString())).thenAnswer(i -> tabla.containsKey((String) i.getArgument(0)));
        return repo;
    }

    private CopiaDetalleRepository copiasDetalle() {
        CopiaDetalleRepository repo = mock(CopiaDetalleRepository.class);
        when(repo.save(any(CopiaDetalle.class))).thenAnswer(i -> {
            CopiaDetalle c = i.getArgument(0);
            tablaDetalle.put(c.getClave(), c.getDatos());
            return c;
        });
        when(repo.findById(anyString())).thenAnswer(i -> Optional.ofNullable(tablaDetalle.get((String) i.getArgument(0)))
                .map(d -> new CopiaDetalle(i.getArgument(0), d, reloj.instant())));
        when(repo.existsById(anyString())).thenAnswer(i -> tablaDetalle.containsKey((String) i.getArgument(0)));
        return repo;
    }

    /** El rango que arma el servicio con el reloj de la prueba. */
    private Rango rango(int dias) {
        Instant desde = reloj.instant().minus(Duration.ofDays(dias));
        return new Rango(desde.minus(Duration.ofDays(dias)), desde, reloj.instant());
    }

    private DatosPagina delFalso(int dias) {
        return new LectorFacebookFalso(reloj).datosPagina(PAGINA_UNO, rango(dias), dias == 7, true);
    }

    private static long suma(Serie<Long> serie, Instant desde, Instant hasta) {
        return serie.dias().stream().filter(d -> d.fin().isAfter(desde) && !d.fin().isAfter(hasta))
                .mapToLong(Dia::valor).sum();
    }

    private static long valor(Cifra cifra) {
        assertThat(cifra.motivo()).as("con valor, sin motivo").isNull();
        return cifra.valor().longValue();
    }

    /** Una serie de un valor por día de {@code desdeAnterior} a {@code hasta}: {@code porDia(i)}, {@code i} desde 1. */
    private static <T> Serie<T> porDia(Rango r, IntFunction<T> porDia) {
        int total = (int) Duration.between(r.desdeAnterior(), r.hasta()).toDays();
        List<Dia<T>> dias = new ArrayList<>();
        for (int i = 1; i <= total; i++) dias.add(new Dia<>(r.desdeAnterior().plus(Duration.ofDays(i)), porDia.apply(i)));
        return Serie.de(dias);
    }

    /** Datos armados: cada serie diaria vale {@code 1} por día salvo las que se cambian. */
    private static DatosPagina armados(Rango r, Serie<Long> visualizaciones, Serie<Long> perdidos, Serie<Long> semana,
                                       Serie<Map<String, Long>> reacciones) {
        Serie<Long> uno = porDia(r, i -> 1L);
        return new DatosPagina(23L, visualizaciones, uno, uno, uno, uno, uno, porDia(r, i -> 2L), perdidos, semana,
                reacciones, new Publico(Desglose.de(Map.of("seguidores", 3L, "otros", 9L)),
                        Desglose.de(Map.of("organico", 12L, "anuncios", 0L))),
                Desglose.noDisponible(Motivo.SIN_DATO, "Meta respondió sin los seguidores por país de esta página."));
    }

    @Test
    @DisplayName("7 días con el falso: suma los días de cada periodo, los espectadores son los de la semana (no una suma) y el neto")
    void sieteDias() {
        ResumenPagina r = servicio.resumen(PAGINA_UNO, 7, false);
        DatosPagina datos = delFalso(7);
        Rango rango = rango(7);
        Indicadores i = r.indicadores();

        assertThat(facebook.conEspectadores.get()).as("con 7 días se piden los de la semana").isTrue();
        assertThat(facebook.conEstadisticas.get()).isTrue();
        assertThat(r.pagina()).isEqualTo(new ResumenPagina.Pagina(PAGINA_UNO, "Página de prueba uno",
                r.pagina().foto(), LectorFacebookFalso.SEGUIDORES_UNO));
        assertThat(r.periodo()).isEqualTo(new ResumenCuenta.Periodo(7, rango.desde(), rango.hasta()));
        assertThat(r.copia()).isFalse();
        assertThat(r.avisos()).isEmpty();

        assertThat(valor(i.visualizaciones().actual())).isEqualTo(suma(datos.visualizaciones(), rango.desde(), rango.hasta()));
        assertThat(valor(i.visualizaciones().anterior()))
                .isEqualTo(suma(datos.visualizaciones(), rango.desdeAnterior(), rango.desde()));
        assertThat(valor(i.visitas().actual())).isEqualTo(suma(datos.visitas(), rango.desde(), rango.hasta()));
        assertThat(valor(i.tiempoVideo().actual())).isEqualTo(suma(datos.tiempoVideo(), rango.desde(), rango.hasta()));
        assertThat(valor(i.seguidoresNeto().actual()))
                .isEqualTo(valor(i.seguidoresGanados().actual()) - valor(i.seguidoresPerdidos().actual()));
        assertThat(valor(i.seguidoresNeto().anterior()))
                .isEqualTo(valor(i.seguidoresGanados().anterior()) - valor(i.seguidoresPerdidos().anterior()));

        List<Dia<Long>> semanas = datos.espectadoresSemana().dias();
        assertThat(valor(i.espectadores().actual())).as("la semana que acaba hoy, tal cual")
                .isEqualTo(semanas.getLast().valor())
                .isNotEqualTo(suma(datos.espectadoresSemana(), rango.desde(), rango.hasta()));
        assertThat(valor(i.espectadores().anterior())).as("la semana que acaba al empezar el periodo")
                .isEqualTo(semanas.get(6).valor());

        assertThat(r.serieVisualizaciones()).hasSize(7);
        assertThat(r.serieVisualizaciones().getLast().fecha()).isEqualTo(LocalDate.parse("2026-10-10"));
        assertThat(r.serieVisualizaciones().stream().mapToLong(ResumenPagina.PuntoDia::valor).sum())
                .isEqualTo(valor(i.visualizaciones().actual()));
        assertThat(r.serieSeguidores()).hasSize(7).allMatch(p -> p.ganados() != null && p.perdidos() != null);
        assertThat(r.reacciones().motivo()).isNull();
        assertThat(r.reacciones().partes().getFirst().clave()).isEqualTo("like");
        assertThat(r.seguidoresPorPais().partes()).as("los 10 primeros de 11").hasSize(10)
                .first().isEqualTo(new Parte("PE", 1_302L));
        assertThat(r.publico()).isEqualTo(datos.publico());
    }

    @Test
    @DisplayName("14 y 30 días: los espectadores llevan PERIODO y ni se piden (FR-029); el periodo y el anterior, con su variación")
    void catorceYTreinta() {
        for (int dias : List.of(14, 30)) {
            ResumenPagina r = servicio.resumen(PAGINA_UNO, dias, false);

            assertThat(facebook.conEspectadores.get()).as("con %d días no se piden", dias).isFalse();
            assertThat(r.indicadores().espectadores().actual())
                    .isEqualTo(Cifra.noDisponible(Motivo.PERIODO, ResumenesDePagina.SOLO_SEMANA));
            assertThat(r.indicadores().espectadores().anterior().motivo()).isEqualTo(Motivo.PERIODO);
            assertThat(r.serieVisualizaciones()).hasSize(dias);
            assertThat(valor(r.indicadores().visualizaciones().actual()))
                    .as("el falso sube: el periodo gana al anterior")
                    .isGreaterThan(valor(r.indicadores().visualizaciones().anterior()));
            assertThat(r.periodo().dias()).isEqualTo(dias);
        }
    }

    @Test
    @DisplayName("SC-010: ninguna cifra de personas distintas sale de una suma; un día sin número no es 0 y el anterior sin días va sin valor")
    void nuncaUnaSumaDePersonas() {
        facebook.armado = r -> armados(r, porDia(r, i -> 10L), porDia(r, i -> 1L),
                // Cada semana vale 50, salvo las que acaban el último día de cada periodo: 100 y 120.
                porDia(r, i -> i == 7 ? 100L : i == 14 ? 120L : 50L),
                porDia(r, i -> Map.of("like", 1L)));

        ParIndicador espectadores = servicio.resumen(PAGINA_UNO, 7, false).indicadores().espectadores();
        assertThat(espectadores.actual()).isEqualTo(Cifra.de(120L));
        assertThat(espectadores.anterior()).isEqualTo(Cifra.de(100L));
        for (int dias : List.of(14, 30)) {
            assertThat(servicio.resumen(PAGINA_UNO, dias, false).indicadores().espectadores().actual().valor())
                    .as("con %d días, ningún valor", dias).isNull();
        }

        // Meta solo dio los días del periodo: el anterior no es 0, es SIN_DATO (y la consola no da variación).
        cache.olvidar();
        facebook.armado = r -> armados(r,
                Serie.de(porDia(r, i -> 10L).dias().stream().filter(d -> d.fin().isAfter(r.desde())).toList()),
                porDia(r, i -> 1L), porDia(r, i -> 50L), porDia(r, i -> Map.of()));
        ResumenPagina r = servicio.resumen(PAGINA_UNO, 7, false);
        assertThat(r.indicadores().visualizaciones().actual()).isEqualTo(Cifra.de(70L));
        assertThat(r.indicadores().visualizaciones().anterior())
                .isEqualTo(Cifra.noDisponible(Motivo.SIN_DATO, ResumenesDePagina.SIN_DIAS));
        assertThat(r.reacciones()).as("todos los días {}: sin reacciones, ni motivo")
                .isEqualTo(new Desglose(List.of(), null, null));
    }

    @Test
    @DisplayName("un grupo que falla deja sus indicadores en FALLO_META, sin serie; el neto sin perdidos lleva su motivo; el resto sigue")
    void grupoQueFalla() {
        facebook.armado = r -> armados(r, Serie.noDisponible(Motivo.FALLO_META, "(#100) Invalid metric"),
                Serie.noDisponible(Motivo.FALLO_META, "Meta respondió sin esta cifra."), porDia(r, i -> 40L),
                porDia(r, i -> i > 7 ? Map.of("like", 2L, "love", 1L) : Map.of("wow", 5L)));

        ResumenPagina r = servicio.resumen(PAGINA_UNO, 7, false);
        Indicadores i = r.indicadores();

        assertThat(i.visualizaciones().actual()).isEqualTo(Cifra.noDisponible(Motivo.FALLO_META, "(#100) Invalid metric"));
        assertThat(i.visualizaciones().anterior()).isEqualTo(i.visualizaciones().actual());
        assertThat(r.serieVisualizaciones()).isEmpty();
        assertThat(i.seguidoresGanados().actual()).isEqualTo(Cifra.de(14L));
        assertThat(i.seguidoresPerdidos().actual().motivo()).isEqualTo(Motivo.FALLO_META);
        assertThat(i.seguidoresNeto().actual())
                .isEqualTo(Cifra.noDisponible(Motivo.FALLO_META, "Meta respondió sin esta cifra."));
        assertThat(r.serieSeguidores()).as("los perdidos que Meta no dio van nulos, nunca 0").hasSize(7)
                .allMatch(p -> p.ganados() == 2L && p.perdidos() == null);
        assertThat(i.interacciones().actual()).isEqualTo(Cifra.de(7L));
        assertThat(r.reacciones().partes()).as("solo los días del periodo")
                .containsExactly(new Parte("like", 14L), new Parte("love", 7L));
        assertThat(r.seguidoresPorPais().motivo()).isEqualTo(Motivo.SIN_DATO);
        assertThat(r.pagina().seguidores()).isEqualTo(23L);
    }

    @Test
    @DisplayName("sin ANALYZE: no se piden las estadísticas; PERMISO en todo, sin series, el aviso y la cabecera con sus seguidores")
    void sinAnalyze() {
        ResumenPagina r = servicio.resumen(PAGINA_DOS, 30, false);

        assertThat(facebook.conEstadisticas.get()).isFalse();
        assertThat(r.avisos()).containsExactly(AvisoFicha.SIN_PERMISO_ESTADISTICAS);
        assertThat(r.pagina().nombre()).isEqualTo("Página de prueba dos");
        assertThat(r.pagina().seguidores()).isEqualTo(LectorFacebookFalso.SEGUIDORES_DOS);
        Cifra permiso = Cifra.noDisponible(Motivo.PERMISO, ResumenesDePagina.SIN_ANALYZE);
        Indicadores i = r.indicadores();
        assertThat(List.of(i.visualizaciones(), i.espectadores(), i.interacciones(), i.visitas(), i.reproducciones3s(),
                i.tiempoVideo(), i.clicsAcciones(), i.seguidoresGanados(), i.seguidoresPerdidos(), i.seguidoresNeto()))
                .allMatch(par -> par.actual().equals(permiso) && par.anterior().equals(permiso));
        assertThat(r.serieVisualizaciones()).isEmpty();
        assertThat(r.serieSeguidores()).isEmpty();
        assertThat(List.of(r.reacciones(), r.publico().seguidoresFrenteAOtros(), r.publico().organicoFrenteAAnuncios(),
                r.seguidoresPorPais())).allMatch(d -> d.motivo() == Motivo.PERMISO && d.partes().isEmpty());
    }

    @Test
    @DisplayName("la caché resumen:fb:<paginaId>:<días> en redes_copia_detalle: 10 minutos, «actualizar» y la copia si Meta falla")
    void cacheYCopia() {
        ResumenPagina primero = servicio.resumen(PAGINA_UNO, 7, false);
        servicio.resumen(PAGINA_UNO, 7, false);
        assertThat(facebook.resumenes).as("la segunda, de memoria").hasValue(1);
        assertThat(tablaDetalle).containsKey("resumen:fb:" + PAGINA_UNO + ":7");
        assertThat(tabla).doesNotContainKey("resumen:fb:" + PAGINA_UNO + ":7");

        servicio.resumen(PAGINA_UNO, 30, false);
        assertThat(facebook.resumenes).as("cada periodo, su clave").hasValue(2);

        reloj.avanzar(Duration.ofMinutes(11));
        facebook.simular(LectorFacebookFalso.Fallo.META_CAIDA);
        ResumenPagina copia = servicio.resumen(PAGINA_UNO, 7, true);
        assertThat(copia.copia()).isTrue();
        assertThat(copia.copiaMotivo()).isEqualTo("Meta no respondió (simulado).");
        assertThat(copia.comoCopia(null)).as("la copia vuelve igual por Jackson").isEqualTo(primero.comoCopia(null));

        assertThatThrownBy(() -> servicio.resumen(PAGINA_UNO, 14, false)).as("sin copia, el fallo sigue")
                .isInstanceOf(FalloMeta.NoDisponible.class);
    }

    @Test
    @DisplayName("un resumen con un grupo en FALLO_META se enseña, pero no pisa la copia completa; sin copia, sí se guarda")
    void resumenParcialNoPisaLaCopia() {
        String clave = "resumen:fb:" + PAGINA_UNO + ":7";
        ResumenPagina completo = servicio.resumen(PAGINA_UNO, 7, false);
        assertThat(completo.tieneFalloMeta()).isFalse();
        String copiaCompleta = tablaDetalle.get(clave);
        assertThat(copiaCompleta).isNotNull().as("no es un campo del JSON").doesNotContain("tieneFalloMeta");

        Function<Rango, DatosPagina> conUnGrupoCaido = r -> armados(r,
                Serie.noDisponible(Motivo.FALLO_META, "(#100) Invalid metric"), porDia(r, i -> 1L),
                porDia(r, i -> 40L), porDia(r, i -> Map.of("like", 1L)));
        facebook.armado = conUnGrupoCaido;
        ResumenPagina parcial = servicio.resumen(PAGINA_UNO, 7, true);
        assertThat(parcial.tieneFalloMeta()).as("la consola ve lo que Meta dio").isTrue();
        assertThat(parcial.copia()).isFalse();
        assertThat(parcial.indicadores().visualizaciones().actual().motivo()).isEqualTo(Motivo.FALLO_META);
        assertThat(tablaDetalle.get(clave)).as("la copia sigue siendo la completa").isEqualTo(copiaCompleta);

        // Si después Meta cae del todo, sale la copia completa, no la parcial.
        facebook.armado = null;
        facebook.simular(LectorFacebookFalso.Fallo.META_CAIDA);
        ResumenPagina copia = servicio.resumen(PAGINA_UNO, 7, true);
        assertThat(copia.copia()).isTrue();
        assertThat(copia.comoCopia(null)).isEqualTo(completo.comoCopia(null));

        // Sin ANALYZE (todo PERMISO) no es un resumen a medias.
        facebook.simular(LectorFacebookFalso.Fallo.NINGUNO);
        assertThat(servicio.resumen(PAGINA_DOS, 7, false).tieneFalloMeta()).isFalse();

        // Sin copia anterior, el resumen a medias es mejor que nada.
        facebook.armado = conUnGrupoCaido;
        servicio.resumen(PAGINA_UNO, 30, false);
        assertThat(tablaDetalle).containsKey("resumen:fb:" + PAGINA_UNO + ":30");
    }

    @Test
    @DisplayName("400 si el paginaId no son dígitos o el periodo no es 7, 14 o 30; 404 si la clave no lee esa página")
    void validaciones() {
        assertThatThrownBy(() -> servicio.resumen("abc", 7, false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> servicio.resumen(PAGINA_UNO, 90, false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> servicio.resumen("123", 7, false)).isInstanceOf(RecursoNoEncontradoException.class);
        assertThat(facebook.resumenes).hasValue(0);
    }
}
