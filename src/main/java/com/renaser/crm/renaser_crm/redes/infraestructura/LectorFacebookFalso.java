package com.renaser.crm.renaser_crm.redes.infraestructura;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntToLongFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.renaser.crm.renaser_crm.redes.aplicacion.FalloMeta;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.AvisoFicha;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Cifra;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Desglose;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.FichaFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.InteraccionesFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Medio;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Motivo;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Publico;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.ReproduccionFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.ResumenFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.TipoFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.TipoMedio;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.PublicacionNoExiste;

/**
 * El lector de Facebook de {@code dev} y de las pruebas (specs/008, research R2; constitución VI): dos
 * páginas FICTICIAS, sin llamar a Meta. Nada de esto describe una página real.
 *
 * <ul>
 *   <li>«Página de prueba uno» ({@link #PAGINA_UNO}), con la tarea ANALYZE: 12 publicaciones, una de cada
 *       tipo que dio el sondeo (foto, álbum, portada, videos, evento) y las que la spec pide ver (enlace,
 *       texto, reel, una compartida de otra página, una sin cifras y una de menos de 48 horas);</li>
 *   <li>«Página de prueba dos» ({@link #PAGINA_DOS}), <b>sin</b> ANALYZE: 3 publicaciones con las cifras del
 *       objeto (reacciones, comentarios, compartidos) y sin las de Meta Insights.</li>
 * </ul>
 *
 * <p>Desde la historia 3 (T035), cada publicación de la lista tiene su ficha, con las mismas cifras que su
 * fila. Los casos que cubre:
 * <ul>
 *   <li>{@link #FOTO} (promocionada: tiene visualizaciones de anuncios), {@link #ALBUM} (tres imágenes),
 *       {@link #ENLACE}, {@link #TEXTO} (sin imagen), {@link #EVENTO} y {@link #OTRA};</li>
 *   <li>{@link #VIDEO}, con el tiempo visto por edad y sexo y por país, y {@link #VIDEO_POCAS_PERSONAS}, con
 *       menos de 100 personas: sus dos desgloses llevan {@code MINIMO_PERSONAS};</li>
 *   <li>{@link #COMPARTIDA}: todas sus cifras con {@code COMPARTIDA} (FR-023);</li>
 *   <li>{@link #REEL}: lo que solo daría {@code video_insights} con {@code PERMISO}, porque no se pide
 *       {@code pages_manage_engagement} (segunda ronda de la spec);</li>
 *   <li>{@link #SIN_CIFRAS}: Meta no dio sus estadísticas ({@code FALLO_META}); las del objeto, sí;</li>
 *   <li>{@link #BORRADA} (la portada): sale en la lista, pero ya no existe en Meta ({@link PublicacionNoExiste});</li>
 *   <li>las de la página dos, o cualquiera pedida sin estadísticas: {@code PERMISO} y el aviso
 *       {@code SIN_PERMISO_ESTADISTICAS}, con la vista previa.</li>
 * </ul>
 *
 * <p>Desde la historia 4 (T041), el Resumen de la página ({@link #datosPagina}): series de hasta 60 días de la
 * página uno, distintas por periodo y con su periodo anterior, los espectadores de la semana, el público, las
 * reacciones (con días sin ninguna) y los seguidores por país (11 países, varios por debajo de 100; vacíos con
 * {@link Fallo#PAISES_VACIOS}, como Meta en una página pequeña). La página dos, sin ANALYZE, solo da sus
 * seguidores.
 *
 * <p>Los ids son los de las páginas de {@link LectorInstagramFalso} (cada cuenta de Instagram cuelga de una
 * página) y los de las publicaciones, {@code {paginaId}_{n}}, como los de Meta. Las fotos son SVG en una URL
 * {@code data:}, para que {@code dev} no llame a ningún sitio de fuera. {@link #simular(Fallo)} reproduce los
 * fallos de Meta en las pruebas.
 */
public class LectorFacebookFalso implements LectorFacebook {

    public static final String PAGINA_UNO = LectorInstagramFalso.PAGINA_UNO;
    public static final String PAGINA_DOS = LectorInstagramFalso.PAGINA_DOS;

