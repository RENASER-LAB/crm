package com.renaser.crm.renaser_crm.redes.aplicacion;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.AvisoFicha;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Cifra;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Desglose;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Motivo;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Publico;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorFacebook.DatosPagina;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorFacebook.Dia;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorFacebook.PaginaFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorFacebook.Rango;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorFacebook.Serie;
import com.renaser.crm.renaser_crm.redes.aplicacion.ResumenPagina.Indicadores;
import com.renaser.crm.renaser_crm.redes.aplicacion.ResumenPagina.ParIndicador;
import com.renaser.crm.renaser_crm.redes.aplicacion.ResumenPagina.PuntoDia;
import com.renaser.crm.renaser_crm.redes.aplicacion.ResumenPagina.PuntoSeguidores;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;

/**
 * El Resumen de una página de Facebook en un periodo (specs/008, historia 4; FR-027 a FR-034; research R12): lo
 * que da {@link LectorFacebook#datosPagina}, separado en el periodo y el anterior, y sumado.
 *
 * <ul>
 *   <li><b>Los periodos</b> son los de la 006 ({@link ResumenesDeCuenta#PERIODOS}: 7, 14 o 30 días hasta ahora),
 *       y el anterior, de la misma duración (FR-027). Un día de Meta es del periodo si su fin ({@code end_time})
 *       cae en {@code (desde, hasta]}, y del anterior si cae en {@code (desdeAnterior, desde]}.</li>
 *   <li><b>Se suman los días</b> de las cifras que son sumas (visualizaciones, interacciones, visitas,
 *       reproducciones, tiempo de video, clics y seguidores ganados y perdidos). Un periodo sin ningún día de Meta
 *       no es un 0: lleva {@code SIN_DATO}, y la consola no enseña variación.</li>
 *   <li><b>Nunca se suman personas distintas</b> (FR-029, SC-010): los espectadores solo salen con 7 días, y son
 *       el valor de la semana que acaba el último día de cada periodo, tal cual lo da Meta. Con 14 o 30 días
 *       llevan {@code PERIODO} y ni se piden.</li>
 *   <li>El neto solo con ganados <b>y</b> perdidos; si falta uno, su motivo.</li>
 *   <li><b>Sin la tarea ANALYZE</b> no se piden las estadísticas: el aviso {@code SIN_PERMISO_ESTADISTICAS}, todo con
 *       {@code PERMISO} y la cabecera con sus seguidores (FR-034).</li>
 *   <li>Por {@link CacheRedes} con la clave {@code resumen:fb:<paginaId>:<días>}: 10 minutos en memoria,
 *       «actualizar» pregunta de nuevo y, si Meta falla, la última copia buena de {@code redes_copia_detalle}
 *       (FR-034, research R8). Un resumen con algún grupo en {@code FALLO_META} se enseña, pero no pisa una copia
 *       que ya haya (como la ficha; decisión del dueño del 13/10).</li>
 * </ul>
 */
@Service
public class ResumenesDePagina {

    /** La clave de la caché y de la copia: {@code resumen:fb:<paginaId>:<días>} (data-model). */
    static final String CLAVE = "resumen:fb:";
    /** Los países que enseña la consola (FR-032). */
    static final int PAISES = 10;

    static final String SIN_ANALYZE = "Falta la tarea «Estadísticas» (ANALYZE) de la clave en esta página.";
    static final String SOLO_SEMANA = "Meta solo da los espectadores por día, por semana o por 28 días, y no se "
            + "suman días: solo salen con el periodo de 7 días.";
    static final String SIN_DIAS = "Meta no dio ningún día de este periodo.";
    private static final String SIN_ESPECTADORES = "Meta no dio los espectadores de la semana.";

    private final LectorFacebook lector;
    private final PaginasDeFacebook paginas;
    private final CacheRedes cache;
    private final Clock reloj;

    public ResumenesDePagina(LectorFacebook lector, PaginasDeFacebook paginas, CacheRedes cache, Clock reloj) {
        this.lector = lector;
        this.paginas = paginas;
        this.cache = cache;
        this.reloj = reloj;
    }

    /**
     * @throws IllegalArgumentException     si el paginaId no son dígitos o el periodo no es 7, 14 o 30 (400)
     * @throws RecursoNoEncontradoException si la clave no lee esa página (404)
     * @throws FalloMeta                    si Meta falla y no hay copia (502 o 503)
     */
    public ResumenPagina resumen(String paginaId, int dias, boolean actualizar) {
        PaginasDeFacebook.validar(paginaId);
        if (!ResumenesDeCuenta.PERIODOS.contains(dias)) {
            throw new IllegalArgumentException("El periodo tiene que ser de 7, 14 o 30 días.");
        }
        PaginaFacebook pagina = paginas.pagina(paginaId);
        return cache.obtener(CLAVE + paginaId + ":" + dias, actualizar, ResumenPagina.class, ResumenPagina::comoCopia,
                () -> calcular(pagina, dias));
    }

