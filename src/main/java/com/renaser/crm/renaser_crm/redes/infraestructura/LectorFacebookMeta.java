package com.renaser.crm.renaser_crm.redes.infraestructura;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.renaser.crm.renaser_crm.redes.aplicacion.FalloMeta;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.AvisoFicha;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Cifra;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Desglose;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.FichaFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.InteraccionesFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Medio;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Motivo;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Parte;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Publico;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.ReproduccionFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.ResumenFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.TipoFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.TipoMedio;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorFacebook;

import tools.jackson.databind.JsonNode;

/**
 * El lector de Facebook contra la Graph API de Meta (specs/008, research R3, R5 y R9, con lo que se vio en
 * el sondeo con la clave real, T002 y T004). Solo hace GET, por {@link ClienteGraphMeta} (FR-024).
 *
 * <p><b>Las claves</b>:
 * <ul>
 *   <li>la lista de páginas ({@code me/accounts}) va con la clave del usuario del sistema y <b>sin</b> el
 *       campo {@code access_token}: esa respuesta acaba en la copia {@code paginas} de la base (research R3);</li>
 *   <li>{@code /{pagina}/posts} y las estadísticas de cada publicación <b>solo</b> responden con la clave de
 *       la página (sondeo V6: con la del usuario del sistema, 190/2069032 o 210). Se pide con
 *       {@link ClienteGraphMeta#clavePagina} en cada lectura y vive solo en la variable local de esa lectura:
 *       no se guarda en un campo, en la copia ni en un registro, y {@link ClienteGraphMeta} la borra de todo
 *       mensaje de error.</li>
 * </ul>
 *
 * <p><b>La lista de Contenido</b> (research R9): {@code /{pagina}/posts} con {@code limit=25} y los campos del
 * objeto; y de cada publicación, {@code post_media_view}, {@code post_total_media_view_unique} y
 * {@code post_clicks} con {@code period=lifetime}, en una llamada por publicación y 5 a la vez. De cada
 * métrica se toma la entrada {@code lifetime}, nunca la {@code day} (sondeo V13). Si las estadísticas de una
 * publicación fallan, sale sin ellas, como en Instagram. La compartida de otra página no se pide (FR-023).
 *
 * <p><b>La ficha</b> ({@link #ficha}, historia 3, research R9 y lo visto en T004 y T005): con la clave de la
 * página, el objeto ({@link #CAMPOS_FICHA}) y después los {@link Grupo grupos} de métricas a la vez (5 como
 * mucho), para que un grupo que falla solo apague sus cifras ({@code FALLO_META}). La compartida y la página
 * sin ANALYZE no piden ningún grupo: sus cifras llevan {@code COMPARTIDA} o {@code PERMISO}. Las retiradas
 * ({@code post_impressions*}, {@code post_video_views_unique}…) no se piden nunca ({@code MetricasRetiradasTest}).
 *
 * <p><b>El resumen de la página</b> ({@link #datosPagina}, historia 4, research R12 y lo visto en V12 a V15): con la
 * clave de la página, sus seguidores de hoy ({@code followers_count}) y los {@link GrupoPagina grupos} a la vez
 * (5 como mucho): las series diarias en una llamada de {@code desdeAnterior} a {@code hasta} con
 * {@code period=day}, los espectadores con {@code period=week} (solo si se piden), el público del periodo y los
 * seguidores por país. Este lector no suma: separa y suma {@code ResumenesDePagina}. Las retiradas
 * ({@code page_fans*}, {@code page_impressions*}, {@code page_posts_impressions*} y las demográficas de 2024) no se
 * piden nunca.
 */
public class LectorFacebookMeta implements LectorFacebook {

    private static final Logger log = LoggerFactory.getLogger(LectorFacebookMeta.class);

    private static final int A_LA_VEZ = 5;
    private static final int LIMITE_PUBLICACIONES = 25;
    private static final int LARGO_TEXTO = 120;

    /** Las páginas, sin {@code access_token} (research R3): {@code tasks} dice si tiene ANALYZE (sondeo V11). */
    static final String CAMPOS_PAGINAS = "id,name,tasks,picture{url}";
    /** La tarea de la página que deja leer sus estadísticas. */
    static final String ANALYZE = "ANALYZE";
    /** El objeto de cada publicación de la lista: lo que lleva su fila, sin las cifras de Meta Insights. */
    static final String CAMPOS_LISTA = "id,created_time,message,permalink_url,status_type,parent_id,"
            + "attachments{type,media_type},shares,comments.summary(true).limit(0),reactions.summary(true).limit(0)";
    /** Las tres cifras de Meta Insights de cada fila, con {@code period=lifetime}. */
    static final String METRICAS_LISTA = "post_media_view,post_total_media_view_unique,post_clicks";

    /** Los adjuntos que son una foto (sondeo V7: {@code album}, {@code photo}, {@code cover_photo}, {@code profile_media}). */
    private static final Set<String> FOTOS = Set.of("photo", "album", "cover_photo", "profile_media");
    private static final Set<String> VIDEOS = Set.of("video_inline", "video");
    /** Meta escribe las fechas como {@code 2026-10-01T12:00:00+0000}, sin los dos puntos del ISO. */
    private static final DateTimeFormatter FECHA_META = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssZ");

    // ------------------------------------------------------------------ la ficha (historia 3, research R9)