    /** Las publicaciones de la página uno que cubren cada caso. */
    public static final String FOTO = PAGINA_UNO + "_1";
    public static final String ALBUM = PAGINA_UNO + "_2";
    public static final String VIDEO = PAGINA_UNO + "_3";
    public static final String VIDEO_POCAS_PERSONAS = PAGINA_UNO + "_4";
    public static final String ENLACE = PAGINA_UNO + "_5";
    public static final String TEXTO = PAGINA_UNO + "_6";
    public static final String EVENTO = PAGINA_UNO + "_7";
    public static final String COMPARTIDA = PAGINA_UNO + "_8";
    public static final String REEL = PAGINA_UNO + "_9";
    public static final String OTRA = PAGINA_UNO + "_10";
    public static final String PORTADA = PAGINA_UNO + "_11";
    public static final String SIN_CIFRAS = PAGINA_UNO + "_12";
    /** La portada: sale en la lista, pero su ficha dice que ya no existe en Meta (T035). */
    public static final String BORRADA = PORTADA;
    /** El video de la página dos, la que no tiene ANALYZE. */
    public static final String VIDEO_SIN_ANALYZE = PAGINA_DOS + "_3";

    /**
     * Lo que se puede simular de Meta. {@code FALTAN_PERMISOS} hace que toda lectura falle como lo haría Meta
     * sin los permisos de Facebook: el servicio no debería ni llamar, porque los ve antes en el estado de la
     * clave ({@link LectorInstagramFalso.Fallo#FALTAN_PERMISOS_FACEBOOK}). {@code PAISES_VACIOS} no es un fallo:
     * es la respuesta normal de Meta en una página pequeña, los seguidores por país vacíos (sondeo V14); lo
     * demás sigue igual.
     */
    public enum Fallo { NINGUNO, FALTAN_PERMISOS, CLAVE_INVALIDA, META_CAIDA, PAISES_VACIOS }

    /** Los seguidores de hoy de cada página ({@code followers_count}). */
    public static final long SEGUIDORES_UNO = 1_860;
    public static final long SEGUIDORES_DOS = 58;

    /**
     * Una publicación ficticia de la página uno.
     *
     * @param espectadores nulo si Meta no dio sus cifras
     * @param compartidos  0 si Meta no trae {@code shares}
     */
    private record Ficticia(TipoFacebook tipo, String texto, Duration hace, Long espectadores, boolean compartida,
                            long compartidos) {
    }

    private static final List<Ficticia> UNO = List.of(
            new Ficticia(TipoFacebook.FOTO, "Así quedó el salón para el encuentro de octubre", Duration.ofHours(20),
                    640L, false, 3),
            new Ficticia(TipoFacebook.FOTO, "Álbum: las mejores fotos del taller de liderazgo", Duration.ofDays(3),
                    1180L, false, 9),
            new Ficticia(TipoFacebook.VIDEO, "Video: lo que vivieron los asistentes en dos minutos", Duration.ofDays(5),
                    2310L, false, 5),
            new Ficticia(TipoFacebook.VIDEO, "Un adelanto corto del próximo evento", Duration.ofDays(7), 84L, false, 0),
            new Ficticia(TipoFacebook.ENLACE, "Inscríbete en la web: quedan pocos cupos", Duration.ofDays(9), 520L,
                    false, 2),
            new Ficticia(TipoFacebook.TEXTO, "Gracias a todos por venir. <b>Nos vemos pronto</b>", Duration.ofDays(11),
                    310L, false, 0),
            new Ficticia(TipoFacebook.EVENTO, "Encuentro de noviembre en Lima", Duration.ofDays(13), 970L, false, 1),
            new Ficticia(TipoFacebook.FOTO, "Compartida de otra página: la entrevista a nuestro coach",
                    Duration.ofDays(15), null, true, 0),
            new Ficticia(TipoFacebook.REEL, "Reel: tres ideas para empezar la semana", Duration.ofDays(17), 1650L, false,
                    2),
            new Ficticia(TipoFacebook.OTRO, "Actualizó su información", Duration.ofDays(19), 45L, false, 0),
            new Ficticia(TipoFacebook.FOTO, "Nueva foto de portada", Duration.ofDays(21), 205L, false, 0),
            new Ficticia(TipoFacebook.FOTO, "Una foto de la que Meta no dio cifras", Duration.ofDays(23), null, false, 0));