    /** Pide a Meta y arma el resumen, sin caché. */
    ResumenPagina calcular(PaginaFacebook pagina, int dias) {
        Instant hasta = reloj.instant().truncatedTo(ChronoUnit.SECONDS);
        Instant desde = hasta.minus(Duration.ofDays(dias));
        Rango rango = new Rango(desde.minus(Duration.ofDays(dias)), desde, hasta);
        boolean conEstadisticas = !Boolean.FALSE.equals(pagina.puedeVerEstadisticas());
        DatosPagina datos = lector.datosPagina(pagina.paginaId(), rango, dias == 7, conEstadisticas);

        ResumenPagina.Pagina cabecera = new ResumenPagina.Pagina(pagina.paginaId(), pagina.nombre(), pagina.foto(),
                datos.seguidores());
        ResumenCuenta.Periodo periodo = new ResumenCuenta.Periodo(dias, desde, hasta);
        if (!datos.conEstadisticas()) return sinEstadisticas(cabecera, periodo);

        ParIndicador ganados = suma(datos.seguidoresGanados(), rango);
        ParIndicador perdidos = suma(datos.seguidoresPerdidos(), rango);
        Indicadores indicadores = new Indicadores(
                suma(datos.visualizaciones(), rango),
                espectadores(datos.espectadoresSemana(), rango, dias),
                suma(datos.interacciones(), rango),
                suma(datos.visitas(), rango),
                suma(datos.reproducciones3s(), rango),
                suma(datos.tiempoVideo(), rango),
                suma(datos.clicsAcciones(), rango),
                ganados,
                perdidos,
                new ParIndicador(neto(ganados.actual(), perdidos.actual()), neto(ganados.anterior(), perdidos.anterior())));

        Desglose paises = datos.seguidoresPorPais();
        if (paises.motivo() == null && paises.partes().size() > PAISES) {
            paises = new Desglose(paises.partes().subList(0, PAISES), null, null);
        }
        return new ResumenPagina(reloj.instant(), false, null, cabecera, periodo, indicadores,
                serieVisualizaciones(datos.visualizaciones(), rango),
                serieSeguidores(datos.seguidoresGanados(), datos.seguidoresPerdidos(), rango),
                reacciones(datos.reacciones(), rango), datos.publico(), paises, List.of());
    }

    // ------------------------------------------------------------------ las piezas

    /** La página sin ANALYZE: todo con {@code PERMISO}, sin series, y el aviso (FR-034). */
    private ResumenPagina sinEstadisticas(ResumenPagina.Pagina cabecera, ResumenCuenta.Periodo periodo) {
        Cifra permiso = Cifra.noDisponible(Motivo.PERMISO, SIN_ANALYZE);
        ParIndicador par = new ParIndicador(permiso, permiso);
        Desglose sinPermiso = Desglose.noDisponible(Motivo.PERMISO, SIN_ANALYZE);
        return new ResumenPagina(reloj.instant(), false, null, cabecera, periodo,
                new Indicadores(par, par, par, par, par, par, par, par, par, par), List.of(), List.of(), sinPermiso,
                new Publico(sinPermiso, sinPermiso), sinPermiso, List.of(AvisoFicha.SIN_PERMISO_ESTADISTICAS));
    }

    /** La suma de los días de cada periodo; el motivo de la serie si Meta no la dio. */
    static ParIndicador suma(Serie<Long> serie, Rango rango) {
        if (serie.motivo() != null) {
            Cifra sin = Cifra.noDisponible(serie.motivo(), serie.detalle());
            return new ParIndicador(sin, sin);
        }
        return new ParIndicador(sumaEntre(serie, rango.desde(), rango.hasta()),
                sumaEntre(serie, rango.desdeAnterior(), rango.desde()));
    }

    private static Cifra sumaEntre(Serie<Long> serie, Instant desde, Instant hasta) {
        List<Dia<Long>> dias = entre(serie, desde, hasta);
        if (dias.isEmpty()) return Cifra.noDisponible(Motivo.SIN_DATO, SIN_DIAS);
        return Cifra.de(dias.stream().mapToLong(Dia::valor).sum());
    }

    /**
     * Los espectadores (FR-029): solo con 7 días, y el valor de la semana que acaba el último día de cada periodo,
     * tal cual. <b>Nunca una suma de días.</b> Con 14 o 30 días, {@code PERIODO}.
     */
    static ParIndicador espectadores(Serie<Long> semanas, Rango rango, int dias) {
        if (dias != 7) {
            Cifra periodo = Cifra.noDisponible(Motivo.PERIODO, SOLO_SEMANA);
            return new ParIndicador(periodo, periodo);
        }
        if (semanas == null) {
            Cifra sin = Cifra.noDisponible(Motivo.FALLO_META, SIN_ESPECTADORES);
            return new ParIndicador(sin, sin);
        }
        if (semanas.motivo() != null) {
            Cifra sin = Cifra.noDisponible(semanas.motivo(), semanas.detalle());
            return new ParIndicador(sin, sin);
        }
        return new ParIndicador(ultimaSemana(semanas, rango.desde(), rango.hasta()),
                ultimaSemana(semanas, rango.desdeAnterior(), rango.desde()));
    }

