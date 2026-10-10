package com.renaser.crm.renaser_crm.redes.infraestructura;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.IntToLongFunction;
import java.util.function.LongUnaryOperator;

import com.renaser.crm.renaser_crm.redes.aplicacion.FalloMeta;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram;

/**
 * El lector de Instagram de {@code dev} y de las pruebas (specs/006, research R2; constitución VI): dos
 * cuentas FICTICIAS, sin llamar a Meta. Nada de esto describe una cuenta real.
 *
 * <ul>
 *   <li>{@code @cuenta.prueba.uno}: 2 360 seguidores, crecimiento y 12 publicaciones, con reels y una
 *       antigua sin métricas;</li>
 *   <li>{@code @cuenta.prueba.dos}: 74 seguidores, sin crecimiento (Meta no lo da por debajo de 100) y sin
 *       respuestas ni reposts.</li>
 * </ul>
 *
 * <p>Las cifras salen de la duración del periodo, así que 7, 14 y 30 días dan números distintos. Un
 * periodo que terminó hace más de una hora es el «anterior» y da un 15 % menos: así se ve la variación.
 * {@link #simular(Fallo)} reproduce los fallos de Meta en las pruebas.
 */
public class LectorInstagramFalso implements LectorInstagram {

    public static final String IG_UNO = "10000000000000001";
    public static final String IG_DOS = "10000000000000002";
    public static final String PAGINA_UNO = "900000000000001";
    public static final String PAGINA_DOS = "900000000000002";

    /** Lo que se puede simular de Meta. */
    public enum Fallo { NINGUNO, CLAVE_INVALIDA, CLAVE_TEMPORAL, META_CAIDA, SIN_DM }

    private static final double ANTERIOR = 0.85;

    private final Clock reloj;
    private volatile Fallo fallo = Fallo.NINGUNO;

    public LectorInstagramFalso(Clock reloj) {
        this.reloj = reloj;
    }

    /** Para las pruebas y para ver los avisos en {@code dev}. {@code NINGUNO} lo deja como estaba. */
    public void simular(Fallo fallo) {
        this.fallo = fallo == null ? Fallo.NINGUNO : fallo;
    }

    @Override
    public List<CuentaInstagram> cuentas() {
        comprobar();
        return List.of(
                new CuentaInstagram(IG_UNO, PAGINA_UNO, "Cuenta de prueba uno", "cuenta.prueba.uno", 2360L),
                new CuentaInstagram(IG_DOS, PAGINA_DOS, "Cuenta de prueba dos", "cuenta.prueba.dos", 74L));
    }

    @Override
    public EstadoClave estadoClave() {
        return switch (fallo) {
            case CLAVE_INVALIDA -> new EstadoClave(Clave.INVALIDA, null);
            case CLAVE_TEMPORAL -> new EstadoClave(Clave.TEMPORAL, reloj.instant().plus(Duration.ofHours(36)));
            default -> new EstadoClave(Clave.VALIDA, null);
        };
    }

    @Override
    public Perfil perfil(String igId) {
        comprobar();
        return uno(igId)
                ? new Perfil("cuenta.prueba.uno", "Cuenta de prueba uno", 2360L, 148L, null)
                : new Perfil("cuenta.prueba.dos", "Cuenta de prueba dos", 74L, 9L, null);
    }

    @Override
    public Totales totales(String igId, Instant desde, Instant hasta) {
        comprobar();
        boolean uno = uno(igId);
        double factor = dias(desde, hasta) * (esAnterior(hasta) ? ANTERIOR : 1.0) / (uno ? 1 : 20);
        LongUnaryOperator por = base -> Math.round(base * factor);
        return new Totales(
                por.applyAsLong(410), por.applyAsLong(1230), por.applyAsLong(38), por.applyAsLong(96),
                por.applyAsLong(52), por.applyAsLong(9), por.applyAsLong(7), por.applyAsLong(70),
                por.applyAsLong(8), por.applyAsLong(9), por.applyAsLong(6),
                uno ? por.applyAsLong(2) : null,
                uno ? por.applyAsLong(1) : null);
    }

    @Override
    public List<AlcanceFormato> alcancePorFormato(String igId, Instant desde, Instant hasta) {
        long alcance = totales(igId, desde, hasta).alcance();
        List<AlcanceFormato> formatos = uno(igId)
                ? List.of(new AlcanceFormato("REEL", Math.round(alcance * 0.55)),
                        new AlcanceFormato("POST", Math.round(alcance * 0.20)),
                        new AlcanceFormato("CAROUSEL_CONTAINER", Math.round(alcance * 0.15)),
                        new AlcanceFormato("STORY", Math.round(alcance * 0.10)))
                : List.of(new AlcanceFormato("STORY", Math.round(alcance * 0.30)),
                        new AlcanceFormato("POST", Math.round(alcance * 0.70)));
        return formatos.stream().sorted(Comparator.comparingLong(AlcanceFormato::valor).reversed()).toList();
    }

