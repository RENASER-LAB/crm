package com.renaser.crm.renaser_crm.redes.infraestructura;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.RestClient;

import com.renaser.crm.renaser_crm.redes.RedesProperties;
import com.renaser.crm.renaser_crm.redes.aplicacion.FalloMeta;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.AvisoFicha;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Cifra;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Desglose;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.FichaInstagram;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.InteraccionesInstagram;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Medio;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Motivo;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Parte;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.PerfilInstagram;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.ReproduccionInstagram;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.ResumenInstagram;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.TipoMedio;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram;
import com.renaser.crm.renaser_crm.redes.aplicacion.PublicacionNoExiste;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * El lector de Instagram contra la Graph API de Meta (specs/006, research R2). Traduce
 * {@code server/meta.mjs} e {@code instagram.mjs} del tablero de partida, con las mismas métricas,
 * campos y límites. Solo hace GET: nunca publica ni cambia nada (FR-006).
 *
 * <p>La llamada HTTP, la clave en la cabecera, los reintentos y el borrado de la clave de todo mensaje
 * viven en {@link ClienteGraphMeta} desde la 008 (research R3): este lector solo traduce. La
 * refactorización no cambió ni su comportamiento ni su lista de métricas ({@code LectorInstagramMetaTest}
 * de la 006 pasa sin tocarlo). La clave de la página, que se pide para contar las conversaciones, solo
 * vive en memoria.
 *
 * <p>La ficha de una publicación ({@link #ficha}, specs/008, research R6) es una llamada al objeto y una por
 * cada {@link Grupo} de métricas, 5 a la vez: Meta rechaza la llamada entera si una sola métrica no vale
 * para ese tipo, y así un grupo que falla solo apaga sus cifras.
 */
public class LectorInstagramMeta implements LectorInstagram {

    private static final Logger log = LoggerFactory.getLogger(LectorInstagramMeta.class);

    private static final int A_LA_VEZ = 5;
    private static final int PAGINAS_DE_CONVERSACIONES = 40;

    private static final List<String> METRICAS_TOTALES = List.of("reach", "views", "accounts_engaged",
            "total_interactions", "profile_views", "profile_links_taps", "website_clicks", "likes", "comments",
            "saves", "shares", "replies", "reposts");
    private static final String METRICAS_FEED = "reach,views,saved,shares,likes,comments,total_interactions";
    private static final String METRICAS_REEL = METRICAS_FEED + ",ig_reels_avg_watch_time";
    /** Meta escribe las fechas como {@code 2026-10-01T12:00:00+0000}, sin los dos puntos del ISO. */
    private static final DateTimeFormatter FECHA_META = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssZ");

    // ------------------------------------------------------------------ la ficha (specs/008, research R6)

    /** El objeto de la publicación: la vista previa, los contadores del objeto y {@code owner} (R7). */
    static final String CAMPOS_FICHA = "id,caption,media_type,media_product_type,media_url,thumbnail_url,permalink,"
            + "timestamp,like_count,comments_count,owner,children{id,media_type,media_url,thumbnail_url}";
    /** El detalle de las vistas en Facebook cuando Meta da su «Fatal» 2207086 (sondeo V9). */
    static final String SOLO_SI_EN_FACEBOOK = "Meta solo lo da si la publicación se publicó también en Facebook.";
    /** {@code facebook_views} de lo que no se publicó también en Facebook: HTTP 400, código -1, «Fatal». */
    static final int FATAL_CODIGO = -1;
    static final int FATAL_SUBCODIGO = 2207086;
    /** «Media posted before business account conversion»: la publicación es de antes de la cuenta profesional. */
    static final int ANTERIOR_A_LA_CUENTA_PROFESIONAL = 2108006;
    /** Meta no guarda las estadísticas de las publicaciones de más de dos años. */
    static final Duration DOS_ANOS = Duration.ofDays(730);
    private static final String SIN_ESTA_CIFRA = "Meta respondió sin esta cifra.";

    /**
     * Los grupos de métricas de la ficha (research R6, con lo visto en el sondeo V9). En reels no se piden
     * el perfil ni las acciones: Meta da el error 100 «does not support … for this media product type», así
     * que salen con el motivo {@code TIPO} sin preguntar. {@code crossposted_views} no se pide nunca.
     */
    enum Grupo {
        BASE("views,reach,total_interactions,likes,comments,shares,saved", true, true),
        REPOSTS("reposts", true, true),
        PERFIL("follows,profile_visits", true, false),
        /** Con {@code breakdown=action_type}. */
        ACCIONES("profile_activity", true, false),
        REPRODUCCION("ig_reels_avg_watch_time,ig_reels_video_view_total_time", false, true),
        /** Un porcentaje, como lo da Meta (83.3 es el 83,3 %). */
        SALTADO("reels_skip_rate", false, true),
        /** En todos los tipos (decisión del dueño del 12/10). */
        EN_FACEBOOK("facebook_views", true, true),
        /** Los totales con la promoción (FR-015). Si fallan, la ficha sigue con el orgánico. */
        PROMOCION("total_views,total_likes,total_comments", true, true);

        final String metricas;
        private final boolean enFeed;
        private final boolean enReel;

        Grupo(String metricas, boolean enFeed, boolean enReel) {
            this.metricas = metricas;
            this.enFeed = enFeed;
            this.enReel = enReel;
        }

        /** Los grupos que se piden para un tipo: un video de feed, como un post (R6). */
        static Set<Grupo> de(TipoPublicacion tipo) {
            Set<Grupo> grupos = EnumSet.noneOf(Grupo.class);
            for (Grupo g : values()) {
                if (tipo == TipoPublicacion.REEL ? g.enReel : g.enFeed) grupos.add(g);
            }
            return grupos;
        }
    }

    /**
     * Lo que respondió Meta a un grupo: sus métricas por nombre, o el fallo.
     *
     * @param entradas cada entrada de {@code data}, por {@code name}
     */
    private record Lectura(Map<String, JsonNode> entradas, FalloMeta.NoDisponible fallo) {

        Number valor(String metrica) {
            JsonNode entrada = entradas.get(metrica);
            if (entrada == null) return null;
            Number valor = numeroDe(entrada.path("values").path(0).path("value"));
            return valor != null ? valor : numeroDe(entrada.path("total_value").path("value"));
        }
    }

    private final ClienteGraphMeta meta;
    private final Clock reloj;

    public LectorInstagramMeta(ClienteGraphMeta meta) {
        this(meta, Clock.systemUTC());
    }

    /** @param reloj para saber si una publicación tiene más de dos años */
    public LectorInstagramMeta(ClienteGraphMeta meta, Clock reloj) {
        this.meta = meta;
        this.reloj = reloj;
    }

    /**
     * El de la 006, que siguen usando sus pruebas: arma su propio {@link ClienteGraphMeta}.
     *
     * @param base   origen de la Graph API con su versión: {@code https://graph.facebook.com/v26.0}
     * @param espera la primera espera entre reintentos (la segunda es el doble); cero en las pruebas
     */
    public LectorInstagramMeta(RestClient cliente, String base, RedesProperties.Meta meta, ObjectMapper json,
                               Duration espera) {
        this(new ClienteGraphMeta(cliente, base, meta.token(), json, espera));
    }

    // ------------------------------------------------------------------ lecturas

    @Override
    public List<CuentaInstagram> cuentas() {
        JsonNode res = graph("me/accounts", parametros(
                "fields", "id,name,instagram_business_account{id,username,followers_count}", "limit", "100"));
        List<CuentaInstagram> cuentas = new ArrayList<>();
        for (JsonNode p : res.path("data")) {
            JsonNode ig = p.path("instagram_business_account");
            if (ig.isMissingNode() || ig.isNull()) continue;
            cuentas.add(new CuentaInstagram(texto(ig.path("id")), texto(p.path("id")), texto(p.path("name")),
                    texto(ig.path("username")), numero(ig.path("followers_count"))));
        }
        return cuentas;
    }

    /**
     * {@code debug_token}: si vale, si vence y, desde la 008 (research R5), sus permisos, de
     * {@code data.scopes}. Solo los nombres: la clave no sale de {@link ClienteGraphMeta}.
     */
    @Override
    public EstadoClave estadoClave() {
        if (!meta.tieneClave()) return EstadoClave.falta();
        try {
            JsonNode d = meta.depurarClave();
            if (!d.path("is_valid").asBoolean(false)) return new EstadoClave(Clave.INVALIDA, null, null);
            long vence = d.path("expires_at").asLong(0);
            List<String> permisos = permisos(d.path("scopes"));
            return vence > 0 ? new EstadoClave(Clave.TEMPORAL, Instant.ofEpochSecond(vence), permisos)
                    : new EstadoClave(Clave.VALIDA, null, permisos);
        } catch (FalloMeta.ClaveInvalida e) {
            return new EstadoClave(Clave.INVALIDA, null, null);
        }
    }

    /** Los nombres de {@code scopes}, en el orden de Meta; nulo si Meta no dio la lista. */
    private static List<String> permisos(JsonNode scopes) {
        if (!scopes.isArray()) return null;
        List<String> permisos = new ArrayList<>();
        for (JsonNode s : scopes) {
            String permiso = texto(s);
            if (permiso != null && !permiso.isBlank()) permisos.add(permiso);
        }
        return permisos;
    }

    @Override
    public Perfil perfil(String igId) {
        JsonNode p = graph(igId, parametros("fields", "username,name,followers_count,media_count,profile_picture_url"));
        return new Perfil(texto(p.path("username")), texto(p.path("name")), numero(p.path("followers_count")),
                numero(p.path("media_count")), texto(p.path("profile_picture_url")));
    }

    @Override
    public Totales totales(String igId, Instant desde, Instant hasta) {
        JsonNode res = graph(igId + "/insights", parametros("metric", String.join(",", METRICAS_TOTALES),
                "period", "day", "metric_type", "total_value", "since", segundos(desde), "until", segundos(hasta)));
        Map<String, Long> valores = new HashMap<>();
        for (JsonNode d : res.path("data")) {
            valores.put(texto(d.path("name")), numero(d.path("total_value").path("value")));
        }
        return new Totales(valores.get("reach"), valores.get("views"), valores.get("accounts_engaged"),
                valores.get("total_interactions"), valores.get("profile_views"), valores.get("profile_links_taps"),
                valores.get("website_clicks"), valores.get("likes"), valores.get("comments"), valores.get("saves"),
                valores.get("shares"), valores.get("replies"), valores.get("reposts"));
    }

    @Override
    public List<AlcanceFormato> alcancePorFormato(String igId, Instant desde, Instant hasta) {
        JsonNode res = graph(igId + "/insights", parametros("metric", "reach,views", "period", "day",
                "metric_type", "total_value", "breakdown", "media_product_type", "since", segundos(desde),
                "until", segundos(hasta)));
        List<AlcanceFormato> formatos = new ArrayList<>();
        for (JsonNode d : res.path("data")) {
            if (!"reach".equals(texto(d.path("name")))) continue;
            for (JsonNode r : d.path("total_value").path("breakdowns").path(0).path("results")) {
                formatos.add(new AlcanceFormato(texto(r.path("dimension_values").path(0)), r.path("value").asLong(0)));
            }
        }
        formatos.sort(Comparator.comparingLong(AlcanceFormato::valor).reversed());
        return formatos;
    }

    @Override
    public List<PuntoSerie> serieAlcance(String igId, Instant desde, Instant hasta) {
        JsonNode res = graph(igId + "/insights",
                parametros("metric", "reach", "period", "day", "since", segundos(desde), "until", segundos(hasta)));
        return serie(res.path("data").path(0).path("values"));
    }

    /** {@code follows_and_unfollows} y {@code follower_count} solo existen con 100 seguidores o más. */
    @Override
    public Optional<CrecimientoSeguidores> crecimientoSeguidores(String igId, Instant desde, Instant hasta) {
        try {
            JsonNode res = graph(igId + "/insights", parametros("metric", "follows_and_unfollows", "period", "day",
                    "metric_type", "total_value", "breakdown", "follow_type", "since", segundos(desde),
                    "until", segundos(hasta)));
            JsonNode resultados = res.path("data").path(0).path("total_value").path("breakdowns").path(0).path("results");
            if (!resultados.isArray()) return Optional.empty();
            // FOLLOWER: cuentas que empezaron a seguir; NON_FOLLOWER: las que dejaron de seguir.
            long nuevos = 0;
            long seFueron = 0;
            for (JsonNode r : resultados) {
                String tipo = texto(r.path("dimension_values").path(0));
                if ("FOLLOWER".equals(tipo)) nuevos = r.path("value").asLong(0);
                if ("NON_FOLLOWER".equals(tipo)) seFueron = r.path("value").asLong(0);
            }
            JsonNode diario = graph(igId + "/insights", parametros("metric", "follower_count", "period", "day",
                    "since", segundos(desde), "until", segundos(hasta)));
            return Optional.of(new CrecimientoSeguidores(nuevos, seFueron, nuevos - seFueron,
                    serie(diario.path("data").path(0).path("values"))));
        } catch (FalloMeta.NoDisponible e) {
            return Optional.empty();
        }
    }

    @Override
    public List<Publicacion> publicaciones(String igId) {
        JsonNode res = graph(igId + "/media", parametros("fields",
                "id,caption,media_type,media_product_type,timestamp,permalink,like_count,comments_count",
                "limit", "25"));
        List<JsonNode> lista = new ArrayList<>();
        res.path("data").forEach(lista::add);

        Semaphore turnos = new Semaphore(A_LA_VEZ);
        try (ExecutorService hilos = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Publicacion>> futuros = lista.stream().map(m -> hilos.submit(() -> {
                turnos.acquire();
                try {
                    return publicacion(m);
                } finally {
                    turnos.release();
                }
            })).toList();
            List<Publicacion> publicaciones = new ArrayList<>();
            for (Future<Publicacion> f : futuros) {
                publicaciones.add(f.get());
            }
            return publicaciones;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new FalloMeta.NoDisponible("Se interrumpió la lectura de las publicaciones.");
        } catch (ExecutionException e) {
            if (e.getCause() instanceof FalloMeta f) throw f;
            throw new FalloMeta.NoDisponible("No se pudieron leer las publicaciones.");
        }
    }

    @Override
    public Conversaciones conversaciones(String paginaId, Instant desde) {
        String clavePagina = null;
        try {
            clavePagina = meta.clavePagina(paginaId);
            long cantidad = 0;
            Map<String, String> siguiente = parametros("platform", "instagram", "fields", "updated_time", "limit", "10");
            for (int i = 0; i < PAGINAS_DE_CONVERSACIONES && siguiente != null; i++) {
                JsonNode res = graph(paginaId + "/conversations", siguiente, clavePagina);
                boolean hayAntiguas = false;
                for (JsonNode c : res.path("data")) {
                    Instant actualizada = instante(texto(c.path("updated_time")));
                    if (actualizada != null && !actualizada.isBefore(desde)) cantidad++;
                    else hayAntiguas = true;
                }
                String despues = texto(res.path("paging").path("cursors").path("after"));
                boolean hayMas = !res.path("paging").path("next").isMissingNode() && despues != null;
                if (hayAntiguas || !hayMas) {
                    siguiente = null;
                } else {
                    siguiente = new LinkedHashMap<>(siguiente);
                    siguiente.put("after", despues);
                }
            }
            return new Conversaciones(cantidad, null);
        } catch (FalloMeta e) {
            return new Conversaciones(null, meta.borrar(e.getMessage(), clavePagina));
        }
    }

    /**
     * La ficha (research R6 y R7): primero el objeto, que dice el tipo y la cuenta, y después los grupos de
     * ese tipo a la vez. {@code usuario} lo pone el servicio.
     */
    @Override
    public FichaInstagram ficha(String igId, String mediaId) {
        JsonNode m = meta.getPublicacion(mediaId, parametros("fields", CAMPOS_FICHA));
        if (!igId.equals(texto(m.path("owner").path("id")))) {
            // Sin owner tampoco se abre: la ficha solo enseña publicaciones de las cuentas del equipo.
            throw new RecursoNoEncontradoException("Esa publicación no es de esta cuenta de Instagram.");
        }
        TipoPublicacion tipo = tipo(m);
        boolean reel = tipo == TipoPublicacion.REEL;
        Instant publicadaEn = instante(texto(m.path("timestamp")));
        Map<Grupo, Lectura> l = leerGrupos(mediaId, Grupo.de(tipo));

        boolean antigua = sinEstadisticasPorAntiguedad(l.get(Grupo.BASE), publicadaEn);
        List<AvisoFicha> avisos = new ArrayList<>();
        if (antigua) avisos.add(AvisoFicha.ANTIGUA_SIN_ESTADISTICAS);

        Lectura promocion = l.get(Grupo.PROMOCION);
        if (promocion.fallo() != null) {
            log.info("redes: sin los totales con promoción de una publicación: {}", promocion.fallo().getMessage());
        }

        Long likeCount = numero(m.path("like_count"));
        Cifra meGusta = conObjeto(cifra(l, Grupo.BASE, "likes", antigua), likeCount);
        if (likeCount == null && l.get(Grupo.BASE).valor("likes") != null) avisos.add(AvisoFicha.ME_GUSTA_OCULTOS);
        Cifra comentarios = conObjeto(cifra(l, Grupo.BASE, "comments", antigua), numero(m.path("comments_count")));

        Desglose acciones = acciones(l, antigua);
        List<Medio> medios = medios(m, tipo);
        if (medios.stream().allMatch(x -> x.url() == null && x.miniatura() == null)) {
            avisos.add(AvisoFicha.IMAGEN_NO_DISPONIBLE);
        }

        return new FichaInstagram(reloj.instant(), false, null, null, mediaId, igId, null, tipo, publicadaEn,
                texto(m.path("permalink")), texto(m.path("caption")), medios,
                new ResumenInstagram(
                        conPromocion(cifra(l, Grupo.BASE, "views", antigua), promocion.valor("total_views")),
                        cifra(l, Grupo.BASE, "reach", antigua),
                        cifra(l, Grupo.BASE, "total_interactions", antigua),
                        toquesEnlaceBio(l, acciones, antigua),
                        cifra(l, Grupo.PERFIL, "follows", antigua),
                        cifra(l, Grupo.EN_FACEBOOK, "facebook_views", antigua)),
                new InteraccionesInstagram(
                        conPromocion(meGusta, promocion.valor("total_likes")),
                        conPromocion(comentarios, promocion.valor("total_comments")),
                        cifra(l, Grupo.BASE, "shares", antigua),
                        cifra(l, Grupo.BASE, "saved", antigua),
                        cifra(l, Grupo.REPOSTS, "reposts", antigua)),
                new PerfilInstagram(cifra(l, Grupo.PERFIL, "profile_visits", antigua), acciones),
                reel ? new ReproduccionInstagram(
                        cifra(l, Grupo.REPRODUCCION, "ig_reels_avg_watch_time", antigua),
                        cifra(l, Grupo.REPRODUCCION, "ig_reels_video_view_total_time", antigua),
                        cifra(l, Grupo.SALTADO, "reels_skip_rate", antigua)) : null,
                avisos);
    }

    /** Un grupo por llamada, 5 a la vez. El fallo de un grupo se queda en su lectura; la clave que no sirve, no. */
    private Map<Grupo, Lectura> leerGrupos(String mediaId, Set<Grupo> grupos) {
        Semaphore turnos = new Semaphore(A_LA_VEZ);
        Map<Grupo, Lectura> lecturas = new EnumMap<>(Grupo.class);
        try (ExecutorService hilos = Executors.newVirtualThreadPerTaskExecutor()) {
            Map<Grupo, Future<Lectura>> futuros = new EnumMap<>(Grupo.class);
            for (Grupo g : grupos) {
                futuros.put(g, hilos.submit(() -> {
                    turnos.acquire();
                    try {
                        return leerGrupo(mediaId, g);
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
            if (e.getCause() instanceof RuntimeException r) throw r;
            throw new FalloMeta.NoDisponible("No se pudo leer la publicación.");
        }
        return lecturas;
    }

    private Lectura leerGrupo(String mediaId, Grupo grupo) {
        Map<String, String> parametros = parametros("metric", grupo.metricas);
        if (grupo == Grupo.ACCIONES) parametros.put("breakdown", "action_type");
        try {
            JsonNode res = graph(mediaId + "/insights", parametros);
            Map<String, JsonNode> entradas = new HashMap<>();
            for (JsonNode d : res.path("data")) {
                entradas.put(texto(d.path("name")), d);
            }
            return new Lectura(entradas, null);
        } catch (FalloMeta.NoDisponible e) {
            return new Lectura(Map.of(), e);
        }
    }

    /**
     * Una cifra de un grupo, o su motivo: {@code TIPO} si el grupo no se pidió para este tipo,
     * {@code ANTIGUEDAD} si la publicación ya no tiene estadísticas, {@code SIN_DATO} con el «Fatal» de las
     * vistas en Facebook, y {@code FALLO_META} con el mensaje de Meta (ya sin la clave) en cualquier otro
     * fallo, o si Meta respondió sin esa métrica.
     */
    private static Cifra cifra(Map<Grupo, Lectura> lecturas, Grupo grupo, String metrica, boolean antigua) {
        Lectura l = lecturas.get(grupo);
        if (l == null) return Cifra.noDisponible(Motivo.TIPO);
        if (antigua) return Cifra.noDisponible(Motivo.ANTIGUEDAD);
        if (l.fallo() != null) {
            if (grupo == Grupo.EN_FACEBOOK && l.fallo().es(FATAL_CODIGO, FATAL_SUBCODIGO)) {
                return Cifra.noDisponible(Motivo.SIN_DATO, SOLO_SI_EN_FACEBOOK);
            }
            return Cifra.noDisponible(Motivo.FALLO_META, l.fallo().getMessage());
        }
        return Cifra.deOSino(l.valor(metrica), Motivo.FALLO_META, SIN_ESTA_CIFRA);
    }

    /** Si las estadísticas no dieron la cifra, la del objeto ({@code like_count}, {@code comments_count}). */
    private static Cifra conObjeto(Cifra deEstadisticas, Long delObjeto) {
        return deEstadisticas.valor() == null && delObjeto != null ? Cifra.de(delObjeto) : deEstadisticas;
    }

    /** El orgánico y, si Meta da el total con la promoción y es distinto, los dos (FR-015). */
    private static Cifra conPromocion(Cifra organica, Number total) {
        return organica.valor() != null && total != null ? Cifra.organicoYPromocion(organica.valor(), total) : organica;
    }

    /**
     * Si el grupo base falló porque Meta ya no guarda las estadísticas: la publicación es de antes de la
     * cuenta profesional (subcódigo 2108006, o su mensaje), o tiene más de dos años. <b>No se vio en el
     * sondeo</b> (sus seis publicaciones eran recientes): sigue la documentación de Meta.
     */
    private boolean sinEstadisticasPorAntiguedad(Lectura base, Instant publicadaEn) {
        FalloMeta.NoDisponible fallo = base.fallo();
        if (fallo == null) return false;
        if (Integer.valueOf(ANTERIOR_A_LA_CUENTA_PROFESIONAL).equals(fallo.subcodigoMeta())) return true;
        String mensaje = fallo.getMessage() == null ? "" : fallo.getMessage().toLowerCase(Locale.ROOT);
        if (mensaje.contains("before business account")) return true;
        return fallo.codigoMeta() != null && publicadaEn != null
                && publicadaEn.isBefore(reloj.instant().minus(DOS_ANOS));
    }

    /**
     * Las acciones en el perfil por tipo, con la clave en minúsculas ({@code bio_link_clicked}, {@code call},
     * {@code email}, {@code direction}, {@code text}, {@code other}). Meta las da en
     * {@code total_value.breakdowns[0].results}; si respondió sin partes, el desglose va vacío y sin motivo.
     */
    private static Desglose acciones(Map<Grupo, Lectura> lecturas, boolean antigua) {
        Lectura l = lecturas.get(Grupo.ACCIONES);
        if (l == null) return Desglose.noDisponible(Motivo.TIPO, null);
        if (antigua) return Desglose.noDisponible(Motivo.ANTIGUEDAD, null);
        if (l.fallo() != null) return Desglose.noDisponible(Motivo.FALLO_META, l.fallo().getMessage());
        JsonNode entrada = l.entradas().get("profile_activity");
        if (entrada == null) return Desglose.noDisponible(Motivo.FALLO_META, SIN_ESTA_CIFRA);
        List<Parte> partes = new ArrayList<>();
        for (JsonNode r : entrada.path("total_value").path("breakdowns").path(0).path("results")) {
            String clave = texto(r.path("dimension_values").path(0));
            Number valor = numeroDe(r.path("value"));
            if (clave != null && valor != null) partes.add(new Parte(clave.toLowerCase(Locale.ROOT), valor));
        }
        return Desglose.de(partes);
    }

    /**
     * Los toques en el enlace de la bio: la parte {@code bio_link_clicked} de las acciones. Si Meta dio las
     * acciones sin esa parte, solo es 0 si Meta dice que no hubo ninguna acción; si no, {@code SIN_DATO}.
     */
    private static Cifra toquesEnlaceBio(Map<Grupo, Lectura> lecturas, Desglose acciones, boolean antigua) {
        if (acciones.motivo() != null) return new Cifra(null, null, acciones.motivo(), acciones.detalle());
        for (Parte p : acciones.partes()) {
            if ("bio_link_clicked".equals(p.clave())) return Cifra.de(p.valor());
        }
        Number total = lecturas.get(Grupo.ACCIONES).valor("profile_activity");
        return total != null && total.doubleValue() == 0 ? Cifra.de(0)
                : Cifra.noDisponible(Motivo.SIN_DATO, "Meta no dio los toques en el enlace de la bio por separado.");
    }

    /** Uno, o los del carrusel en orden. Sin {@code media_url} (derechos de autor), la URL va nula. */
    private static List<Medio> medios(JsonNode m, TipoPublicacion tipo) {
        List<Medio> medios = new ArrayList<>();
        if (tipo == TipoPublicacion.CARRUSEL) {
            for (JsonNode hijo : m.path("children").path("data")) medios.add(medio(hijo));
        } else {
            medios.add(medio(m));
        }
        return medios;
    }

    private static Medio medio(JsonNode n) {
        return "VIDEO".equals(texto(n.path("media_type")))
                ? new Medio(TipoMedio.VIDEO, texto(n.path("media_url")), texto(n.path("thumbnail_url")))
                : new Medio(TipoMedio.IMAGEN, texto(n.path("media_url")), null);
    }

    // ------------------------------------------------------------------ una publicación

    private static TipoPublicacion tipo(JsonNode m) {
        String tipoMedio = texto(m.path("media_type"));
        return "REELS".equals(texto(m.path("media_product_type"))) ? TipoPublicacion.REEL
                : "CAROUSEL_ALBUM".equals(tipoMedio) ? TipoPublicacion.CARRUSEL
                : "VIDEO".equals(tipoMedio) ? TipoPublicacion.VIDEO : TipoPublicacion.POST;
    }

    private Publicacion publicacion(JsonNode m) {
        String id = texto(m.path("id"));
        boolean reel = "REELS".equals(texto(m.path("media_product_type")));
        Map<String, JsonNode> ins = new HashMap<>();
        try {
            JsonNode r = graph(id + "/insights", parametros("metric", reel ? METRICAS_REEL : METRICAS_FEED));
            for (JsonNode d : r.path("data")) {
                ins.put(texto(d.path("name")), d.path("values").path(0).path("value"));
            }
        } catch (FalloMeta.NoDisponible e) {
            // Publicaciones antiguas o sin estadísticas: se muestran sin métricas, como en el tablero.
        }
        TipoPublicacion tipo = tipo(m);
        String caption = texto(m.path("caption"));
        String primeraLinea = caption == null ? "" : caption.split("\n", 2)[0];
        Long reproduccion = numero(ins.get("ig_reels_avg_watch_time"));
        return new Publicacion(id, primeraLinea.substring(0, Math.min(120, primeraLinea.length())), tipo,
                instante(texto(m.path("timestamp"))), texto(m.path("permalink")),
                numero(ins.get("reach")), numero(ins.get("views")), numero(ins.get("saved")),
                numero(ins.get("shares")),
                primero(numero(ins.get("likes")), numero(m.path("like_count"))),
                primero(numero(ins.get("comments")), numero(m.path("comments_count"))),
                numero(ins.get("total_interactions")),
                reproduccion == null ? null : Math.round(reproduccion / 100.0) / 10.0);
    }

    // ------------------------------------------------------------------ la llamada

    private JsonNode graph(String ruta, Map<String, String> parametros) {
        return meta.get(ruta, parametros);
    }

    private JsonNode graph(String ruta, Map<String, String> parametros, String clavePagina) {
        return meta.get(ruta, parametros, clavePagina);
    }

    // ------------------------------------------------------------------ ayudas

    private static Map<String, String> parametros(String... pares) {
        return ClienteGraphMeta.parametros(pares);
    }

    private static String segundos(Instant instante) {
        return Long.toString(instante.getEpochSecond());
    }

    private static List<PuntoSerie> serie(JsonNode valores) {
        List<PuntoSerie> serie = new ArrayList<>();
        for (JsonNode v : valores) {
            String fin = texto(v.path("end_time"));
            if (fin == null || fin.length() < 10) continue;
            serie.add(new PuntoSerie(LocalDate.parse(fin.substring(0, 10)), v.path("value").asLong(0)));
        }
        return serie;
    }

    private static String texto(JsonNode n) {
        return n == null || n.isMissingNode() || n.isNull() ? null : n.asString();
    }

    /** Nulo si Meta no dio el número: nunca un cero inventado (FR-012). */
    private static Long numero(JsonNode n) {
        return n == null || !n.isNumber() ? null : n.asLong();
    }

    /** Un entero como {@code Long} y un decimal como {@code Double} ({@code reels_skip_rate}); nulo si no es número. */
    private static Number numeroDe(JsonNode n) {
        if (n == null || !n.isNumber()) return null;
        return n.isIntegralNumber() ? (Number) n.asLong() : n.asDouble();
    }

    private static Long primero(Long a, Long b) {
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