    /** El objeto de la ficha: la vista previa, si es compartida y las cifras del objeto (research R9). */
    static final String CAMPOS_FICHA = "id,created_time,message,permalink_url,full_picture,status_type,parent_id,"
            + "attachments{media_type,type,target,media,subattachments},shares,comments.summary(true).limit(0),"
            + "reactions.summary(true).limit(0)";
    /** El {@code detalle} de «Clics en el enlace» mientras V3 siga abierta (decisión del dueño del 12/10). */
    static final String CLICS_ENLACE_SIN_CONFIRMAR =
            "Falta ver en una respuesta real de Meta cómo llama a los clics en el enlace.";
    /** El {@code detalle} del motivo {@code PERMISO} en una página sin la tarea ANALYZE. */
    static final String SIN_ANALYZE = "Falta la tarea «Estadísticas» (ANALYZE) de la clave en esta página.";
    /** El {@code detalle} de lo que de un reel solo da {@code video_insights} (segunda ronda de la spec). */
    static final String SIN_GESTION_DE_REELS =
            "Meta lo da con pages_manage_engagement, que no se pide: la clave es de solo lectura.";
    private static final String SIN_ESTA_CIFRA = "Meta respondió sin esta cifra.";
    /** Los tipos de {@code post_clicks_by_type} vistos en el sondeo (V3); uno nuevo se apunta en el registro. */
    static final Set<String> TIPOS_DE_CLIC_VISTOS = Set.of("other clicks", "photo view");
    /** «Peru (PE)» → «PE»: la clave del país es su código, como dice el data-model. */
    private static final Pattern PAIS = Pattern.compile(".*\\(([A-Z]{2})\\)\\s*");

    /**
     * Los grupos de métricas de la ficha (research R9), una llamada cada uno. Ninguno se pide en la compartida
     * ni en la página sin ANALYZE; los dos de video, solo en videos.
     */
    enum Grupo {
        /** Con {@code period=lifetime}: sin él, {@code post_total_media_view_unique} trae una {@code day} en 0 (V13). */
        BASE("post_media_view,post_total_media_view_unique,post_clicks,post_clicks_by_type,"
                + "post_reactions_by_type_total", null, true, false),
        /** {@code "1"} de seguidores y {@code "0"} de otras personas (V4). */
        SEGUIDORES("post_media_view", "is_from_followers", false, false),
        /** {@code "0"} orgánicas y {@code "1"} de anuncios (V4). */
        ANUNCIOS("post_media_view", "is_from_ads", false, false),
        VIDEO("post_video_avg_time_watched,post_video_views,post_video_view_time", null, true, true),
        /** El «tiempo visto» por edad y sexo y por país (FR-022), en milisegundos. */
        VIDEO_PUBLICO("post_video_view_time_by_age_bucket_and_gender,post_video_view_time_by_country_id", null, true,
                true);

        final String metricas;
        final String desglose;
        final boolean deTodaLaVida;
        final boolean soloVideo;

        Grupo(String metricas, String desglose, boolean deTodaLaVida, boolean soloVideo) {
            this.metricas = metricas;
            this.desglose = desglose;
            this.deTodaLaVida = deTodaLaVida;
            this.soloVideo = soloVideo;
        }
    }

    /**
     * Lo que respondió Meta a un grupo: cada métrica con su entrada de toda la vida, o el fallo.
     *
     * @param entradas por {@code name}, con la entrada que dice {@link #entradasDeTodaLaVida}
     */
    private record Lectura(Map<String, JsonNode> entradas, FalloMeta.NoDisponible fallo) {
    }

    private final ClienteGraphMeta meta;
    private final Clock reloj;

    public LectorFacebookMeta(ClienteGraphMeta meta) {
        this(meta, Clock.systemUTC());
    }

    /** @param reloj la hora de lectura de la ficha ({@code generadoEn}) */
    public LectorFacebookMeta(ClienteGraphMeta meta, Clock reloj) {
        this.meta = meta;
        this.reloj = reloj;
    }

    // ------------------------------------------------------------------ las páginas

    @Override
    public List<PaginaFacebook> paginas() {
        JsonNode res = meta.get("me/accounts", ClienteGraphMeta.parametros("fields", CAMPOS_PAGINAS, "limit", "100"));
        List<PaginaFacebook> paginas = new ArrayList<>();
        for (JsonNode p : res.path("data")) {
            String id = texto(p.path("id"));
            if (id == null) continue;
            paginas.add(new PaginaFacebook(id, texto(p.path("name")), texto(p.path("picture").path("data").path("url")),
                    puedeVerEstadisticas(p.path("tasks"))));
        }
        return paginas;
    }

