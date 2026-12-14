package com.renaser.crm.renaser_crm.redes.analisis.infraestructura;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.LectorDeContenido;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Cifras;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Red;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Redondeo;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.TipoDePublicacion;
import com.renaser.crm.renaser_crm.redes.aplicacion.FalloMeta;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.TipoFacebook;
import com.renaser.crm.renaser_crm.redes.infraestructura.ClienteGraphMeta;
import com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookMeta;

import tools.jackson.databind.JsonNode;

/**
 * El lector del análisis contra la Graph API (spec 050, plan «Lectura»). Solo hace GET y siempre por
 * {@link ClienteGraphMeta}, el único cliente de Meta del módulo: la clave, los reintentos de límite de uso y el borrado de
 * la clave de todo mensaje son suyos. A diferencia de la lista de «Redes sociales», <b>pasa de página</b> hasta llegar a
 * la fecha pedida.
 *
 * <ul>
 *   <li>Instagram, por publicación: {@code reach, views, saved, shares, comments} y, en reels, el tiempo visto y, en otra
 *       llamada, la salida a 3 segundos (Meta rechaza la llamada entera si una métrica no vale para el tipo).</li>
 *   <li>Facebook, con la clave de la página (solo en una variable local): {@code post_total_media_view_unique},
 *       {@code post_media_view}, reacciones, comentarios y compartidos; sin compartidos en {@code shares}, son 0 (sondeo V8).
 *       Las compartidas de otra página no son contenido propio y no entran.</li>
 *   <li>Una publicación a la que Meta no da cifras (las antiguas con error) entra con las cifras nulas. Un límite de uso, un
 *       corte de Meta o una clave que no sirve hace fallar la cuenta entera: no se guarda a medias.</li>
 *   <li>Nunca se registra el texto de una publicación.</li>
 * </ul>
 */
public class LectorDeContenidoMeta implements LectorDeContenido {

    private static final Logger log = LoggerFactory.getLogger(LectorDeContenidoMeta.class);

    private static final int A_LA_VEZ = 5;
    /** Tope de páginas por cuenta: 12 meses a 50 por página no llegan ni a la mitad. */
    private static final int PAGINAS_MAXIMAS = 200;

    static final String CAMPOS_INSTAGRAM = "id,caption,media_type,media_product_type,timestamp,permalink,comments_count,"
            + "media_url,thumbnail_url,children{media_type,media_url,thumbnail_url}";
    static final String METRICAS_INSTAGRAM = "reach,views,saved,shares,comments";
    /** Aparte: si Meta no las da para un reel antiguo, el resto de sus cifras se conserva. */
    static final String METRICAS_REEL = "ig_reels_avg_watch_time,reels_skip_rate";
    static final String CAMPOS_FACEBOOK = "id,created_time,message,permalink_url,full_picture,status_type,parent_id,"
            + "attachments{type,media_type},shares,comments.summary(true).limit(0),reactions.summary(true).limit(0)";
    static final String METRICAS_FACEBOOK = "post_media_view,post_total_media_view_unique";

    private final ClienteGraphMeta meta;

    public LectorDeContenidoMeta(ClienteGraphMeta meta) {
        this.meta = meta;
    }

    // ------------------------------------------------------------------ las cuentas

    @Override
    public List<CuentaDeContenido> cuentas() {
        JsonNode res = meta.get("me/accounts", ClienteGraphMeta.parametros("fields",
                "id,name,tasks,followers_count,instagram_business_account{id,username,followers_count}", "limit", "100"));
        List<CuentaDeContenido> cuentas = new ArrayList<>();
        for (JsonNode p : res.path("data")) {
            JsonNode ig = p.path("instagram_business_account");
            String igId = texto(ig.path("id"));
            if (igId != null) {
                String usuario = texto(ig.path("username"));
                cuentas.add(new CuentaDeContenido(Red.INSTAGRAM, igId, usuario == null ? igId : "@" + usuario,
                        numero(ig.path("followers_count")), true));
            }
            String paginaId = texto(p.path("id"));
            if (paginaId != null) {
                String nombre = texto(p.path("name"));
                cuentas.add(new CuentaDeContenido(Red.FACEBOOK, paginaId, nombre == null ? paginaId : nombre,
                        numero(p.path("followers_count")), puedeVerEstadisticas(p.path("tasks"))));
            }
        }
        return cuentas;
    }

    /** Sin {@code tasks}, Meta no dijo nada: se intenta leer. */
    private static boolean puedeVerEstadisticas(JsonNode tasks) {
        if (!tasks.isArray()) return true;
        for (JsonNode t : tasks) {
            if ("ANALYZE".equals(texto(t))) return true;
        }
        return false;
    }

    @Override
    public List<PublicacionLeida> publicaciones(CuentaDeContenido cuenta, Instant desde) {
        return cuenta.red() == Red.INSTAGRAM ? instagram(cuenta, desde) : facebook(cuenta, desde);
    }

    // ------------------------------------------------------------------ Instagram