    private static final List<Ficticia> DOS = List.of(
            new Ficticia(TipoFacebook.FOTO, "Foto de la página sin estadísticas", Duration.ofDays(2), 0L, false, 1),
            new Ficticia(TipoFacebook.TEXTO, "Un aviso de texto", Duration.ofDays(6), 0L, false, 0),
            new Ficticia(TipoFacebook.VIDEO, "Un video de la página sin estadísticas", Duration.ofDays(10), 0L, false, 0));

    /** {@code {paginaId}_{n}}, como los ids de Meta. */
    private static final Pattern ID_FALSO = Pattern.compile("(\\d+)_(\\d{1,3})");
    /** El reparto de las reacciones por tipo, en tantos por ciento, con las claves de Meta. */
    private static final Map<String, Integer> REACCIONES = repartos("like", 60, "love", 20, "wow", 8, "haha", 6,
            "sorry", 4, "anger", 2);
    /** El tiempo visto por edad y sexo, con las claves de Meta ({@code F.25-34}, {@code U.55-64}). */
    private static final Map<String, Integer> EDAD_Y_SEXO = repartos("F.25-34", 30, "M.25-34", 22, "F.35-44", 18,
            "M.35-44", 12, "F.18-24", 8, "M.45-54", 6, "U.55-64", 4);
    /** El tiempo visto por país, con el código ISO que saca el lector real de «Peru (PE)». */
    private static final Map<String, Integer> PAISES = repartos("PE", 70, "MX", 12, "CO", 8, "US", 6, "ES", 4);
    /**
     * Los seguidores por país de la página uno (suman {@link #SEGUIDORES_UNO}): once países, para que la consola
     * enseñe los 10 primeros, y varios por debajo de 100.
     */
    private static final Map<String, Long> SEGUIDORES_POR_PAIS = Map.ofEntries(Map.entry("PE", 1_302L),
            Map.entry("MX", 176L), Map.entry("CO", 121L), Map.entry("US", 96L), Map.entry("ES", 64L),
            Map.entry("AR", 38L), Map.entry("CL", 24L), Map.entry("EC", 17L), Map.entry("BO", 11L),
            Map.entry("VE", 7L), Map.entry("IT", 4L));

    private final Clock reloj;
    private volatile Fallo fallo = Fallo.NINGUNO;

    public LectorFacebookFalso(Clock reloj) {
        this.reloj = reloj;
    }

    /** Para las pruebas. {@code NINGUNO} lo deja como estaba. */
    public void simular(Fallo fallo) {
        this.fallo = fallo == null ? Fallo.NINGUNO : fallo;
    }

    @Override
    public List<PaginaFacebook> paginas() {
        comprobar();
        return List.of(
                new PaginaFacebook(PAGINA_UNO, "Página de prueba uno", LectorInstagramFalso.imagenDePrueba("Uno"), true),
                new PaginaFacebook(PAGINA_DOS, "Página de prueba dos", LectorInstagramFalso.imagenDePrueba("Dos"),
                        false));
    }