    @Override
    public List<PuntoSerie> serieAlcance(String igId, Instant desde, Instant hasta) {
        comprobar();
        long base = uno(igId) ? 410 : 20;
        return porDia(desde, hasta, i -> Math.round(base * (0.7 + 0.06 * ((i * 37) % 10))));
    }

    @Override
    public Optional<CrecimientoSeguidores> crecimientoSeguidores(String igId, Instant desde, Instant hasta) {
        comprobar();
        if (!uno(igId)) return Optional.empty();
        List<PuntoSerie> nuevosPorDia = porDia(desde, hasta, i -> 1 + (i % 3));
        long nuevos = nuevosPorDia.stream().mapToLong(PuntoSerie::valor).sum();
        long seFueron = nuevos / 4;
        return Optional.of(new CrecimientoSeguidores(nuevos, seFueron, nuevos - seFueron, nuevosPorDia));
    }

    @Override
    public List<Publicacion> publicaciones(String igId) {
        comprobar();
        Instant ahora = reloj.instant();
        List<Publicacion> lista = new ArrayList<>();
        int cuantas = uno(igId) ? 12 : 3;
        TipoPublicacion[] tipos = uno(igId)
                ? new TipoPublicacion[] {TipoPublicacion.REEL, TipoPublicacion.CARRUSEL, TipoPublicacion.POST,
                        TipoPublicacion.REEL}
                : new TipoPublicacion[] {TipoPublicacion.POST};
        for (int i = 0; i < cuantas; i++) {
            TipoPublicacion tipo = tipos[i % tipos.length];
            Instant cuando = ahora.minus(Duration.ofDays(3L * i).plusHours(2));
            String id = (uno(igId) ? "uno-" : "dos-") + (i + 1);
            String texto = "Publicación de prueba " + (i + 1) + " de la cuenta ficticia";
            String enlace = "https://www.instagram.com/p/PRUEBA-" + id + "/";
            boolean sinMetricas = uno(igId) && i == cuantas - 1;
            if (sinMetricas) {
                // Como una publicación antigua: Meta da los me gusta y comentarios del objeto, nada más.
                lista.add(new Publicacion(id, texto, tipo, cuando, enlace, null, null, null, null, 15L, 2L, null, null));
                continue;
            }
            long alcance = uno(igId) ? 1800 - 120L * i : 60 - 10L * i;
            lista.add(new Publicacion(id, texto, tipo, cuando, enlace, alcance, alcance * 3, alcance / 40,
                    alcance / 60, alcance / 12, alcance / 90, alcance / 8,
                    tipo == TipoPublicacion.REEL ? Math.round((6.4 + i * 0.7) * 10) / 10.0 : null));
        }
        return lista;
    }

    @Override
    public Conversaciones conversaciones(String paginaId, Instant desde) {
        return switch (fallo) {
            case SIN_DM, META_CAIDA -> new Conversaciones(null, "Meta no respondió para esta bandeja (simulado).");
            case CLAVE_INVALIDA -> new Conversaciones(null, new FalloMeta.ClaveInvalida().getMessage());
            default -> new Conversaciones(PAGINA_UNO.equals(paginaId) ? 23L : PAGINA_DOS.equals(paginaId) ? 2L : 0L,
                    null);
        };
    }

    // ------------------------------------------------------------------ ayudas

    private void comprobar() {
        switch (fallo) {
            case CLAVE_INVALIDA -> throw new FalloMeta.ClaveInvalida();
            case META_CAIDA -> throw new FalloMeta.NoDisponible("Meta no respondió (simulado).");
            default -> { }
        }
    }

    private static boolean uno(String igId) {
        if (IG_UNO.equals(igId)) return true;
        if (IG_DOS.equals(igId)) return false;
        throw new FalloMeta.NoDisponible("Esa cuenta de Instagram no está entre las que puede leer la clave.");
    }

    private boolean esAnterior(Instant hasta) {
        return hasta.isBefore(reloj.instant().minus(Duration.ofHours(1)));
    }

    private static long dias(Instant desde, Instant hasta) {
        return Math.max(1, Duration.between(desde, hasta).toDays());
    }

    /** Un punto por día de [desde, hasta), con la fecha de UTC, como {@code end_time} de Meta. */
    private static List<PuntoSerie> porDia(Instant desde, Instant hasta, IntToLongFunction valor) {
        LocalDate dia = desde.atZone(ZoneOffset.UTC).toLocalDate();
        List<PuntoSerie> serie = new ArrayList<>();
        for (int i = 0; i < dias(desde, hasta); i++) {
            serie.add(new PuntoSerie(dia.plusDays(i + 1L), valor.applyAsLong(i)));
        }
        return serie;
    }
}