    private List<PublicacionLeida> instagram(CuentaDeContenido cuenta, Instant desde) {
        List<JsonNode> medios = paginas(cuenta.id() + "/media",
                ClienteGraphMeta.parametros("fields", CAMPOS_INSTAGRAM, "limit", "50"), null,
                m -> FechasDeMeta.instante(texto(m.path("timestamp"))), desde);
        return enParalelo(medios, this::publicacionDeInstagram);
    }

    private PublicacionLeida publicacionDeInstagram(JsonNode m) {
        String id = texto(m.path("id"));
        TipoDePublicacion tipo = tipoDeInstagram(m);
        boolean reel = tipo == TipoDePublicacion.REEL;
        Map<String, Number> cifras = insights(id, METRICAS_INSTAGRAM, null);
        Map<String, Number> delReel = reel ? insights(id, METRICAS_REEL, null) : Map.of();
        Number salida = delReel.get("reels_skip_rate");
        Long comentarios = primero(largo(cifras.get("comments")), numero(m.path("comments_count")));
        Number tiempo = delReel.get("ig_reels_avg_watch_time");
        return new PublicacionLeida(id, tipo, FechasDeMeta.instante(texto(m.path("timestamp"))), texto(m.path("caption")),
                texto(m.path("permalink")), imagenDeInstagram(m, tipo),
                new Cifras(largo(cifras.get("reach")), largo(cifras.get("views")), largo(cifras.get("saved")),
                        largo(cifras.get("shares")), comentarios, null,
                        tiempo == null ? null : Redondeo.dos(tiempo.doubleValue() / 1000.0),
                        salida == null ? null : Redondeo.dos(salida.doubleValue())));
    }

    static TipoDePublicacion tipoDeInstagram(JsonNode m) {
        String tipoMedio = texto(m.path("media_type"));
        return "REELS".equals(texto(m.path("media_product_type"))) ? TipoDePublicacion.REEL
                : "CAROUSEL_ALBUM".equals(tipoMedio) ? TipoDePublicacion.CARRUSEL
                : "VIDEO".equals(tipoMedio) ? TipoDePublicacion.VIDEO : TipoDePublicacion.IMAGEN;
    }

    /** El flyer, la primera imagen del carrusel o la portada del video (FR-032). Sin {@code media_url} por derechos, nula. */
    private static String imagenDeInstagram(JsonNode m, TipoDePublicacion tipo) {
        if (tipo == TipoDePublicacion.REEL || tipo == TipoDePublicacion.VIDEO) return texto(m.path("thumbnail_url"));
        if (tipo == TipoDePublicacion.CARRUSEL) {
            JsonNode primera = m.path("children").path("data").path(0);
            return "VIDEO".equals(texto(primera.path("media_type"))) ? texto(primera.path("thumbnail_url"))
                    : texto(primera.path("media_url"));
        }
        return texto(m.path("media_url"));
    }

    // ------------------------------------------------------------------ Facebook

    private List<PublicacionLeida> facebook(CuentaDeContenido cuenta, Instant desde) {
        // La clave de la página vive solo aquí, mientras dura esta lectura.
        String clavePagina = meta.clavePagina(cuenta.id());
        List<JsonNode> posts = paginas(cuenta.id() + "/posts", ClienteGraphMeta.parametros("fields", CAMPOS_FACEBOOK,
                "limit", "25", "since", Long.toString(desde.getEpochSecond())), clavePagina,
                p -> FechasDeMeta.instante(texto(p.path("created_time"))), desde);
        List<JsonNode> propias = posts.stream().filter(p -> texto(p.path("parent_id")) == null).toList();
        List<PublicacionLeida> leidas = enParalelo(propias, p -> publicacionDeFacebook(p, cuenta.conEstadisticas(), clavePagina));
        return leidas.stream().filter(p -> p != null).toList();
    }

    /** Nula si no es un video ni una foto: los textos, los enlaces y los eventos no se analizan. */
    private PublicacionLeida publicacionDeFacebook(JsonNode p, boolean conEstadisticas, String clavePagina) {
        TipoFacebook tipo = LectorFacebookMeta.tipo(texto(p.path("attachments").path("data").path(0).path("type")),
                texto(p.path("status_type")));
        TipoDePublicacion mapeado = switch (tipo) {
            case VIDEO, REEL -> TipoDePublicacion.VIDEO;
            case FOTO -> TipoDePublicacion.IMAGEN;
            default -> null;
        };
        if (mapeado == null) return null;
        String id = texto(p.path("id"));
        Map<String, Long> cifras = Map.of();
        if (conEstadisticas) {
            try {
                cifras = LectorFacebookMeta.deTodaLaVida(meta.get(id + "/insights",
                        ClienteGraphMeta.parametros("metric", METRICAS_FACEBOOK, "period", "lifetime"), clavePagina));
            } catch (FalloMeta.NoDisponible e) {
                if (e.esLimiteDeUso() || e.esPasajero()) throw e;
                log.info("redes.analisis: una publicación de Facebook sale sin sus cifras (código de Meta {})", e.codigoMeta());
            }
        }
        Long compartidos = numero(p.path("shares").path("count"));
        return new PublicacionLeida(id, mapeado, FechasDeMeta.instante(texto(p.path("created_time"))),
                texto(p.path("message")), texto(p.path("permalink_url")), texto(p.path("full_picture")),
                new Cifras(cifras.get("post_total_media_view_unique"), cifras.get("post_media_view"), null,
                        compartidos == null ? 0L : compartidos, numero(p.path("comments").path("summary").path("total_count")),
                        numero(p.path("reactions").path("summary").path("total_count")), null, null));
    }