    /**
     * Las de la página. Sin estadísticas (la página dos, o {@code conEstadisticas} en falso), las cifras de
     * Meta Insights van nulas y se quedan las del objeto. La compartida y la de {@link #SIN_CIFRAS} no tienen
     * cifras de Meta Insights nunca.
     */
    @Override
    public List<PublicacionFacebook> publicaciones(String paginaId, boolean conEstadisticas) {
        comprobar();
        boolean uno = uno(paginaId);
        List<Ficticia> ficticias = uno ? UNO : DOS;
        boolean estadisticas = conEstadisticas && uno;
        List<PublicacionFacebook> lista = new ArrayList<>();
        for (int i = 0; i < ficticias.size(); i++) {
            Ficticia f = ficticias.get(i);
            String id = paginaId + "_" + (i + 1);
            long base = base(f, i);
            Long espectadores = estadisticas ? f.espectadores() : null;
            lista.add(new PublicacionFacebook(id, f.tipo(), reloj.instant().minus(f.hace()),
                    enlace(id), f.texto(), f.compartida(),
                    espectadores == null ? null : visualizaciones(espectadores),
                    espectadores,
                    base / 15,
                    base / 60,
                    f.compartidos(),
                    espectadores == null ? null : espectadores / 9));
        }
        return lista;
    }

    /**
     * La ficha de una de sus publicaciones, con las cifras de su fila (T035). Un id que no está en la lista de
     * esa página, o {@link #BORRADA}, es {@link PublicacionNoExiste}. {@code paginaNombre} lo pone el servicio.
     */
    @Override
    public FichaFacebook ficha(String paginaId, String postId, boolean conEstadisticas) {
        comprobar();
        boolean uno = uno(paginaId);
        Matcher partes = ID_FALSO.matcher(postId == null ? "" : postId);
        if (!partes.matches() || !paginaId.equals(partes.group(1)) || BORRADA.equals(postId)) {
            throw new PublicacionNoExiste();
        }
        List<Ficticia> ficticias = uno ? UNO : DOS;
        int i = Integer.parseInt(partes.group(2)) - 1;
        if (i < 0 || i >= ficticias.size()) throw new PublicacionNoExiste();

        Ficticia f = ficticias.get(i);
        boolean video = f.tipo() == TipoFacebook.VIDEO || f.tipo() == TipoFacebook.REEL;
        long base = base(f, i);
        long reacciones = base / 15;
        long comentarios = base / 60;
        List<AvisoFicha> avisos = new ArrayList<>();

        // Por qué faltan las cifras de Meta Insights, si faltan: compartida, sin ANALYZE o Meta no las dio.
        Cifra sinInsights = null;
        if (f.compartida()) {
            sinInsights = Cifra.noDisponible(Motivo.COMPARTIDA);
            avisos.add(AvisoFicha.COMPARTIDA);
        } else if (!conEstadisticas || !uno) {
            sinInsights = Cifra.noDisponible(Motivo.PERMISO, LectorFacebookMeta.SIN_ANALYZE);
            avisos.add(AvisoFicha.SIN_PERMISO_ESTADISTICAS);
        } else if (f.espectadores() == null) {
            sinInsights = Cifra.noDisponible(Motivo.FALLO_META, "(#100) Meta no dio las estadísticas (simulado).");
        }

        Cifra rojo = Cifra.noDisponible(Motivo.RED);
        String texto = f.texto() + "\nSegunda línea del texto completo de la publicación de prueba.";
        List<Medio> medios = medios(postId, f.tipo(), i);

        if (sinInsights != null) {
            Desglose sinDesglose = desglose(sinInsights);
            boolean compartida = f.compartida();
            // En la compartida, todas las cifras dicen COMPARTIDA (FR-023); si no, las del objeto sí salen.
            Cifra delObjetoComentarios = compartida ? sinInsights : Cifra.de(comentarios);
            Cifra delObjetoCompartidos = compartida ? sinInsights : Cifra.de(f.compartidos());
            Cifra interacciones = compartida ? sinInsights : Cifra.de(reacciones + comentarios + f.compartidos());
            return new FichaFacebook(reloj.instant(), false, null, null, postId, paginaId, null, f.tipo(),
                    reloj.instant().minus(f.hace()), enlace(postId), texto, medios, compartida,
                    new ResumenFacebook(sinInsights, sinInsights, interacciones,
                            compartida ? sinInsights : clicsEnlace(sinInsights), sinInsights),
                    new Publico(sinDesglose, sinDesglose),
                    new InteraccionesFacebook(sinDesglose, delObjetoComentarios, delObjetoCompartidos, rojo, rojo),
                    video ? new ReproduccionFacebook(sinInsights, sinInsights, sinInsights, sinDesglose, sinDesglose)
                            : null,
                    avisos);
        }

        long espectadores = f.espectadores();
        long vistas = visualizaciones(espectadores);
        long deSeguidores = vistas * 35 / 100;
        long deAnuncios = FOTO.equals(postId) ? vistas / 4 : 0;
        Map<String, Long> origen = new LinkedHashMap<>();
        origen.put("organico", vistas - deAnuncios);
        // Meta no trae «anuncios» en una publicación sin promoción; el lector real los pone a 0 (decisión del 13/10).
        origen.put("anuncios", deAnuncios);

        ReproduccionFacebook reproduccion = null;
        if (f.tipo() == TipoFacebook.REEL) {
            // Lo de un reel solo lo da video_insights, que pide pages_manage_engagement: no se pide.
            Cifra sinGestion = Cifra.noDisponible(Motivo.PERMISO, LectorFacebookMeta.SIN_GESTION_DE_REELS);
            Desglose sinGestionDesglose = Desglose.noDisponible(Motivo.PERMISO, LectorFacebookMeta.SIN_GESTION_DE_REELS);
            reproduccion = new ReproduccionFacebook(sinGestion, sinGestion, sinGestion, sinGestionDesglose,
                    sinGestionDesglose);
            avisos.add(AvisoFicha.REEL_SIN_PERMISO_DE_GESTION);
        } else if (video) {
            long reproducciones = vistas * 55 / 100;
            long medio = espectadores < 100 ? 9_800 : 14_200;
            long total = medio * reproducciones;
            Desglose porEdad = espectadores < 100 ? Desglose.noDisponible(Motivo.MINIMO_PERSONAS, null)
                    : Desglose.de(repartir(total, EDAD_Y_SEXO));
            Desglose porPais = espectadores < 100 ? Desglose.noDisponible(Motivo.MINIMO_PERSONAS, null)
                    : Desglose.de(repartir(total, PAISES));
            reproduccion = new ReproduccionFacebook(Cifra.de(medio), Cifra.de(reproducciones), Cifra.de(total), porEdad,
                    porPais);
        }

        return new FichaFacebook(reloj.instant(), false, null, null, postId, paginaId, null, f.tipo(),
                reloj.instant().minus(f.hace()), enlace(postId), texto, medios, false,
                new ResumenFacebook(Cifra.de(vistas), Cifra.de(espectadores),
                        Cifra.de(reacciones + comentarios + f.compartidos()),
                        Cifra.noDisponible(Motivo.SIN_CONFIRMAR, LectorFacebookMeta.CLICS_ENLACE_SIN_CONFIRMAR),
                        Cifra.de(espectadores / 9)),
                new Publico(Desglose.de(Map.of("seguidores", deSeguidores, "otros", vistas - deSeguidores)),
                        Desglose.de(origen)),
                new InteraccionesFacebook(Desglose.de(repartir(reacciones, REACCIONES)), Cifra.de(comentarios),
                        Cifra.de(f.compartidos()), rojo, rojo),
                reproduccion,
                avisos);
    }

