package com.renaser.crm.renaser_crm.redes.analisis.dominio;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * Todo lo que se calcula de una cuenta en un periodo (spec 050, FR-012 a FR-017 y FR-021 a FR-024). Java puro: la
 * lectura de Meta y la pantalla no entran aquí.
 *
 * <ul>
 *   <li>Lo que Meta no dio es nulo y queda fuera de sumas y medianas; nunca cuenta como cero.</li>
 *   <li>Las medianas dicen con cuántas publicaciones se calcularon, y con menos de 5 son «muestra chica».</li>
 *   <li>Una cuenta es de una sola red: Instagram y Facebook nunca se suman en un mismo total.</li>
 *   <li>Mejores y peores se ordenan por interés, nunca por vistas. Quedan fuera las de menos de 3 días y las de menos de
 *       100 personas. Con menos de 6 válidas, ninguna sale a la vez en las dos listas, y sin interés ninguna es «mejor».</li>
 * </ul>
 */
public final class CalculoDeCuenta {

    public static final int MINIMO_PARA_EXPLICAR = 8;
    static final Duration RECIENTE = Duration.ofDays(3);
    static final long POCA_GENTE = 100;
    static final int POR_LISTA = 3;

    private final Red red;
    private final List<Publicacion> todas;
    private final List<Publicacion> delPeriodo;
    private final Instant ahora;
    private final ZoneId zona;
    private final Dias dias;

    /** @param todas las publicaciones guardadas de la cuenta (12 meses); el periodo se recorta aquí */
    public CalculoDeCuenta(Red red, List<Publicacion> todas, Instant ahora, ZoneId zona, Dias dias) {
        this.red = Objects.requireNonNull(red);
        this.todas = List.copyOf(todas);
        this.ahora = ahora;
        this.zona = zona;
        this.dias = dias;
        Instant desde = ahora.minus(dias.valor(), ChronoUnit.DAYS);
        this.delPeriodo = this.todas.stream().filter(p -> !p.publicadaEn().isBefore(desde)).toList();
    }

    public int publicaciones() {
        return delPeriodo.size();
    }

    /** Días desde la última publicación de la cuenta, en fechas de Lima; nulo si nunca publicó (AC-06). */
    public Integer diasSinPublicar() {
        return todas.stream().map(Publicacion::publicadaEn).max(Comparator.naturalOrder())
                .map(ultima -> (int) ChronoUnit.DAYS.between(fecha(ultima), fecha(ahora))).orElse(null);
    }

    public FormatoCalculado formato(Formato formato) {
        List<Publicacion> delFormato = delPeriodo.stream().filter(p -> p.formato() == formato).toList();
        List<PublicacionCalculada> calculadas = calcular(delFormato).stream()
                .sorted(Comparator.comparing((PublicacionCalculada c) -> c.publicacion().publicadaEn()).reversed()
                        .thenComparing(c -> c.publicacion().id()))
                .toList();
        List<PublicacionCalculada> validas = calculadas.stream().filter(PublicacionCalculada::valida)
                .sorted(Comparator.comparing(PublicacionCalculada::interes).reversed()
                        .thenComparing(Comparator.comparing((PublicacionCalculada c) -> c.publicacion().publicadaEn()).reversed())
                        .thenComparing(c -> c.publicacion().id()))
                .toList();
        // Con 6 o más válidas, tres y tres. Con menos, se parten por la mitad: ninguna sale en las dos listas.
        // Una que nadie guardó, compartió ni comentó no es de las mejores, aunque las demás tampoco.
        int conInteres = (int) validas.stream().filter(c -> c.interes() > 0).count();
        int mejores = Math.min(conInteres, Math.min(POR_LISTA, (validas.size() + 1) / 2));
        int peores = Math.min(POR_LISTA, validas.size() - mejores);
        List<PublicacionCalculada> listaMejores = validas.subList(0, mejores);
        List<PublicacionCalculada> listaPeores = new ArrayList<>(validas.subList(validas.size() - peores, validas.size()));
        java.util.Collections.reverse(listaPeores);
        return new FormatoCalculado(formato, delFormato.size(),
                medida(delFormato, p -> Interes.de(red, p.cifras())),
                medida(delFormato, p -> numero(p.cifras().alcance())),
                medida(delFormato, p -> numero(p.cifras().vistas())),
                List.copyOf(listaMejores), List.copyOf(listaPeores), calculadas, validas.size(),
                validas.size() >= MINIMO_PARA_EXPLICAR && mejores > 0);
    }