    /** Si {@code tasks} trae ANALYZE; nulo si Meta no dio {@code tasks} (se intentará leer). */
    private static Boolean puedeVerEstadisticas(JsonNode tasks) {
        if (!tasks.isArray()) return null;
        for (JsonNode t : tasks) {
            if (ANALYZE.equals(texto(t))) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ las publicaciones

    @Override
    public List<PublicacionFacebook> publicaciones(String paginaId, boolean conEstadisticas) {
        // La clave de la página vive solo aquí, mientras dura esta lectura (research R3).
        String clavePagina = meta.clavePagina(paginaId);
        JsonNode res = meta.get(paginaId + "/posts", ClienteGraphMeta.parametros("fields", CAMPOS_LISTA,
                "limit", String.valueOf(LIMITE_PUBLICACIONES)), clavePagina);
        List<JsonNode> lista = new ArrayList<>();
        res.path("data").forEach(lista::add);

        Semaphore turnos = new Semaphore(A_LA_VEZ);
        try (ExecutorService hilos = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<PublicacionFacebook>> futuros = lista.stream().map(p -> hilos.submit(() -> {
                turnos.acquire();
                try {
                    return publicacion(p, conEstadisticas, clavePagina);
                } finally {
                    turnos.release();
                }
            })).toList();
            List<PublicacionFacebook> publicaciones = new ArrayList<>();
            for (Future<PublicacionFacebook> f : futuros) {
                publicaciones.add(f.get());
            }
            return publicaciones;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new FalloMeta.NoDisponible("Se interrumpió la lectura de las publicaciones de la página.");
        } catch (ExecutionException e) {
            if (e.getCause() instanceof FalloMeta f) throw f;
            throw new FalloMeta.NoDisponible("No se pudieron leer las publicaciones de la página.");
        }
    }

    /**
     * Una fila: el objeto y, si se pueden pedir, sus tres cifras. Si Meta no las da (una publicación sin
     * estadísticas, un permiso que falta en esa publicación), sale sin ellas; una clave que no sirve, no.
     */
    private PublicacionFacebook publicacion(JsonNode p, boolean conEstadisticas, String clavePagina) {
        String id = texto(p.path("id"));
        boolean compartida = compartida(p);
        Map<String, Long> cifras = Map.of();
        if (conEstadisticas && !compartida && id != null) {
            try {
                cifras = deTodaLaVida(meta.get(id + "/insights", ClienteGraphMeta.parametros(
                        "metric", METRICAS_LISTA, "period", "lifetime"), clavePagina));
            } catch (FalloMeta.NoDisponible e) {
                // El mensaje ya viene sin claves: lo borró ClienteGraphMeta.
                log.info("redes: una publicación de Facebook sale sin sus cifras: {}", e.getMessage());
            }
        }
        return new PublicacionFacebook(id, tipo(p), instante(texto(p.path("created_time"))),
                texto(p.path("permalink_url")), primeraLinea(texto(p.path("message"))), compartida,
                cifras.get("post_media_view"), cifras.get("post_total_media_view_unique"),
                numero(p.path("reactions").path("summary").path("total_count")),
                numero(p.path("comments").path("summary").path("total_count")),
                compartidos(p),
                cifras.get("post_clicks"));
    }

    /**
     * Las métricas de {@code data} por su nombre, con su entrada {@code lifetime} (sondeo V13): sin
     * {@code period=lifetime}, {@code post_total_media_view_unique} trae además una {@code day} que vale 0.
     * Una entrada {@code day} no se toma nunca; si Meta da una sola entrada de otro periodo, esa.
     */
    public static Map<String, Long> deTodaLaVida(JsonNode res) {
        Map<String, Long> cifras = new HashMap<>();
        entradasDeTodaLaVida(res).forEach((nombre, entrada) -> {
            Long valor = numero(entrada.path("values").path(0).path("value"));
            if (valor != null) cifras.put(nombre, valor);
        });
        return cifras;
    }

    /**
     * La entrada de cada métrica de {@code data}, por su nombre: la {@code lifetime} si la hay; si no, la única
     * que no sea {@code day}. Una {@code day} no se toma nunca (sondeo V13).
     */
    static Map<String, JsonNode> entradasDeTodaLaVida(JsonNode res) {
        Map<String, JsonNode> entradas = new HashMap<>();
        Map<String, Boolean> esLifetime = new HashMap<>();
        for (JsonNode d : res.path("data")) {
            String nombre = texto(d.path("name"));
            String periodo = texto(d.path("period"));
            if (nombre == null || "day".equals(periodo)) continue;
            boolean lifetime = "lifetime".equals(periodo);
            if (!entradas.containsKey(nombre) || lifetime && !esLifetime.get(nombre)) {
                entradas.put(nombre, d);
                esLifetime.put(nombre, lifetime);
            }
        }
        return entradas;
    }

    // ------------------------------------------------------------------ la ficha

    /**
     * La ficha (research R9): la clave de la página, el objeto (el 100/33 es {@code PublicacionNoExiste}) y,
     * si se pueden pedir, los grupos de su tipo a la vez. {@code paginaNombre} lo pone el servicio.
     */
    @Override
    public FichaFacebook ficha(String paginaId, String postId, boolean conEstadisticas) {
        // La clave de la página vive solo aquí, mientras dura esta lectura (research R3).
        String clavePagina = meta.clavePagina(paginaId);
        JsonNode p = meta.getPublicacion(postId, ClienteGraphMeta.parametros("fields", CAMPOS_FICHA), clavePagina);

        TipoFacebook tipo = tipo(p);
        boolean video = tipo == TipoFacebook.VIDEO || tipo == TipoFacebook.REEL;
        boolean compartida = compartida(p);
        List<AvisoFicha> avisos = new ArrayList<>();

        // Por qué no hay cifras de Meta Insights, si no las hay: la compartida (FR-023) o la página sin ANALYZE.
        Cifra sinInsights = null;
        if (compartida) {
            sinInsights = Cifra.noDisponible(Motivo.COMPARTIDA);
            avisos.add(AvisoFicha.COMPARTIDA);
        } else if (!conEstadisticas) {
            sinInsights = Cifra.noDisponible(Motivo.PERMISO, SIN_ANALYZE);
            avisos.add(AvisoFicha.SIN_PERMISO_ESTADISTICAS);
        }
        Map<Grupo, Lectura> l = sinInsights != null ? Map.of() : leerGrupos(postId, video, clavePagina);
        if (l.containsKey(Grupo.BASE)) apuntarTiposDeClic(l.get(Grupo.BASE));

        List<Medio> medios = medios(p, tipo);
        boolean conImagen = tipo == TipoFacebook.FOTO || video;
        if (conImagen && medios.stream().allMatch(m -> m.url() == null && m.miniatura() == null)) {
            avisos.add(AvisoFicha.IMAGEN_NO_DISPONIBLE);
        }

        Desglose reacciones = sinInsights != null ? desglose(sinInsights)
                : desglose(l.get(Grupo.BASE), "post_reactions_by_type_total", null);
        Long totalReacciones = numero(p.path("reactions").path("summary").path("total_count"));
        if (totalReacciones == null && reacciones.motivo() == null) totalReacciones = suma(reacciones);
        Long comentarios = numero(p.path("comments").path("summary").path("total_count"));
        long compartidos = compartidos(p);

        Cifra rojo = Cifra.noDisponible(Motivo.RED);
        return new FichaFacebook(reloj.instant(), false, null, null, postId, paginaId, null, tipo,
                instante(texto(p.path("created_time"))), texto(p.path("permalink_url")), texto(p.path("message")),
                medios, compartida,
                new ResumenFacebook(
                        cifra(l, Grupo.BASE, "post_media_view", sinInsights),
                        cifra(l, Grupo.BASE, "post_total_media_view_unique", sinInsights),
                        compartida ? sinInsights : interacciones(totalReacciones, comentarios, compartidos),
                        sinInsights != null ? sinInsights
                                : Cifra.noDisponible(Motivo.SIN_CONFIRMAR, CLICS_ENLACE_SIN_CONFIRMAR),
                        cifra(l, Grupo.BASE, "post_clicks", sinInsights)),
                new Publico(
                        sinInsights != null ? desglose(sinInsights) : publico(l.get(Grupo.SEGUIDORES), "seguidores", "otros"),
                        sinInsights != null ? desglose(sinInsights)
                                : anunciosEnCero(publico(l.get(Grupo.ANUNCIOS), "anuncios", "organico"))),
                new InteraccionesFacebook(reacciones,
                        compartida ? sinInsights
                                : Cifra.deOSino(comentarios, Motivo.FALLO_META, "Meta no dio el total de comentarios."),
                        compartida ? sinInsights : Cifra.de(compartidos),
                        rojo, rojo),
                video ? new ReproduccionFacebook(
                        cifra(l, Grupo.VIDEO, "post_video_avg_time_watched", sinInsights),
                        cifra(l, Grupo.VIDEO, "post_video_views", sinInsights),
                        cifra(l, Grupo.VIDEO, "post_video_view_time", sinInsights),
                        sinInsights != null ? desglose(sinInsights)
                                : tiempoVisto(l.get(Grupo.VIDEO_PUBLICO), "post_video_view_time_by_age_bucket_and_gender", false),
                        sinInsights != null ? desglose(sinInsights)
                                : tiempoVisto(l.get(Grupo.VIDEO_PUBLICO), "post_video_view_time_by_country_id", true))
                        : null,
                avisos);
    }

    /** Los grupos de la ficha, uno por llamada y 5 a la vez. El fallo de un grupo se queda en su lectura. */
    private Map<Grupo, Lectura> leerGrupos(String postId, boolean video, String clavePagina) {
        Semaphore turnos = new Semaphore(A_LA_VEZ);
        Map<Grupo, Lectura> lecturas = new EnumMap<>(Grupo.class);
        try (ExecutorService hilos = Executors.newVirtualThreadPerTaskExecutor()) {
            Map<Grupo, Future<Lectura>> futuros = new EnumMap<>(Grupo.class);
            for (Grupo g : Grupo.values()) {
                if (g.soloVideo && !video) continue;
                futuros.put(g, hilos.submit(() -> {
                    turnos.acquire();
                    try {
                        return leerGrupo(postId, g, clavePagina);
                    } finally {
                        turnos.release();
                    }
                }));
            }
            for (var f : futuros.entrySet()) {
                lecturas.put(f.getKey(), f.getValue().get());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new FalloMeta.NoDisponible("Se interrumpió la lectura de la publicación.");
        } catch (ExecutionException e) {
            // Una clave que no sirve (190) tumba la ficha entera.
            if (e.getCause() instanceof RuntimeException r) throw r;
            throw new FalloMeta.NoDisponible("No se pudo leer la publicación.");
        }
        return lecturas;
    }

    private Lectura leerGrupo(String postId, Grupo grupo, String clavePagina) {
        Map<String, String> parametros = ClienteGraphMeta.parametros("metric", grupo.metricas);
        if (grupo.deTodaLaVida) parametros.put("period", "lifetime");
        if (grupo.desglose != null) parametros.put("breakdown", grupo.desglose);
        try {
            return new Lectura(entradasDeTodaLaVida(meta.get(postId + "/insights", parametros, clavePagina)), null);
        } catch (FalloMeta.NoDisponible e) {
            // El mensaje ya viene sin claves: lo borró ClienteGraphMeta.
            log.info("redes: un grupo de la ficha de Facebook ({}) falló: {}", grupo, e.getMessage());
            return new Lectura(Map.of(), e);
        }
    }

    /**
     * Una cifra de un grupo: el motivo común si no se pidieron ({@code COMPARTIDA}, {@code PERMISO}),
     * {@code FALLO_META} con el mensaje de Meta si el grupo falló o si respondió sin esa métrica.
     */
    private static Cifra cifra(Map<Grupo, Lectura> lecturas, Grupo grupo, String metrica, Cifra sinInsights) {
        if (sinInsights != null) return sinInsights;
        Lectura l = lecturas.get(grupo);
        if (l.fallo() != null) return Cifra.noDisponible(Motivo.FALLO_META, l.fallo().getMessage());
        JsonNode entrada = l.entradas().get(metrica);
        return Cifra.deOSino(entrada == null ? null : valor(entrada), Motivo.FALLO_META, SIN_ESTA_CIFRA);
    }

    /**
     * Interacciones = reacciones + comentarios + compartidos (FR-021), solo si se saben las tres. Los
     * compartidos siempre se saben (ausentes son 0, V8); si falta otra, el detalle dice cuál.
     */
    private static Cifra interacciones(Long reacciones, Long comentarios, long compartidos) {
        if (reacciones != null && comentarios != null) return Cifra.de(reacciones + comentarios + compartidos);
        String falta = reacciones == null && comentarios == null ? "las reacciones y los comentarios"
                : reacciones == null ? "las reacciones" : "los comentarios";
        return Cifra.noDisponible(Motivo.FALLO_META, "Es una suma y Meta no dio " + falta + ".");
    }

    /**
     * Un desglose que Meta da como mapa (reacciones por tipo). {@code {}} quiere decir que no hubo ninguna:
     * partes vacías y sin motivo, nunca «no disponible» (V12).
     */
    private static Desglose desglose(Lectura l, String metrica, Map<String, String> nombres) {
        if (l.fallo() != null) return Desglose.noDisponible(Motivo.FALLO_META, l.fallo().getMessage());
        Map<String, Number> mapa = mapa(l.entradas().get(metrica));
        if (mapa == null) return Desglose.noDisponible(Motivo.FALLO_META, SIN_ESTA_CIFRA);
        if (nombres == null) return Desglose.de(mapa);
        // Solo las claves que se conocen, con su nombre; una parte que Meta no da no se rellena con 0.
        Map<String, Number> partes = new LinkedHashMap<>();
        nombres.forEach((deMeta, nombre) -> {
            if (mapa.containsKey(deMeta)) partes.put(nombre, mapa.get(deMeta));
        });
        return Desglose.de(partes);
    }

    /**
     * El público (V4): {@code "1"} es la primera parte ({@code seguidores}, {@code anuncios}) y {@code "0"} la otra.
     * Los anuncios que faltan junto a la parte orgánica los pone a 0 {@link #anunciosEnCero}.
     */
    private static Desglose publico(Lectura l, String siUno, String siCero) {
        Map<String, String> nombres = new LinkedHashMap<>();
        nombres.put("1", siUno);
        nombres.put("0", siCero);
        return desglose(l, "post_media_view", nombres);
    }

    /**
     * El «tiempo visto» por edad y sexo ({@code F.25-34}) o por país (FR-022), en milisegundos. Vacío es que
     * Meta no lo da por tener menos de 100 personas: {@code MINIMO_PERSONAS}. El país va por su código.
     */
    private static Desglose tiempoVisto(Lectura l, String metrica, boolean porPais) {
        Desglose d = desglose(l, metrica, null);
        if (d.motivo() != null) return d;
        if (d.partes().isEmpty()) return Desglose.noDisponible(Motivo.MINIMO_PERSONAS, null);
        if (!porPais) return d;
        Map<String, Number> paises = new LinkedHashMap<>();
        for (Parte parte : d.partes()) {
            Matcher m = PAIS.matcher(parte.clave());
            paises.merge(m.matches() ? m.group(1) : parte.clave(), parte.valor(),
                    (a, b) -> a.longValue() + b.longValue());
        }
        return Desglose.de(paises);
    }

    /**
     * Con la parte orgánica ({@code "0"}) y sin la de anuncios ({@code "1"}), los anuncios son 0: es lo normal en
     * una página que nunca pagó anuncios (decisión del coordinador del 13/10, como la de {@code shares} en V8). Sin
     * ninguna de las dos, o con un motivo, no se toca.
     */
    static Desglose anunciosEnCero(Desglose d) {
        if (d.motivo() != null) return d;
        boolean organico = d.partes().stream().anyMatch(p -> "organico".equals(p.clave()));
        boolean anuncios = d.partes().stream().anyMatch(p -> "anuncios".equals(p.clave()));
        if (!organico || anuncios) return d;
        List<Parte> partes = new ArrayList<>(d.partes());
        partes.add(new Parte("anuncios", 0L));
        return Desglose.de(partes);
    }

    /** Apunta en el registro un tipo de clic que el sondeo no vio: así se cierra V3 (solo los nombres). */
    private static void apuntarTiposDeClic(Lectura base) {
        if (base.fallo() != null) return;
        Map<String, Number> tipos = mapa(base.entradas().get("post_clicks_by_type"));
        if (tipos == null) return;
        List<String> nuevos = tipos.keySet().stream().filter(t -> !TIPOS_DE_CLIC_VISTOS.contains(t)).sorted().toList();
        if (!nuevos.isEmpty()) log.info("redes: Meta dio tipos de clic que el sondeo no vio (V3): {}", nuevos);
    }

    private static Desglose desglose(Cifra sinValor) {
        return Desglose.noDisponible(sinValor.motivo(), sinValor.detalle());
    }

    private static Long suma(Desglose d) {
        return d.partes().stream().mapToLong(p -> p.valor().longValue()).sum();
    }

    /** El número de una entrada: {@code values[0].value} o, si no, {@code total_value.value}. */
    private static Number valor(JsonNode entrada) {
        Number valor = numeroDe(entrada.path("values").path(0).path("value"));
        return valor != null ? valor : numeroDe(entrada.path("total_value").path("value"));
    }

    /**
     * Un desglose de una entrada, como mapa: {@code values[0].value} cuando es un objeto ({@code {"like":3}},
     * {@code {}}); una entrada de {@code values} por parte, con la parte en su propio campo (la forma real del
     * público, sondeo V4: {@code {"value":1,"is_from_followers":"1"}}); o {@code total_value.breakdowns[0].results}
     * con {@code dimension_values}. Nulo si la entrada falta o no trae ninguno.
     */
    private static Map<String, Number> mapa(JsonNode entrada) {
        if (entrada == null) return null;
        JsonNode valor = entrada.path("values").path(0).path("value");
        Map<String, Number> mapa = new LinkedHashMap<>();
        if (valor.isObject()) {
            for (var campo : valor.properties()) {
                Number n = numeroDe(campo.getValue());
                if (n != null) mapa.put(campo.getKey(), n);
            }
            return mapa;
        }
        Map<String, Number> porCampo = porCampoDeDesglose(entrada);
        if (porCampo != null) return porCampo;
        JsonNode resultados = entrada.path("total_value").path("breakdowns").path(0).path("results");
        if (!resultados.isArray()) return null;
        for (JsonNode r : resultados) {
            String clave = texto(r.path("dimension_values").path(0));
            Number n = numeroDe(r.path("value"));
            if (clave != null && n != null) mapa.put(clave, n);
        }
        return mapa;
    }

    /**
     * El desglose como Meta lo da de verdad (sondeo V4 y V13, 13/10): una entrada de {@code values} por parte, con
     * el número en {@code value} y la parte en un campo {@code is_from_*} ({@code "1"} o {@code "0"}). Por día, la
     * misma parte se repite en cada día y se suma. Nulo si ninguna entrada trae ese campo.
     */
    private static Map<String, Number> porCampoDeDesglose(JsonNode entrada) {
        Map<String, Long> suma = new LinkedHashMap<>();
        for (JsonNode v : entrada.path("values")) {
            Long n = numero(v.path("value"));
            if (n == null) continue;
            for (var campo : v.properties()) {
                if (campo.getKey().startsWith("is_from_") && campo.getValue().isTextual()) {
                    suma.merge(campo.getValue().asText(), n, Long::sum);
                }
            }
        }
        return suma.isEmpty() ? null : new LinkedHashMap<>(suma);
    }

    /**
     * La vista previa (research R9): la foto, las del álbum una a una, la miniatura del video, o la imagen del
     * enlace, el evento u otra si la hay; el texto, ninguna. Sin imagen (derechos de autor), la URL va nula.
     */
    private static List<Medio> medios(JsonNode p, TipoFacebook tipo) {
        JsonNode adjunto = p.path("attachments").path("data").path(0);
        String imagen = primero(texto(adjunto.path("media").path("image").path("src")), texto(p.path("full_picture")));
        List<Medio> medios = new ArrayList<>();
        switch (tipo) {
            case TEXTO -> { }
            case VIDEO, REEL -> medios.add(new Medio(TipoMedio.VIDEO, texto(adjunto.path("media").path("source")), imagen));
            case FOTO -> {
                if ("album".equals(texto(adjunto.path("type")))) {
                    for (JsonNode sub : adjunto.path("subattachments").path("data")) medios.add(medio(sub));
                }
                if (medios.isEmpty()) medios.add(new Medio(TipoMedio.IMAGEN, imagen, null));
            }
            default -> {
                if (imagen != null) medios.add(new Medio(TipoMedio.IMAGEN, imagen, null));
            }
        }
        return medios;
    }

    private static Medio medio(JsonNode sub) {
        String tipo = texto(sub.path("type"));
        String imagen = texto(sub.path("media").path("image").path("src"));
        return tipo != null && tipo.contains("video")
                ? new Medio(TipoMedio.VIDEO, texto(sub.path("media").path("source")), imagen)
                : new Medio(TipoMedio.IMAGEN, imagen, null);
    }

    // ------------------------------------------------------------------ el resumen de la página (historia 4, research R12)

    /** El {@code detalle} de los seguidores por país cuando Meta responde vacío (sondeo V14, decisión del 12/10). */
    static final String SIN_PAISES = "Meta respondió sin los seguidores por país de esta página.";
    private static final String SIN_DESGLOSE = "Meta respondió sin el desglose.";

    /** De qué tramo se pide cada grupo del resumen. */
    enum Tramo {
        /** De {@code desdeAnterior} a {@code hasta}: el periodo y el anterior en una sola llamada. */
        CON_ANTERIOR,
        /** De {@code desde} a {@code hasta}: solo el periodo. */
        PERIODO,
        /** Sin {@code since} ni {@code until}: el último valor que tenga Meta. */
        HOY
    }

    /**
     * Los grupos del resumen de una página (research R12), una llamada cada uno con la clave de la página y 5 a la
     * vez, como los de la ficha: un grupo que falla solo apaga sus cifras. Todas las métricas son vigentes y se
     * vieron responder en el sondeo (V12 a V14); ninguna retirada ({@code MetricasRetiradasTest}).
     */
    enum GrupoPagina {
        /** Visualizaciones, interacciones, visitas, clics en botones y las reacciones por tipo, por día. */
        DIARIAS("page_media_view,page_post_engagements,page_views_total,page_total_actions,"
                + "page_actions_post_reactions_total", "day", null, Tramo.CON_ANTERIOR),
        /** Reproducciones de 3 s y tiempo visto (en milisegundos), por día. */
        VIDEO("page_video_views,page_video_view_time", "day", null, Tramo.CON_ANTERIOR),
        /** Seguidores ganados y perdidos, por día. */
        SEGUIDORES("page_daily_follows_unique,page_daily_unfollows_unique", "day", null, Tramo.CON_ANTERIOR),
        /** Personas distintas por semana: solo se pide con 7 días (FR-029). Nunca se suman días. */
        ESPECTADORES("page_total_media_view_unique", "week", null, Tramo.CON_ANTERIOR),
        /** {@code "1"} de seguidores y {@code "0"} de otras personas (V13). */
        PUBLICO_SEGUIDORES("page_media_view", "day", "is_from_followers", Tramo.PERIODO),
        /** {@code "0"} orgánicas y {@code "1"} de anuncios (V13). */
        PUBLICO_ANUNCIOS("page_media_view", "day", "is_from_ads", Tramo.PERIODO),
        /** Vacío ({@code []}) en una página pequeña: {@code SIN_DATO} (V14). */
        PAISES("page_follows_country", "lifetime", null, Tramo.HOY);

        final String metricas;
        final String periodo;
        final String desglose;
        final Tramo tramo;

        GrupoPagina(String metricas, String periodo, String desglose, Tramo tramo) {
            this.metricas = metricas;
            this.periodo = periodo;
            this.desglose = desglose;
            this.tramo = tramo;
        }
    }

    /**
     * El resumen de la página (research R12): la clave de la página una vez, sus seguidores de hoy
     * ({@code followers_count}) y, si tiene ANALYZE, los grupos a la vez. Si <b>ningún</b> grupo responde, es
     * Meta la que falla: sube el fallo, para que el servicio enseñe la copia. Un 190 tumba el resumen.
     */
    @Override
    public DatosPagina datosPagina(String paginaId, Rango rango, boolean conEspectadores, boolean conEstadisticas) {
        // La clave de la página vive solo aquí, mientras dura esta lectura (research R3).
        String clavePagina = meta.clavePagina(paginaId);
        if (!conEstadisticas) return DatosPagina.soloSeguidores(seguidores(paginaId, clavePagina));

        Semaphore turnos = new Semaphore(A_LA_VEZ);
        Map<GrupoPagina, Lectura> l = new EnumMap<>(GrupoPagina.class);
        Long seguidores;
        try (ExecutorService hilos = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<Long> deHoy = hilos.submit(() -> conTurno(turnos, () -> seguidores(paginaId, clavePagina)));
            Map<GrupoPagina, Future<Lectura>> futuros = new EnumMap<>(GrupoPagina.class);
            for (GrupoPagina g : GrupoPagina.values()) {
                if (g == GrupoPagina.ESPECTADORES && !conEspectadores) continue;
                futuros.put(g, hilos.submit(() -> conTurno(turnos, () -> leerGrupoPagina(paginaId, g, rango,
                        clavePagina))));
            }
            for (var f : futuros.entrySet()) l.put(f.getKey(), f.getValue().get());
            seguidores = deHoy.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new FalloMeta.NoDisponible("Se interrumpió la lectura del resumen de la página.");
        } catch (ExecutionException e) {
            // Una clave que no sirve (190) tumba el resumen entero.
            if (e.getCause() instanceof RuntimeException r) throw r;
            throw new FalloMeta.NoDisponible("No se pudo leer el resumen de la página.");
        }
        if (l.values().stream().allMatch(lectura -> lectura.fallo() != null)) {
            throw l.values().iterator().next().fallo();
        }

        Lectura diarias = l.get(GrupoPagina.DIARIAS);
        Lectura video = l.get(GrupoPagina.VIDEO);
        Lectura deSeguidores = l.get(GrupoPagina.SEGUIDORES);
        return new DatosPagina(seguidores,
                serie(diarias, "page_media_view"),
                serie(diarias, "page_post_engagements"),
                serie(diarias, "page_views_total"),
                serie(video, "page_video_views"),
                serie(video, "page_video_view_time"),
                serie(diarias, "page_total_actions"),
                serie(deSeguidores, "page_daily_follows_unique"),
                serie(deSeguidores, "page_daily_unfollows_unique"),
                conEspectadores ? serie(l.get(GrupoPagina.ESPECTADORES), "page_total_media_view_unique") : null,
                reaccionesPorDia(diarias),
                new Publico(publicoPagina(l.get(GrupoPagina.PUBLICO_SEGUIDORES), "seguidores", "otros"),
                        anunciosEnCero(publicoPagina(l.get(GrupoPagina.PUBLICO_ANUNCIOS), "anuncios", "organico"))),
                paises(l.get(GrupoPagina.PAISES)));
    }

    private interface Lectora<T> {
        T leer();
    }

    private static <T> T conTurno(Semaphore turnos, Lectora<T> lectora) throws InterruptedException {
        turnos.acquire();
        try {
            return lectora.leer();
        } finally {
            turnos.release();
        }
    }

    /** {@code followers_count}, con la clave de la página; nulo si Meta no lo da (la clave que no sirve, sube). */
    private Long seguidores(String paginaId, String clavePagina) {
        try {
            return numero(meta.get(paginaId, ClienteGraphMeta.parametros("fields", "followers_count"), clavePagina)
                    .path("followers_count"));
        } catch (FalloMeta.NoDisponible e) {
            // El mensaje ya viene sin claves: lo borró ClienteGraphMeta.
            log.info("redes: la página sale sin sus seguidores de hoy: {}", e.getMessage());
            return null;
        }
    }

    private Lectura leerGrupoPagina(String paginaId, GrupoPagina grupo, Rango rango, String clavePagina) {
        Map<String, String> parametros = ClienteGraphMeta.parametros("metric", grupo.metricas, "period", grupo.periodo);
        if (grupo.desglose != null) parametros.put("breakdown", grupo.desglose);
        if (grupo.tramo != Tramo.HOY) {
            Instant desde = grupo.tramo == Tramo.CON_ANTERIOR ? rango.desdeAnterior() : rango.desde();
            parametros.put("since", Long.toString(desde.getEpochSecond()));
            parametros.put("until", Long.toString(rango.hasta().getEpochSecond()));
        }
        try {
            return new Lectura(entradasDelPeriodo(meta.get(paginaId + "/insights", parametros, clavePagina),
                    grupo.periodo), null);
        } catch (FalloMeta.NoDisponible e) {
            // El mensaje ya viene sin claves: lo borró ClienteGraphMeta.
            log.info("redes: un grupo del resumen de la página ({}) falló: {}", grupo, e.getMessage());
            return new Lectura(Map.of(), e);
        }
    }

    /** La entrada de cada métrica de {@code data} con el periodo pedido (o sin periodo), por su nombre. */
    static Map<String, JsonNode> entradasDelPeriodo(JsonNode res, String periodo) {
        Map<String, JsonNode> entradas = new HashMap<>();
        for (JsonNode d : res.path("data")) {
            String nombre = texto(d.path("name"));
            String suyo = texto(d.path("period"));
            if (nombre != null && (suyo == null || suyo.equals(periodo))) entradas.putIfAbsent(nombre, d);
        }
        return entradas;
    }

    /** Una serie diaria (o semanal): cada {@code values[]} con su {@code end_time}; un día sin número no cuenta. */
    private static Serie<Long> serie(Lectura l, String metrica) {
        if (l.fallo() != null) return Serie.noDisponible(Motivo.FALLO_META, l.fallo().getMessage());
        JsonNode entrada = l.entradas().get(metrica);
        if (entrada == null) return Serie.noDisponible(Motivo.FALLO_META, SIN_ESTA_CIFRA);
        List<Dia<Long>> dias = new ArrayList<>();
        for (JsonNode v : entrada.path("values")) {
            Instant fin = instante(texto(v.path("end_time")));
            Long valor = numero(v.path("value"));
            if (fin != null && valor != null) dias.add(new Dia<>(fin, valor));
        }
        return Serie.de(dias);
    }

    /** Las reacciones de cada día por tipo; {@code {}} es un día sin reacciones, no un fallo (V12). */
    private static Serie<Map<String, Long>> reaccionesPorDia(Lectura l) {
        if (l.fallo() != null) return Serie.noDisponible(Motivo.FALLO_META, l.fallo().getMessage());
        JsonNode entrada = l.entradas().get("page_actions_post_reactions_total");
        if (entrada == null) return Serie.noDisponible(Motivo.FALLO_META, SIN_ESTA_CIFRA);
        List<Dia<Map<String, Long>>> dias = new ArrayList<>();
        for (JsonNode v : entrada.path("values")) {
            Instant fin = instante(texto(v.path("end_time")));
            if (fin == null || !v.path("value").isObject()) continue;
            Map<String, Long> porTipo = new LinkedHashMap<>();
            for (var campo : v.path("value").properties()) {
                Long n = numero(campo.getValue());
                if (n != null) porTipo.put(campo.getKey(), n);
            }
            dias.add(new Dia<>(fin, porTipo));
        }
        return Serie.de(dias);
    }

    /**
     * El público del periodo (V13): si Meta lo da por día ({@code values[].value} como objeto), la suma de cada
     * parte; si lo da como total ({@code total_value.breakdowns}), ese. {@code "1"} es la primera parte
     * ({@code seguidores}, {@code anuncios}) y {@code "0"} la otra; la parte que no viene no se rellena, salvo los
     * anuncios junto a la parte orgánica ({@link #anunciosEnCero}).
     */
    private static Desglose publicoPagina(Lectura l, String siUno, String siCero) {
        if (l.fallo() != null) return Desglose.noDisponible(Motivo.FALLO_META, l.fallo().getMessage());
        JsonNode entrada = l.entradas().get("page_media_view");
        if (entrada == null) return Desglose.noDisponible(Motivo.FALLO_META, SIN_ESTA_CIFRA);
        Map<String, Long> suma = new LinkedHashMap<>();
        boolean porDia = false;
        for (JsonNode v : entrada.path("values")) {
            if (!v.path("value").isObject()) continue;
            porDia = true;
            for (var campo : v.path("value").properties()) {
                Long n = numero(campo.getValue());
                if (n != null) suma.merge(campo.getKey(), n, Long::sum);
            }
        }
        Map<String, ? extends Number> partes = suma;
        if (!porDia) {
            Map<String, Number> porCampo = porCampoDeDesglose(entrada);
            JsonNode resultados = entrada.path("total_value").path("breakdowns").path(0).path("results");
            if (porCampo != null) {
                partes = porCampo;
            } else if (resultados.isArray()) {
                partes = mapa(entrada);
            } else {
                return Desglose.noDisponible(Motivo.FALLO_META, SIN_DESGLOSE);
            }
        }
        Map<String, Number> nombradas = new LinkedHashMap<>();
        if (partes.containsKey("1")) nombradas.put(siUno, partes.get("1"));
        if (partes.containsKey("0")) nombradas.put(siCero, partes.get("0"));
        return Desglose.de(nombradas);
    }

    /**
     * Los seguidores por país de hoy: el último valor de Meta, por código de país. Si Meta responde vacío (sin la
     * métrica, sin valores o {@code {}}), motivo {@code SIN_DATO}: «Meta no da este dato para esta página» (V14),
     * nunca un país inventado.
     */
    private static Desglose paises(Lectura l) {
        if (l.fallo() != null) return Desglose.noDisponible(Motivo.FALLO_META, l.fallo().getMessage());
        JsonNode entrada = l.entradas().get("page_follows_country");
        JsonNode valores = entrada == null ? null : entrada.path("values");
        JsonNode ultimo = valores == null || valores.isEmpty() ? null : valores.path(valores.size() - 1).path("value");
        if (ultimo == null || !ultimo.isObject() || ultimo.isEmpty()) {
            return Desglose.noDisponible(Motivo.SIN_DATO, SIN_PAISES);
        }
        Map<String, Number> paises = new LinkedHashMap<>();
        for (var campo : ultimo.properties()) {
            Long n = numero(campo.getValue());
            if (n == null) continue;
            Matcher m = PAIS.matcher(campo.getKey());
            paises.merge(m.matches() ? m.group(1) : campo.getKey(), n, (a, b) -> a.longValue() + b.longValue());
        }
        return paises.isEmpty() ? Desglose.noDisponible(Motivo.SIN_DATO, SIN_PAISES) : Desglose.de(paises);
    }

    // ------------------------------------------------------------------ cómo se lee una publicación

    /**
     * El tipo, del primer adjunto y de {@code status_type} (research R9, «Cierre del sondeo»): un video lo es
     * por su adjunto ({@code video_inline}, {@code video}) o por {@code status_type=added_video}; las fotos,
     * el álbum, la portada y la foto de perfil son FOTO; {@code event}, EVENTO; {@code share} (no visto, el de
     * los enlaces según la documentación), ENLACE; sin adjunto, TEXTO; cualquier otro, OTRO. Nunca REEL:
     * Meta no dio ninguno como tipo propio (sondeo V7).
     */
    public static TipoFacebook tipo(String adjunto, String statusType) {
        // Set.of no admite contains(null): primero si hay adjunto.
        boolean conAdjunto = adjunto != null && !adjunto.isBlank();
        if (conAdjunto && VIDEOS.contains(adjunto) || "added_video".equals(statusType)) return TipoFacebook.VIDEO;
        if (!conAdjunto) return TipoFacebook.TEXTO;
        if (FOTOS.contains(adjunto)) return TipoFacebook.FOTO;
        return switch (adjunto) {
            case "event" -> TipoFacebook.EVENTO;
            case "share" -> TipoFacebook.ENLACE;
            default -> TipoFacebook.OTRO;
        };
    }

    private static TipoFacebook tipo(JsonNode p) {
        return tipo(texto(p.path("attachments").path("data").path(0).path("type")), texto(p.path("status_type")));
    }

    /** Compartida de otra página: trae {@code parent_id} (no visto en el sondeo, V8; se prueba con el falso). */
    private static boolean compartida(JsonNode p) {
        String padre = texto(p.path("parent_id"));
        return padre != null && !padre.isBlank();
    }

    /** {@code shares.count}; si Meta no trae {@code shares}, nadie la compartió: 0 (sondeo V8, dueño 12/10). */
    private static Long compartidos(JsonNode p) {
        Long compartidos = numero(p.path("shares").path("count"));
        return compartidos == null ? 0L : compartidos;
    }

    private static String primeraLinea(String mensaje) {
        String linea = mensaje == null ? "" : mensaje.split("\n", 2)[0];
        return linea.substring(0, Math.min(LARGO_TEXTO, linea.length()));
    }

    // ------------------------------------------------------------------ ayudas

    private static String texto(JsonNode n) {
        return n == null || n.isMissingNode() || n.isNull() ? null : n.asString();
    }

    /** Nulo si Meta no dio el número: nunca un cero inventado (FR-005). */
    private static Long numero(JsonNode n) {
        return n == null || !n.isNumber() ? null : n.asLong();
    }

    /** Como {@link #numero}, pero un decimal sigue siendo decimal. */
    private static Number numeroDe(JsonNode n) {
        if (n == null || !n.isNumber()) return null;
        return n.isIntegralNumber() ? (Number) n.asLong() : n.asDouble();
    }

    private static String primero(String a, String b) {
        return a != null ? a : b;
    }

    private static Instant instante(String fecha) {
        if (fecha == null) return null;
        try {
            return OffsetDateTime.parse(fecha, FECHA_META).toInstant();
        } catch (RuntimeException e) {
            try {
                return OffsetDateTime.parse(fecha).toInstant();
            } catch (RuntimeException otra) {
                return null;
            }
        }
    }
}
