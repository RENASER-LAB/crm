package com.renaser.crm.renaser_crm.redes.infraestructura;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.IntToLongFunction;
import java.util.function.LongUnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.renaser.crm.renaser_crm.redes.aplicacion.FalloMeta;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.AvisoFicha;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Cifra;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Desglose;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.FichaInstagram;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.InteraccionesInstagram;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Medio;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Motivo;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.PerfilInstagram;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.ReproduccionInstagram;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.ResumenInstagram;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.TipoMedio;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram;
import com.renaser.crm.renaser_crm.redes.aplicacion.PublicacionNoExiste;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;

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
 *
 * <p>Desde la 008 (historia 1), cada publicación de la lista tiene su ficha, con las mismas cifras que su
 * fila. Las de {@code @cuenta.prueba.uno} cubren los casos de la spec:
 * <ul>
 *   <li>{@link #FICHA_REEL}: un reel, publicado también en Facebook;</li>
 *   <li>{@link #FICHA_CARRUSEL}: un carrusel con tres imágenes;</li>
 *   <li>{@link #FICHA_POST}: un post promocionado (FR-015) y publicado también en Facebook;</li>
 *   <li>{@link #FICHA_ME_GUSTA_OCULTOS}: un post con los me gusta ocultos;</li>
 *   <li>{@link #FICHA_BORRADA}: sale en la lista, pero ya no existe en Meta ({@link PublicacionNoExiste});</li>
 *   <li>{@link #FICHA_ANTIGUA}: la antigua, sin estadísticas salvo me gusta y comentarios.</li>
 * </ul>
 * Las imágenes son SVG en una URL {@code data:}, para que {@code dev} no llame a ningún sitio de fuera.
 */
public class LectorInstagramFalso implements LectorInstagram {

    public static final String IG_UNO = "10000000000000001";
    public static final String IG_DOS = "10000000000000002";
    public static final String PAGINA_UNO = "900000000000001";
    public static final String PAGINA_DOS = "900000000000002";

    /** Las fichas de {@code @cuenta.prueba.uno} que cubren cada caso (las demás son como su tipo). */
    public static final String FICHA_REEL = "uno-1";
    public static final String FICHA_CARRUSEL = "uno-2";
    public static final String FICHA_POST = "uno-3";
    public static final String FICHA_ME_GUSTA_OCULTOS = "uno-7";
    public static final String FICHA_BORRADA = "uno-11";
    public static final String FICHA_ANTIGUA = "uno-12";

    /**
     * Lo que se puede simular de Meta. {@code FALTAN_PERMISOS_FACEBOOK} (specs/008, T027) deja la clave válida
     * con los permisos de la clave de producción de hoy, sin {@code read_insights} ni
     * {@code pages_read_user_content} (sondeo V1): Instagram sigue igual.
     */
    public enum Fallo { NINGUNO, CLAVE_INVALIDA, CLAVE_TEMPORAL, META_CAIDA, SIN_DM, FALTAN_PERMISOS_FACEBOOK }

    /** Los permisos de la clave nueva del usuario del sistema (sondeo V1): los de Instagram y los de Facebook. */
    public static final List<String> PERMISOS_CLAVE_NUEVA = List.of("read_insights", "pages_show_list", "ads_read",
            "business_management", "instagram_basic", "instagram_manage_insights", "instagram_content_publish",
            "instagram_manage_messages", "pages_read_engagement", "pages_read_user_content", "pages_manage_posts",
            "public_profile");
    /** Los de la clave de producción de hoy (sondeo V1): le faltan {@code read_insights} y {@code pages_read_user_content}. */
    public static final List<String> PERMISOS_CLAVE_DE_PRODUCCION = List.of("pages_show_list", "business_management",
            "instagram_basic", "instagram_manage_insights", "instagram_manage_messages", "pages_read_engagement",
            "public_profile");

    private static final double ANTERIOR = 0.85;
    private static final int PUBLICACIONES_UNO = 12;
    private static final int PUBLICACIONES_DOS = 3;
    /** Los ids de las publicaciones ficticias: {@code uno-3}, {@code dos-1}… */
    private static final Pattern ID_FALSO = Pattern.compile("(uno|dos)-(\\d{1,3})");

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
            case CLAVE_INVALIDA -> new EstadoClave(Clave.INVALIDA, null, null);
            case CLAVE_TEMPORAL -> new EstadoClave(Clave.TEMPORAL, reloj.instant().plus(Duration.ofHours(36)),
                    PERMISOS_CLAVE_NUEVA);
            case FALTAN_PERMISOS_FACEBOOK -> new EstadoClave(Clave.VALIDA, null, PERMISOS_CLAVE_DE_PRODUCCION);
            default -> new EstadoClave(Clave.VALIDA, null, PERMISOS_CLAVE_NUEVA);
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
        boolean uno = uno(igId);
        List<Publicacion> lista = new ArrayList<>();
        for (int i = 0; i < cuantas(uno); i++) {
            TipoPublicacion tipo = tipo(uno, i);
            String id = id(uno, i);
            String texto = primeraLinea(i);
            if (antigua(uno, i)) {
                // Como una publicación antigua: Meta da los me gusta y comentarios del objeto, nada más.
                lista.add(new Publicacion(id, texto, tipo, publicadaEn(i), enlace(id), null, null, null, null, 15L, 2L,
                        null, null));
                continue;
            }
            long alcance = alcance(uno, i);
            lista.add(new Publicacion(id, texto, tipo, publicadaEn(i), enlace(id), alcance, alcance * 3, alcance / 40,
                    alcance / 60, alcance / 12, alcance / 90, alcance / 8,
                    tipo == TipoPublicacion.REEL ? milisegundosMedios(i) / 100 / 10.0 : null));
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

    /**
     * La ficha de una de sus publicaciones, con las cifras de su fila (specs/008, T017). Un id que no está en
     * la lista, o {@link #FICHA_BORRADA}, es {@link PublicacionNoExiste}; uno de la otra cuenta, 404.
     */
    @Override
    public FichaInstagram ficha(String igId, String mediaId) {
        comprobar();
        boolean uno = uno(igId);
        Matcher partes = ID_FALSO.matcher(mediaId == null ? "" : mediaId);
        if (!partes.matches() || FICHA_BORRADA.equals(mediaId)) throw new PublicacionNoExiste();
        boolean deUno = "uno".equals(partes.group(1));
        int i = Integer.parseInt(partes.group(2)) - 1;
        if (i < 0 || i >= cuantas(deUno)) throw new PublicacionNoExiste();
        if (deUno != uno) throw new RecursoNoEncontradoException("Esa publicación no es de esta cuenta de Instagram.");

        TipoPublicacion tipo = tipo(uno, i);
        boolean reel = tipo == TipoPublicacion.REEL;
        Cifra porTipo = Cifra.noDisponible(Motivo.TIPO);
        Desglose accionesPorTipo = Desglose.noDisponible(Motivo.TIPO, null);
        String texto = primeraLinea(i) + "\nSegunda línea, con <b>etiquetas</b> que se tienen que ver como texto.";

        if (antigua(uno, i)) {
            Cifra vieja = Cifra.noDisponible(Motivo.ANTIGUEDAD);
            return new FichaInstagram(reloj.instant(), false, null, null, mediaId, igId, null, tipo, publicadaEn(i),
                    enlace(mediaId), texto, medios(tipo, i),
                    new ResumenInstagram(vieja, vieja, vieja, reel ? porTipo : vieja, reel ? porTipo : vieja, vieja),
                    new InteraccionesInstagram(Cifra.de(15), Cifra.de(2), vieja, vieja, vieja),
                    reel ? new PerfilInstagram(porTipo, accionesPorTipo)
                            : new PerfilInstagram(vieja, Desglose.noDisponible(Motivo.ANTIGUEDAD, null)),
                    reel ? new ReproduccionInstagram(vieja, vieja, vieja) : null,
                    List.of(AvisoFicha.ANTIGUA_SIN_ESTADISTICAS));
        }

        long alcance = alcance(uno, i);
        long vistas = alcance * 3;
        long meGusta = alcance / 12;
        long toquesBio = alcance / 50;
        boolean promocionada = FICHA_POST.equals(mediaId);
        Cifra enFacebook = FICHA_REEL.equals(mediaId) || FICHA_POST.equals(mediaId) ? Cifra.de(alcance / 5)
                : Cifra.noDisponible(Motivo.SIN_DATO, LectorInstagramMeta.SOLO_SI_EN_FACEBOOK);

        Map<String, Long> acciones = new LinkedHashMap<>();
        acciones.put("bio_link_clicked", toquesBio);
        acciones.put("direction", alcance / 120);
        acciones.put("call", alcance / 300);
        acciones.put("text", alcance / 400);
        acciones.put("email", 1L);
        acciones.put("other", 2L);

        return new FichaInstagram(reloj.instant(), false, null, null, mediaId, igId, null, tipo, publicadaEn(i),
                enlace(mediaId), texto, medios(tipo, i),
                new ResumenInstagram(
                        promocionada ? Cifra.organicoYPromocion(vistas, vistas + 900) : Cifra.de(vistas),
                        Cifra.de(alcance), Cifra.de(alcance / 8),
                        reel ? porTipo : Cifra.de(toquesBio),
                        reel ? porTipo : Cifra.de(alcance / 100),
                        enFacebook),
                new InteraccionesInstagram(
                        promocionada ? Cifra.organicoYPromocion(meGusta, meGusta + 25) : Cifra.de(meGusta),
                        Cifra.de(alcance / 90), Cifra.de(alcance / 60), Cifra.de(alcance / 40), Cifra.de(alcance / 300)),
                reel ? new PerfilInstagram(porTipo, accionesPorTipo)
                        : new PerfilInstagram(Cifra.de(alcance / 20), Desglose.de(acciones)),
                reel ? new ReproduccionInstagram(Cifra.de(milisegundosMedios(i)), Cifra.de(milisegundosMedios(i) * vistas),
                        Cifra.de(30.0 + i * 1.5)) : null,
                FICHA_ME_GUSTA_OCULTOS.equals(mediaId) ? List.of(AvisoFicha.ME_GUSTA_OCULTOS) : List.of());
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

    // ------------------------------------------------------------------ las publicaciones ficticias

    private static int cuantas(boolean uno) {
        return uno ? PUBLICACIONES_UNO : PUBLICACIONES_DOS;
    }

    /** La primera cuenta alterna reel, carrusel, post y reel; la segunda solo tiene posts. */
    private static TipoPublicacion tipo(boolean uno, int i) {
        if (!uno) return TipoPublicacion.POST;
        return switch (i % 4) {
            case 1 -> TipoPublicacion.CARRUSEL;
            case 2 -> TipoPublicacion.POST;
            default -> TipoPublicacion.REEL;
        };
    }

    private static String id(boolean uno, int i) {
        return (uno ? "uno-" : "dos-") + (i + 1);
    }

    private static String primeraLinea(int i) {
        return "Publicación de prueba " + (i + 1) + " de la cuenta ficticia";
    }

    private static String enlace(String id) {
        return "https://www.instagram.com/p/PRUEBA-" + id + "/";
    }

    /** La última de la primera cuenta es la antigua, sin estadísticas. */
    private static boolean antigua(boolean uno, int i) {
        return uno && i == PUBLICACIONES_UNO - 1;
    }

    private static long alcance(boolean uno, int i) {
        return uno ? 1800 - 120L * i : 60 - 10L * i;
    }

    /** El tiempo medio de un reel, en milisegundos como lo da Meta: 6,4 s el primero, 0,7 s más cada uno. */
    private static long milisegundosMedios(int i) {
        return Math.round((6.4 + i * 0.7) * 1000);
    }

    private Instant publicadaEn(int i) {
        return reloj.instant().minus(Duration.ofDays(3L * i).plusHours(2));
    }

    /** Un reel, su miniatura; un carrusel, tres imágenes; un post, una. */
    private static List<Medio> medios(TipoPublicacion tipo, int i) {
        String nombre = "Prueba " + (i + 1);
        return switch (tipo) {
            case REEL, VIDEO -> List.of(new Medio(TipoMedio.VIDEO, null, imagenDePrueba(nombre + " · video")));
            case CARRUSEL -> List.of(
                    new Medio(TipoMedio.IMAGEN, imagenDePrueba(nombre + " · 1 de 3"), null),
                    new Medio(TipoMedio.IMAGEN, imagenDePrueba(nombre + " · 2 de 3"), null),
                    new Medio(TipoMedio.IMAGEN, imagenDePrueba(nombre + " · 3 de 3"), null));
            case POST -> List.of(new Medio(TipoMedio.IMAGEN, imagenDePrueba(nombre), null));
        };
    }

    /**
     * Un cuadrado gris con un rótulo, como SVG en una URL {@code data:}: no sale a ningún sitio. También la
     * usa {@link LectorFacebookFalso} para las fotos de sus páginas.
     */
    static String imagenDePrueba(String rotulo) {
        String svg = "<svg xmlns='http://www.w3.org/2000/svg' width='1080' height='1080'>"
                + "<rect width='1080' height='1080' fill='#c9d3dc'/>"
                + "<text x='540' y='560' font-family='sans-serif' font-size='64' text-anchor='middle' fill='#1f2933'>"
                + rotulo + "</text></svg>";
        return "data:image/svg+xml," + svg.replace("%", "%25").replace("#", "%23").replace("<", "%3C")
                .replace(">", "%3E").replace(" ", "%20").replace("·", "%C2%B7");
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