    /** Cuántas veces más lejos llega el video que el flyer (alcance mediano); nulo si falta uno o el flyer es 0 (FR-021). */
    public Double vecesVideoSobreFlyer() {
        Double video = formato(Formato.VIDEO).alcance().valor();
        Double flyer = formato(Formato.FLYER).alcance().valor();
        if (video == null || flyer == null || flyer <= 0) return null;
        return Redondeo.dos(video / flyer);
    }

    public Ritmo ritmo() {
        double porSemana = Redondeo.dos(delPeriodo.size() / (dias.valor() / 7.0));
        List<LocalDate> fechas = delPeriodo.stream().map(p -> fecha(p.publicadaEn())).sorted().toList();
        Integer hueco = null;
        for (int i = 1; i < fechas.size(); i++) {
            int salto = (int) ChronoUnit.DAYS.between(fechas.get(i - 1), fechas.get(i));
            if (hueco == null || salto > hueco) hueco = salto;
        }
        List<RitmoDeFormato> porFormato = java.util.stream.Stream.of(Formato.values()).map(f -> {
            long n = delPeriodo.stream().filter(p -> p.formato() == f).count();
            return new RitmoDeFormato(f, Redondeo.dos(n / (dias.valor() / 7.0)), Redondeo.dos(n / (dias.valor() / 30.0)));
        }).toList();
        return new Ritmo(porSemana, hueco, diasSinPublicar(), diaConMas(fechas), porFormato);
    }

    /** La mediana de vistas de los videos de cada mes del periodo, del más antiguo al actual (FR-024). */
    public List<MesDeVideos> evolucion() {
        YearMonth primero = YearMonth.from(fecha(ahora.minus(dias.valor(), ChronoUnit.DAYS)));
        YearMonth ultimo = YearMonth.from(fecha(ahora));
        List<MesDeVideos> meses = new ArrayList<>();
        for (YearMonth mes = primero; !mes.isAfter(ultimo); mes = mes.plusMonths(1)) {
            YearMonth actual = mes;
            List<Publicacion> videos = delPeriodo.stream().filter(p -> p.formato() == Formato.VIDEO)
                    .filter(p -> YearMonth.from(fecha(p.publicadaEn())).equals(actual)).toList();
            meses.add(new MesDeVideos(mes, videos.size(), medida(videos, p -> numero(p.cifras().vistas())).valor()));
        }
        return meses;
    }

    // ------------------------------------------------------------------ por publicación

    private List<PublicacionCalculada> calcular(List<Publicacion> delFormato) {
        Double medianaInteres = medida(delFormato, p -> Interes.de(red, p.cifras())).valor();
        Double medianaVistasReels = medida(delFormato.stream().filter(p -> p.tipo() == TipoDePublicacion.REEL).toList(),
                p -> numero(p.cifras().vistas())).valor();
        List<PublicacionCalculada> calculadas = new ArrayList<>();
        for (Publicacion p : delFormato) {
            Double interes = Interes.de(red, p.cifras());
            Double veces = interes == null || medianaInteres == null || medianaInteres <= 0 ? null
                    : Redondeo.dos(interes / medianaInteres);
            Double multiplo = p.tipo() != TipoDePublicacion.REEL || p.cifras().vistas() == null || medianaVistasReels == null
                    || medianaVistasReels <= 0 ? null : Redondeo.dos(p.cifras().vistas() / medianaVistasReels);
            boolean reciente = Duration.between(p.publicadaEn(), ahora).compareTo(RECIENTE) < 0;
            boolean pocaGente = p.cifras().alcance() != null && p.cifras().alcance() < POCA_GENTE;
            calculadas.add(new PublicacionCalculada(p, interes, veces, multiplo, reciente, pocaGente));
        }
        return calculadas;
    }

    // ------------------------------------------------------------------ ayudas

    private static Medida medida(List<Publicacion> publicaciones, Function<Publicacion, Double> cifra) {
        return Medida.mediana(publicaciones.stream().map(cifra).toList());
    }

    private static Double numero(Long valor) {
        return valor == null ? null : valor.doubleValue();
    }

    private LocalDate fecha(Instant instante) {
        return instante.atZone(zona).toLocalDate();
    }

    /** El día (AAAA-MM-DD, fecha de Lima) con más publicaciones; con empate, el más reciente. Nulo si no hubo ninguna. */
    private String diaConMas(List<LocalDate> fechas) {
        Map<LocalDate, Integer> cuenta = new java.util.HashMap<>();
        fechas.forEach(f -> cuenta.merge(f, 1, Integer::sum));
        return cuenta.entrySet().stream().max(Map.Entry.<LocalDate, Integer>comparingByValue()
                        .thenComparing(Map.Entry.comparingByKey()))
                .map(e -> e.getKey().toString()).orElse(null);
    }
}