    private static Cifra ultimaSemana(Serie<Long> semanas, Instant desde, Instant hasta) {
        List<Dia<Long>> dias = entre(semanas, desde, hasta);
        if (dias.isEmpty()) return Cifra.noDisponible(Motivo.SIN_DATO, SIN_DIAS);
        Dia<Long> ultimo = dias.getFirst();
        for (Dia<Long> d : dias) {
            if (d.fin().isAfter(ultimo.fin())) ultimo = d;
        }
        return Cifra.de(ultimo.valor());
    }

    /** Ganados − perdidos, solo si están los dos; si no, el motivo del que falta (FR-028). */
    static Cifra neto(Cifra ganados, Cifra perdidos) {
        if (ganados.valor() != null && perdidos.valor() != null) {
            return Cifra.de(ganados.valor().longValue() - perdidos.valor().longValue());
        }
        Cifra falta = ganados.valor() == null ? ganados : perdidos;
        return Cifra.noDisponible(falta.motivo(), falta.detalle());
    }

    /** Las visualizaciones de cada día del periodo, con la fecha de Meta (FR-030). */
    private static List<PuntoDia> serieVisualizaciones(Serie<Long> serie, Rango rango) {
        if (serie.motivo() != null) return List.of();
        Map<LocalDate, Long> porFecha = new TreeMap<>();
        for (Dia<Long> d : entre(serie, rango.desde(), rango.hasta())) porFecha.merge(fecha(d.fin()), d.valor(), Long::sum);
        return porFecha.entrySet().stream().map(e -> new PuntoDia(e.getKey(), e.getValue())).toList();
    }

    /** Los ganados y perdidos de cada día del periodo; el que Meta no dio ese día va nulo (FR-030). */
    private static List<PuntoSeguidores> serieSeguidores(Serie<Long> ganados, Serie<Long> perdidos, Rango rango) {
        Map<LocalDate, Long[]> porFecha = new TreeMap<>();
        juntar(porFecha, ganados, rango, 0);
        juntar(porFecha, perdidos, rango, 1);
        return porFecha.entrySet().stream()
                .map(e -> new PuntoSeguidores(e.getKey(), e.getValue()[0], e.getValue()[1])).toList();
    }

    private static void juntar(Map<LocalDate, Long[]> porFecha, Serie<Long> serie, Rango rango, int cual) {
        if (serie.motivo() != null) return;
        for (Dia<Long> d : entre(serie, rango.desde(), rango.hasta())) {
            Long[] par = porFecha.computeIfAbsent(fecha(d.fin()), f -> new Long[2]);
            par[cual] = par[cual] == null ? d.valor() : par[cual] + d.valor();
        }
    }

    /**
     * Las reacciones del periodo por tipo (FR-031): la suma de cada tipo en los días del periodo; un día {@code {}}
     * no suma nada. Sin ninguna, partes vacías y sin motivo; sin ningún día de Meta, {@code SIN_DATO}.
     */
    static Desglose reacciones(Serie<Map<String, Long>> serie, Rango rango) {
        if (serie.motivo() != null) return Desglose.noDisponible(serie.motivo(), serie.detalle());
        List<Dia<Map<String, Long>>> dias = entre(serie, rango.desde(), rango.hasta());
        if (dias.isEmpty()) return Desglose.noDisponible(Motivo.SIN_DATO, SIN_DIAS);
        Map<String, Long> porTipo = new LinkedHashMap<>();
        for (Dia<Map<String, Long>> d : dias) d.valor().forEach((tipo, n) -> porTipo.merge(tipo, n, Long::sum));
        porTipo.values().removeIf(n -> n <= 0);
        return Desglose.de(porTipo);
    }

    // ------------------------------------------------------------------ ayudas

    /** Los días de la serie cuyo fin cae en {@code (desde, hasta]}. */
    private static <T> List<Dia<T>> entre(Serie<T> serie, Instant desde, Instant hasta) {
        List<Dia<T>> dias = new ArrayList<>();
        for (Dia<T> d : serie.dias()) {
            if (d.fin().isAfter(desde) && !d.fin().isAfter(hasta)) dias.add(d);
        }
        return dias;
    }

    /** La fecha que da Meta en {@code end_time} («días de Meta», research R12), como la serie de Instagram. */
    private static LocalDate fecha(Instant fin) {
        return fin.atZone(ZoneOffset.UTC).toLocalDate();
    }
}