    /**
     * Lo de la página uno para su Resumen (T041): un valor por día de {@code desdeAnterior} a {@code hasta}, que
     * depende de cuántos días atrás queda, así 7, 14 y 30 días dicen lo mismo de los días que comparten. Las
     * visualizaciones suben (el periodo gana al anterior) y las visitas bajan un poco; uno de cada cinco días no
     * tiene reacciones ({@code {}}). Los espectadores de la semana son menos que la suma de sus visualizaciones.
     * Sin estadísticas, solo los seguidores; la página dos con estadísticas falla como Meta sin ANALYZE.
     */
    @Override
    public DatosPagina datosPagina(String paginaId, Rango rango, boolean conEspectadores, boolean conEstadisticas) {
        comprobar();
        boolean uno = uno(paginaId);
        if (!conEstadisticas) return DatosPagina.soloSeguidores(uno ? SEGUIDORES_UNO : SEGUIDORES_DOS);
        if (!uno) {
            throw new FalloMeta.NoDisponible("(#10) La clave no tiene la tarea ANALYZE en esta página (simulado).", 10,
                    null);
        }

        int total = (int) Duration.between(rango.desdeAnterior(), rango.hasta()).toDays();
        int dias = (int) Duration.between(rango.desde(), rango.hasta()).toDays();
        List<Instant> fines = new ArrayList<>();
        for (int i = 1; i <= total; i++) fines.add(rango.desdeAnterior().plus(Duration.ofDays(i)));

        long vistasDelPeriodo = 0;
        for (int d = 0; d < dias; d++) vistasDelPeriodo += vistasDelDia(d);
        long deSeguidores = vistasDelPeriodo * 38 / 100;
        long deAnuncios = vistasDelPeriodo * 14 / 100;
        Map<String, Long> seguidores = new LinkedHashMap<>();
        seguidores.put("seguidores", deSeguidores);
        seguidores.put("otros", vistasDelPeriodo - deSeguidores);
        Map<String, Long> origen = new LinkedHashMap<>();
        origen.put("organico", vistasDelPeriodo - deAnuncios);
        origen.put("anuncios", deAnuncios);

        return new DatosPagina(SEGUIDORES_UNO,
                serie(fines, LectorFacebookFalso::vistasDelDia),
                serie(fines, d -> vistasDelDia(d) / 12 + d % 4),
                serie(fines, d -> 38 + (d * 5L) % 17 + d / 6),
                serie(fines, d -> vistasDelDia(d) * 22 / 100),
                serie(fines, d -> vistasDelDia(d) * 22 / 100 * 9_500),
                serie(fines, d -> 2 + (d * 3L) % 7),
                serie(fines, d -> (d * 5L) % 4 + (d < 14 ? 1 : 0)),
                serie(fines, d -> d % 6 == 0 ? 1 : d % 11 == 0 ? 2 : 0),
                conEspectadores ? serie(fines, LectorFacebookFalso::espectadoresDeLaSemana) : null,
                reacciones(fines),
                new Publico(Desglose.de(seguidores), Desglose.de(origen)),
                fallo == Fallo.PAISES_VACIOS ? Desglose.noDisponible(Motivo.SIN_DATO, LectorFacebookMeta.SIN_PAISES)
                        : Desglose.de(SEGUIDORES_POR_PAIS));
    }

