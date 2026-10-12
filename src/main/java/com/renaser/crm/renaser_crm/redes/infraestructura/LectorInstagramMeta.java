package com.renaser.crm.renaser_crm.redes.infraestructura;

import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import com.renaser.crm.renaser_crm.redes.RedesProperties;
import com.renaser.crm.renaser_crm.redes.aplicacion.FalloMeta;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * El lector de Instagram contra la Graph API de Meta (specs/006, research R2). Traduce
 * {@code server/meta.mjs} e {@code instagram.mjs} del tablero de partida, con las mismas métricas,
 * campos y límites. Solo hace GET: nunca publica ni cambia nada (FR-006).
 *
 * <p>La clave:
 * <ul>
 *   <li>va en la cabecera {@code Authorization: Bearer}, no en la URL como en {@code meta.mjs}. La única
 *       excepción es {@code debug_token}, donde Meta exige la clave a inspeccionar en {@code input_token}:
 *       viaja cifrada por HTTPS y este lector nunca registra una URL;</li>
 *   <li>se borra ({@link #borrar}) de todo mensaje de Meta o de red antes de crear una excepción o
 *       escribir un registro, igual que {@code scrub} de {@code meta.mjs}. También la de la página, que
 *       se pide para contar las conversaciones y solo vive en memoria.</li>
 * </ul>
 *
 * <p>Con los códigos de límite de uso de Meta (4, 17, 32, 613) reintenta dos veces, esperando 2 s y
 * 4 s. El 190 es {@link FalloMeta.ClaveInvalida}.
 */
public class LectorInstagramMeta implements LectorInstagram {

    private static final Logger log = LoggerFactory.getLogger(LectorInstagramMeta.class);

    private static final Set<Integer> LIMITE_DE_USO = Set.of(4, 17, 32, 613);
    private static final int REINTENTOS = 2;
    private static final int A_LA_VEZ = 5;
    private static final int PAGINAS_DE_CONVERSACIONES = 40;

    private static final List<String> METRICAS_TOTALES = List.of("reach", "views", "accounts_engaged",
            "total_interactions", "profile_views", "profile_links_taps", "website_clicks", "likes", "comments",
            "saves", "shares", "replies", "reposts");
    private static final String METRICAS_FEED = "reach,views,saved,shares,likes,comments,total_interactions";
    private static final String METRICAS_REEL = METRICAS_FEED + ",ig_reels_avg_watch_time";
    /** Meta escribe las fechas como {@code 2026-10-01T12:00:00+0000}, sin los dos puntos del ISO. */
    private static final DateTimeFormatter FECHA_META = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssZ");

    private final RestClient cliente;
    private final String base;
    private final String clave;
    private final ObjectMapper json;
    private final Duration espera;

    /**
     * @param base   origen de la Graph API con su versión: {@code https://graph.facebook.com/v26.0}
     * @param espera la primera espera entre reintentos (la segunda es el doble); cero en las pruebas
     */
    public LectorInstagramMeta(RestClient cliente, String base, RedesProperties.Meta meta, ObjectMapper json,
                               Duration espera) {
        this.cliente = cliente;
        this.base = base.replaceAll("/+$", "");
        this.clave = meta.token();
        this.json = json;
        this.espera = espera;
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

    @Override
    public EstadoClave estadoClave() {
        if (clave.isEmpty()) return EstadoClave.falta();
        try {
            JsonNode d = graph("debug_token", parametros("input_token", clave)).path("data");
            if (!d.path("is_valid").asBoolean(false)) return new EstadoClave(Clave.INVALIDA, null);
            long vence = d.path("expires_at").asLong(0);
            return vence > 0 ? new EstadoClave(Clave.TEMPORAL, Instant.ofEpochSecond(vence))
                    : new EstadoClave(Clave.VALIDA, null);
        } catch (FalloMeta.ClaveInvalida e) {
            return new EstadoClave(Clave.INVALIDA, null);
        }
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
            clavePagina = texto(graph(paginaId, parametros("fields", "access_token")).path("access_token"));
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
            return new Conversaciones(null, borrar(e.getMessage(), clavePagina));
        }
    }

    // ------------------------------------------------------------------ una publicación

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
        String tipoMedio = texto(m.path("media_type"));
        TipoPublicacion tipo = reel ? TipoPublicacion.REEL
                : "CAROUSEL_ALBUM".equals(tipoMedio) ? TipoPublicacion.CARRUSEL
                : "VIDEO".equals(tipoMedio) ? TipoPublicacion.VIDEO : TipoPublicacion.POST;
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
        return graph(ruta, parametros, clave);
    }

    /** {@code graph()} de {@code meta.mjs}: un GET con la clave en la cabecera y los reintentos. */
    private JsonNode graph(String ruta, Map<String, String> parametros, String conClave) {
        if (conClave == null || conClave.isEmpty()) throw new FalloMeta.SinClave();
        UriComponentsBuilder uri = UriComponentsBuilder.fromUriString(base).path("/" + ruta);
        parametros.forEach(uri::queryParam);
        // build() antes que encode(): las llaves de «fields» (instagram_business_account{…}) no son variables.
        URI destino = uri.build().encode().toUri();

        for (int intento = 0; ; intento++) {
            String cuerpo;
            try {
                cuerpo = cliente.get().uri(destino).header(HttpHeaders.AUTHORIZATION, "Bearer " + conClave)
                        .exchange((pedido, respuesta) -> new String(respuesta.getBody().readAllBytes(),
                                StandardCharsets.UTF_8));
            } catch (RestClientException e) {
                String mensaje = "No se pudo conectar con Meta: " + borrar(e.getMessage(), conClave);
                // Un corte de conexión de Meta («Connection reset») suele pasar a la primera: se reintenta
                // como un límite de uso. Un tiempo agotado no, para no multiplicar la espera.
                if (intento < REINTENTOS && !esTiempoAgotado(e)) {
                    log.warn("redes: {} (reintento {})", mensaje, intento + 1);
                    esperar(espera.multipliedBy(intento + 1L));
                    continue;
                }
                log.warn("redes: {}", mensaje);
                throw new FalloMeta.NoDisponible(mensaje);
            }
            JsonNode res = leer(cuerpo, conClave);
            JsonNode error = res.path("error");
            if (error.isMissingNode() || error.isNull()) return res;

            int codigo = error.path("code").asInt(-1);
            if (LIMITE_DE_USO.contains(codigo) && intento < REINTENTOS) {
                esperar(espera.multipliedBy(intento + 1L));
                continue;
            }
            if (codigo == 190) {
                log.warn("redes: Meta dice que la clave venció o no es válida (190)");
                throw new FalloMeta.ClaveInvalida();
            }
            String mensaje = borrar(error.path("message").asString("Meta devolvió un error."), conClave);
            log.warn("redes: Meta respondió con el código {}: {}", codigo, mensaje);
            throw new FalloMeta.NoDisponible(mensaje);
        }
    }

    private JsonNode leer(String cuerpo, String conClave) {
        try {
            return json.readTree(cuerpo == null || cuerpo.isBlank() ? "{}" : cuerpo);
        } catch (JacksonException e) {
            // Nunca el cuerpo: podría repetir la clave.
            log.warn("redes: Meta respondió algo que no es JSON");
            throw new FalloMeta.NoDisponible("Respuesta inválida de Meta.");
        }
    }

    private static boolean esTiempoAgotado(Throwable e) {
        for (Throwable c = e; c != null; c = c.getCause()) {
            if (c instanceof SocketTimeoutException) return true;
        }
        return false;
    }

    private static void esperar(Duration tiempo) {
        if (tiempo.isZero()) return;
        try {
            Thread.sleep(tiempo);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new FalloMeta.NoDisponible("Se interrumpió la espera para reintentar con Meta.");
        }
    }

    // ------------------------------------------------------------------ ayudas

    /** Quita la clave del servidor y, si la hay, la de la página. Nunca devuelve null. */
    String borrar(String texto, String otraClave) {
        String limpio = texto == null ? "" : texto;
        if (!clave.isEmpty()) limpio = limpio.replace(clave, "***");
        if (otraClave != null && !otraClave.isEmpty()) limpio = limpio.replace(otraClave, "***");
        return limpio;
    }

    private static Map<String, String> parametros(String... pares) {
        Map<String, String> mapa = new LinkedHashMap<>();
        for (int i = 0; i < pares.length; i += 2) {
            mapa.put(pares[i], pares[i + 1]);
        }
        return mapa;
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
