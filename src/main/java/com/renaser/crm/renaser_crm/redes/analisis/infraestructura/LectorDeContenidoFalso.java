package com.renaser.crm.renaser_crm.redes.analisis.infraestructura;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.LectorDeContenido;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Cifras;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Red;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.TipoDePublicacion;
import com.renaser.crm.renaser_crm.redes.aplicacion.FalloMeta;

/**
 * El lector del análisis de {@code dev} y de las pruebas (spec 050; constitución VI): cuentas FICTICIAS con 12 meses de
 * publicaciones, sin llamar a Meta. Todo sale del reloj y de fórmulas con el número de la publicación, así que dos lecturas
 * del mismo día dan lo mismo.
 *
 * <ul>
 *   <li>{@link #IG_GRANDE}: 5 200 seguidores y 40 publicaciones en 12 meses: 14 reels, 13 imágenes y 13 carruseles. La más
 *       nueva tiene 2 días (sale «reciente»);</li>
 *   <li>{@link #IG_CON_7_FLYERS}: 74 seguidores, 7 flyers (4 imágenes y 3 carruseles) y 6 reels;</li>
 *   <li>{@link #IG_EN_SILENCIO}: la última publicación fue hace 44 días, y tiene 12;</li>
 *   <li>{@link #FB_UNO}: 20 publicaciones, entre videos y fotos, y un video al que Meta no le da alcance;</li>
 *   <li>{@link #FB_DOS}: 6 publicaciones y sin la tarea ANALYZE para sus cifras de Meta Insights.</li>
 * </ul>
 *
 * <p>Para ver los fallos: {@link #fallarEn} hace fallar la lectura de una cuenta, {@link #limitarEn} la corta como lo hace
 * el límite de uso de Meta, y {@link #simularClaveInvalida}. {@code renaser.redes.analisis.falso-falla-en} lo hace desde la
 * configuración.
 */
public class LectorDeContenidoFalso implements LectorDeContenido {

    public static final String IG_GRANDE = "30000000000000001";
    public static final String IG_CON_7_FLYERS = "30000000000000002";
    public static final String IG_EN_SILENCIO = "30000000000000003";
    public static final String FB_UNO = "910000000000011";
    public static final String FB_DOS = "910000000000012";

    /** Los ids de lo que cubre cada caso. */
    /**
     * Las fotos (flyers) de {@link #FB_UNO}, 10 en total, llevan esta marca en su texto: el proveedor falso del agent-service
     * contesta con un número inventado si la ve, para probar en pantalla que el Validador bloquea el análisis (AC-14).
     */
    public static final String MARCA_NUMERO_INVENTADO = "[[falso:numero-inventado]]";
    public static final String VIDEO_SIN_ALCANCE = FB_UNO + "_4";

    private final Clock reloj;
    private final Map<String, FalloMeta> fallos = new ConcurrentHashMap<>();
    private volatile boolean claveInvalida;
    private final java.util.concurrent.atomic.AtomicInteger llamadas = new java.util.concurrent.atomic.AtomicInteger();

    public LectorDeContenidoFalso(Clock reloj, Collection<String> fallanDesdeElInicio) {
        this.reloj = reloj;
        fallanDesdeElInicio.forEach(this::fallarEn);
    }

    public LectorDeContenidoFalso(Clock reloj) {
        this(reloj, Set.of());
    }

    /** La lectura de esa cuenta falla como si Meta no respondiera. */
    public void fallarEn(String cuentaId) {
        fallos.put(cuentaId, new FalloMeta.NoDisponible("Meta no respondió (falso).", 1, null));
    }

    /** La lectura de esa cuenta se corta como el límite de uso de Meta (su código 4). */
    public void limitarEn(String cuentaId) {
        fallos.put(cuentaId, new FalloMeta.NoDisponible("Meta limitó el uso (falso).", 4, null));
    }

    public void simularClaveInvalida(boolean invalida) {
        this.claveInvalida = invalida;
    }

    /** Cuántas veces se le pidió algo: con el módulo apagado tiene que ser cero (FR-003). */
    public int llamadas() {
        return llamadas.get();
    }

    /** Deja todo como estaba. */
    public void restablecer() {
        fallos.clear();
        claveInvalida = false;
    }

    @Override
    public List<CuentaDeContenido> cuentas() {
        llamadas.incrementAndGet();
        if (claveInvalida) throw new FalloMeta.ClaveInvalida();
        return List.of(
                new CuentaDeContenido(Red.INSTAGRAM, IG_GRANDE, "@analisis.grande", 5_200L, true),
                new CuentaDeContenido(Red.INSTAGRAM, IG_CON_7_FLYERS, "@analisis.siete.flyers", 74L, true),
                new CuentaDeContenido(Red.INSTAGRAM, IG_EN_SILENCIO, "@analisis.en.silencio", 1_240L, true),
                new CuentaDeContenido(Red.FACEBOOK, FB_UNO, "Página de análisis uno", 1_860L, true),
                new CuentaDeContenido(Red.FACEBOOK, FB_DOS, "Página de análisis dos", 58L, false));
    }