    // ------------------------------------------------------------------ la mecánica

    /**
     * Pasa de página con {@code after} hasta que una página trae algo anterior a {@code desde} o ya no hay más. Meta da lo
     * más nuevo primero. Un fallo en cualquier página hace fallar la cuenta.
     */
    private List<JsonNode> paginas(String ruta, Map<String, String> parametros, String clavePagina,
                                   Function<JsonNode, Instant> fecha, Instant desde) {
        List<JsonNode> elegidas = new ArrayList<>();
        Map<String, String> siguiente = parametros;
        for (int i = 0; i < PAGINAS_MAXIMAS && siguiente != null; i++) {
            JsonNode res = clavePagina == null ? meta.get(ruta, siguiente) : meta.get(ruta, siguiente, clavePagina);
            boolean llegoALoAntiguo = false;
            for (JsonNode m : res.path("data")) {
                Instant f = fecha.apply(m);
                if (f == null) continue;
                if (f.isBefore(desde)) {
                    llegoALoAntiguo = true;
                    continue;
                }
                elegidas.add(m);
            }
            String despues = texto(res.path("paging").path("cursors").path("after"));
            boolean hayMas = !res.path("paging").path("next").isMissingNode() && despues != null;
            if (llegoALoAntiguo || !hayMas) return elegidas;
            siguiente = new LinkedHashMap<>(parametros);
            siguiente.put("after", despues);
        }
        return elegidas;
    }

    /** Las métricas de una publicación por su nombre. Si Meta rechaza esa publicación, sus cifras quedan nulas. */
    private Map<String, Number> insights(String id, String metricas, String clavePagina) {
        Map<String, Number> cifras = new HashMap<>();
        try {
            JsonNode res = clavePagina == null ? meta.get(id + "/insights", ClienteGraphMeta.parametros("metric", metricas))
                    : meta.get(id + "/insights", ClienteGraphMeta.parametros("metric", metricas), clavePagina);
            for (JsonNode d : res.path("data")) {
                JsonNode valor = d.path("values").path(0).path("value");
                if (valor.isNumber()) cifras.put(texto(d.path("name")), valor.isIntegralNumber() ? (Number) valor.asLong() : valor.asDouble());
            }
        } catch (FalloMeta.NoDisponible e) {
            if (e.esLimiteDeUso() || e.esPasajero()) throw e;
            log.info("redes.analisis: una publicación sale sin cifras (código de Meta {})", e.codigoMeta());
        }
        return cifras;
    }

    /**
     * De a {@value #A_LA_VEZ}. El primer fallo de Meta (límite de uso, corte o clave que no sirve) hace fallar la lectura de la
     * cuenta <b>y detiene las demás</b>: las publicaciones que faltan no llaman a Meta (FR-011).
     */
    private <T> List<T> enParalelo(List<JsonNode> elementos, Function<JsonNode, T> leer) {
        Semaphore turnos = new Semaphore(A_LA_VEZ);
        AtomicBoolean detenida = new AtomicBoolean();
        try (ExecutorService hilos = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<T>> futuros = elementos.stream().map(e -> hilos.submit(() -> {
                turnos.acquire();
                try {
                    if (detenida.get()) return null;
                    return leer.apply(e);
                } catch (FalloMeta f) {
                    detenida.set(true);
                    throw f;
                } finally {
                    turnos.release();
                }
            })).toList();
            List<T> lista = new ArrayList<>();
            for (Future<T> f : futuros) lista.add(f.get());
            return lista;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new FalloMeta.NoDisponible("Se interrumpió la lectura de las publicaciones.");
        } catch (ExecutionException e) {
            if (e.getCause() instanceof FalloMeta f) throw f;
            throw new FalloMeta.NoDisponible("No se pudieron leer las publicaciones.");
        }
    }

    private static String texto(JsonNode n) {
        return n == null || n.isMissingNode() || n.isNull() ? null : n.asString();
    }

    /** Nulo si Meta no dio el número: nunca un cero inventado (FR-012). */
    private static Long numero(JsonNode n) {
        return n == null || !n.isNumber() ? null : n.asLong();
    }

    private static Long largo(Number n) {
        return n == null ? null : n.longValue();
    }

    private static Long primero(Long a, Long b) {
        return a != null ? a : b;
    }
}