    // ------------------------------------------------------------------ el resumen: un valor por día atrás

    /** Un día por cada fin, con el valor de los días que queda atrás ({@code 0} es el último). */
    private static Serie<Long> serie(List<Instant> fines, IntToLongFunction porDiaAtras) {
        List<Dia<Long>> serie = new ArrayList<>();
        for (int i = 0; i < fines.size(); i++) {
            serie.add(new Dia<>(fines.get(i), porDiaAtras.applyAsLong(fines.size() - 1 - i)));
        }
        return Serie.de(serie);
    }

    /** Las reacciones de cada día, del 60 % de sus interacciones; uno de cada cinco días, ninguna ({@code {}}). */
    private static Serie<Map<String, Long>> reacciones(List<Instant> fines) {
        List<Dia<Map<String, Long>>> serie = new ArrayList<>();
        for (int i = 0; i < fines.size(); i++) {
            int d = fines.size() - 1 - i;
            Map<String, Long> porTipo = d % 5 == 3 ? Map.of() : repartir(vistasDelDia(d) / 12 * 6 / 10, REACCIONES);
            serie.add(new Dia<>(fines.get(i), porTipo));
        }
        return Serie.de(serie);
    }

    /** Las visualizaciones de un día: entre unas 250 y 840, más altas cuanto más cerca de hoy. */
    private static long vistasDelDia(int diasAtras) {
        return (320 + 45L * ((diasAtras * 7) % 9)) * (160 - diasAtras) / 130;
    }

    /** Personas distintas en los 7 días que acaban ese día: menos que la suma de sus visualizaciones. */
    private static long espectadoresDeLaSemana(int diasAtras) {
        long vistas = 0;
        for (int d = diasAtras; d < diasAtras + 7; d++) vistas += vistasDelDia(d);
        return vistas * 42 / 100;
    }