    @Override
    public List<PublicacionLeida> publicaciones(CuentaDeContenido cuenta, Instant desde) {
        llamadas.incrementAndGet();
        FalloMeta fallo = fallos.get(cuenta.id());
        if (fallo != null) throw fallo;
        List<PublicacionLeida> todas = switch (cuenta.id()) {
            case IG_GRANDE -> instagramGrande();
            case IG_CON_7_FLYERS -> instagramConSieteFlyers();
            case IG_EN_SILENCIO -> instagramEnSilencio();
            case FB_UNO -> facebook(FB_UNO, 20, 3, 17, true);
            case FB_DOS -> facebook(FB_DOS, 6, 10, 40, false);
            default -> List.of();
        };
        return todas.stream().filter(p -> !p.publicadaEn().isBefore(desde)).toList();
    }

    // ------------------------------------------------------------------ Instagram

    private List<PublicacionLeida> instagramGrande() {
        List<PublicacionLeida> lista = new ArrayList<>();
        TipoDePublicacion[] ciclo = {TipoDePublicacion.REEL, TipoDePublicacion.IMAGEN, TipoDePublicacion.CARRUSEL};
        for (int i = 0; i < 40; i++) {
            // 2, 11, 20… 353 días: la más antigua entra en los 12 meses.
            lista.add(instagram(IG_GRANDE, "g" + i, ciclo[i % 3], 2 + i * 9, i));
        }
        return lista;
    }

    private List<PublicacionLeida> instagramConSieteFlyers() {
        List<PublicacionLeida> lista = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            lista.add(instagram(IG_CON_7_FLYERS, "s" + i, i % 2 == 0 ? TipoDePublicacion.IMAGEN : TipoDePublicacion.CARRUSEL,
                    5 + i * 20, i));
        }
        for (int i = 0; i < 6; i++) {
            lista.add(instagram(IG_CON_7_FLYERS, "sr" + i, TipoDePublicacion.REEL, 12 + i * 25, i + 3));
        }
        return lista;
    }

    private List<PublicacionLeida> instagramEnSilencio() {
        List<PublicacionLeida> lista = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            lista.add(instagram(IG_EN_SILENCIO, "e" + i, i % 2 == 0 ? TipoDePublicacion.REEL : TipoDePublicacion.IMAGEN,
                    44 + i * 25, i));
        }
        return lista;
    }

    /** Cifras que cambian con el número pero no al azar: dos lecturas dan lo mismo. */
    private PublicacionLeida instagram(String cuenta, String id, TipoDePublicacion tipo, int hace, int n) {
        boolean video = tipo == TipoDePublicacion.REEL;
        long alcance = video ? 600 + n * 53L % 500 : 150 + n * 29L % 200;
        Cifras cifras = new Cifras(alcance, video ? alcance * 3 / 2 : alcance + 20, (long) (n % 7) + 1, (long) n % 5,
                (long) n % 4, null, video ? 4.0 + (n % 5) * 0.5 : null, video ? (double) (40 + n * 7 % 40) : null);
        String clave = cuenta + "_" + id;
        return new PublicacionLeida(clave, tipo, reloj.instant().minus(hace, ChronoUnit.DAYS),
                (video ? "Reel de prueba " : "Flyer de prueba ") + id + "\nSegunda línea del texto de ejemplo.",
                "https://instagram.prueba/p/" + clave, "https://scontent.cdninstagram.com/prueba/" + clave + ".jpg", cifras);
    }

    // ------------------------------------------------------------------ Facebook

    /** @param conAlcance falso: sin la tarea ANALYZE no hay cifras de Meta Insights, solo las del objeto */
    private List<PublicacionLeida> facebook(String pagina, int cuantas, int desde, int cada, boolean conAlcance) {
        List<PublicacionLeida> lista = new ArrayList<>();
        for (int i = 1; i <= cuantas; i++) {
            boolean video = i % 2 == 0;
            long espectadores = video ? 800 + i * 41L % 300 : 300 + i * 23L % 150;
            // El video 4 de la primera página no tiene alcance: Meta no lo dio.
            boolean sinAlcance = !conAlcance || pagina.equals(FB_UNO) && i == 4;
            Cifras cifras = new Cifras(sinAlcance ? null : espectadores, sinAlcance ? null : espectadores * 2, null,
                    (long) i % 4, (long) i % 3 + 1, 5L + i % 9, null, null);
            String id = pagina + "_" + i;
            lista.add(new PublicacionLeida(id, video ? TipoDePublicacion.VIDEO : TipoDePublicacion.IMAGEN,
                    reloj.instant().minus(desde + (long) (i - 1) * cada, ChronoUnit.DAYS),
                    (video ? "Video de prueba " : "Foto de prueba ") + i + "\nSegunda línea." + (pagina.equals(FB_UNO) && !video ? "\n" + MARCA_NUMERO_INVENTADO : ""),
                    "https://facebook.prueba/" + id, "https://scontent.fbcdn.net/prueba/" + id + ".jpg", cifras));
        }
        return lista;
    }
}