    // ------------------------------------------------------------------ ayudas

    private void comprobar() {
        switch (fallo) {
            case FALTAN_PERMISOS -> throw new FalloMeta.NoDisponible(
                    "(#200) Faltan permisos de Facebook en la clave (simulado).", 200, null);
            case CLAVE_INVALIDA -> throw new FalloMeta.ClaveInvalida();
            case META_CAIDA -> throw new FalloMeta.NoDisponible("Meta no respondió (simulado).");
            default -> { }
        }
    }

    private static boolean uno(String paginaId) {
        if (PAGINA_UNO.equals(paginaId)) return true;
        if (PAGINA_DOS.equals(paginaId)) return false;
        throw new FalloMeta.NoDisponible("Esa página de Facebook no está entre las que puede leer la clave.");
    }

    /** De donde salen las cifras del objeto: en la página dos, pocas; en la uno, de sus espectadores. */
    private static long base(Ficticia f, int i) {
        return f.espectadores() != null && f.espectadores() > 0 ? f.espectadores() : 300 - 20L * i;
    }

    private static long visualizaciones(long espectadores) {
        return Math.round(espectadores * 1.6);
    }

    private static String enlace(String id) {
        return "https://www.facebook.com/PRUEBA-" + id;
    }

    /** «Clics en el enlace»: sin estadísticas, el mismo motivo que las demás; con ellas, SIN_CONFIRMAR (V3). */
    private static Cifra clicsEnlace(Cifra sinInsights) {
        return sinInsights.motivo() == Motivo.FALLO_META
                ? Cifra.noDisponible(Motivo.SIN_CONFIRMAR, LectorFacebookMeta.CLICS_ENLACE_SIN_CONFIRMAR)
                : sinInsights;
    }

    private static Desglose desglose(Cifra sinValor) {
        return Desglose.noDisponible(sinValor.motivo(), sinValor.detalle());
    }

    /** La foto, las tres del álbum, la miniatura del video, la imagen del enlace, el evento y la otra; el texto, nada. */
    private static List<Medio> medios(String postId, TipoFacebook tipo, int i) {
        String nombre = "Facebook " + (i + 1);
        if (ALBUM.equals(postId)) {
            return List.of(
                    new Medio(TipoMedio.IMAGEN, LectorInstagramFalso.imagenDePrueba(nombre + " · 1 de 3"), null),
                    new Medio(TipoMedio.IMAGEN, LectorInstagramFalso.imagenDePrueba(nombre + " · 2 de 3"), null),
                    new Medio(TipoMedio.IMAGEN, LectorInstagramFalso.imagenDePrueba(nombre + " · 3 de 3"), null));
        }
        return switch (tipo) {
            case TEXTO -> List.of();
            case VIDEO, REEL -> List.of(new Medio(TipoMedio.VIDEO, null,
                    LectorInstagramFalso.imagenDePrueba(nombre + " · video")));
            default -> List.of(new Medio(TipoMedio.IMAGEN, LectorInstagramFalso.imagenDePrueba(nombre), null));
        };
    }

    /** Reparte un total entero según los tantos por ciento; lo que sobra del redondeo va a la primera parte. */
    private static Map<String, Long> repartir(long total, Map<String, Integer> repartos) {
        Map<String, Long> partes = new LinkedHashMap<>();
        long resto = total;
        for (var r : repartos.entrySet()) {
            long parte = total * r.getValue() / 100;
            partes.put(r.getKey(), parte);
            resto -= parte;
        }
        String primera = repartos.keySet().iterator().next();
        partes.merge(primera, resto, Long::sum);
        partes.values().removeIf(v -> v == 0);
        return partes;
    }

    private static Map<String, Integer> repartos(Object... pares) {
        Map<String, Integer> mapa = new LinkedHashMap<>();
        for (int i = 0; i < pares.length; i += 2) {
            mapa.put((String) pares[i], (Integer) pares[i + 1]);
        }
        return mapa;
    }
}
