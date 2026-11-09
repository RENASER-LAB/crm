package com.renaser.crm.renaser_crm.campanas.web;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import jakarta.servlet.http.HttpServletRequest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.renaser.crm.renaser_crm.campanas.aplicacion.Aprobacion;
import com.renaser.crm.renaser_crm.campanas.aplicacion.DominioLandings;
import com.renaser.crm.renaser_crm.campanas.aplicacion.RecorridoLanding;
import com.renaser.crm.renaser_crm.campanas.medicion.GuionMedicion;
import com.renaser.crm.renaser_crm.campanas.medicion.MedicionVariantes;
import com.renaser.crm.renaser_crm.campanas.aplicacion.Sitios;
import com.renaser.crm.renaser_crm.campanas.dominio.Variante;
import com.renaser.crm.renaser_crm.campanas.dominio.VarianteRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.Version;
import com.renaser.crm.renaser_crm.campanas.dominio.VersionRepository;
import com.renaser.crm.renaser_crm.campanas.infraestructura.AlmacenLandings;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Las landings hechas con el generador, servidas por el CRM en su propio dominio (specs/010-generador-landings).
 *
 * <ul>
 *   <li>{@code /l/<código>/} → 302 a la versión <b>aprobada</b>, con la misma query (UTM, fbclid): es el
 *       enlace que va en el anuncio y no cambia al aprobar otra versión.</li>
 *   <li>{@code /l/<código>/v<n>/…} → los archivos de esa versión. Las no aprobadas también se sirven (vista
 *       previa del equipo, con {@code ?rn_vista=1} no registra) pero con {@code noindex}.</li>
 *   <li>{@code POST /l/<código>/etapas} → una etapa del recorrido ({@link RecorridoLanding}). La landing la manda
 *       con {@code navigator.sendBeacon}, que va como {@code text/plain}: por eso el cuerpo se lee como texto. Desde
 *       la spec 025 también la manda una landing subida y publicada fuera del CRM, con las etapas del CRM.</li>
 *   <li>{@code GET /l/<código>/medicion.js?v=<n>} → el guion de medición de una landing subida (specs/025): su
 *       configuración vigente (Pixel, prefijo, etapas), cacheada como mucho 60 s. Es un {@code <script>}: sin CORS.
 *       Sin medición, o archivada, un guion vacío que no hace nada.</li>
 *   <li>{@code /l/ruta/<ruta>/…} → la versión aprobada de la landing con esa «Ruta URL» en el dominio del pedido
 *       ({@link DominioLandings}).
 *       En el subdominio de las landings, Caddy reescribe {@code /<ruta>/…} a esto: el visitante ve
 *       {@code https://<subdominio>/<ruta>/} y las páginas siguen pidiendo sus archivos en {@code /l/<código>/v<n>/}.
 *       {@code /l/ruta/} es la raíz del subdominio.</li>
 * </ul>
 *
 * <p>Una landing pegada o subida como un solo archivo (no del generador) también se sirve en esas direcciones: su
 * página final, la misma que se copia para Systeme.io ({@link Aprobacion#paginaPublica}), en {@code index.html}; no
 * tiene otros archivos.
 *
 * <p>Público y sin depender de {@code renaser.gestion-eventos}: una landing publicada no se puede caer porque se
 * apague la consola. Al estar en el mismo dominio que {@code /api/intake}, el registro no necesita CORS.
 */
@RestController
public class LandingPublicaController {

    private static final Logger log = LoggerFactory.getLogger(LandingPublicaController.class);

    private static final Pattern CODIGO = Pattern.compile("[0-9a-hjkmnp-tv-z]{8}");
    private static final long MAX_CACHE = 40L * 1024 * 1024;
    private static final String NO_EXISTE = "<!doctype html><html lang=\"es\"><head><meta charset=\"utf-8\">"
            + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>Página no encontrada</title></head>"
            + "<body style=\"font-family:system-ui;padding:40px;text-align:center\"><h1>Esta página no existe</h1>"
            + "<p>Puede que el evento ya no esté disponible.</p></body></html>";

    /** Una landing vieja o nueva puede mandar campos que este CRM no conoce: se ignoran. */
    private static final ObjectMapper JSON = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
    private static final int MAX_ETAPA = 4 * 1024;

    private final VarianteRepository variantes;
    private final VersionRepository versiones;
    private final AlmacenLandings almacen;
    private final RecorridoLanding recorrido;
    private final MedicionVariantes medicion;
    private final GuionMedicion guion;
    private final DominioLandings dominio;
    private final Aprobacion aprobacion;
    /** Los archivos más pedidos, en memoria: el almacén (S3) es lento para cada imagen. Son inmutables. */
    private final Map<String, byte[]> cache = new LinkedHashMap<>(256, 0.75f, true);
    private long enCache;
    /**
     * Las páginas pegadas ya montadas. No son inmutables (el mapeo, las fechas o el enlace de pago pueden cambiar), así
     * que duran {@link #VIGENCIA_PAGINA_NANOS}: lo cambiado se ve en un minuto como mucho. Aprobar otra versión cambia
     * la clave, así que se ve en la siguiente visita.
     */
    private final Map<String, PaginaMontada> paginas = new LinkedHashMap<>(64, 0.75f, true);
    static final long VIGENCIA_PAGINA_NANOS = 60_000_000_000L;
    private static final int MAX_PAGINAS = 200;

    private record PaginaMontada(byte[] contenido, long montadaEn) {
    }

    public LandingPublicaController(VarianteRepository variantes, VersionRepository versiones, AlmacenLandings almacen,
                                    RecorridoLanding recorrido, MedicionVariantes medicion, GuionMedicion guion,
                                    DominioLandings dominio, Aprobacion aprobacion) {
        this.variantes = variantes;
        this.versiones = versiones;
        this.almacen = almacen;
        this.recorrido = recorrido;
        this.medicion = medicion;
        this.guion = guion;
        this.dominio = dominio;
        this.aprobacion = aprobacion;
    }

    /**
     * El guion de medición con la configuración vigente (specs/025). Siempre 200 y JavaScript: una landing pegada en
     * Systeme.io no puede romperse porque se archivó o no tiene medición; en ese caso el guion no hace nada.
     */
    @GetMapping(value = "/l/{codigo}/medicion.js")
    public ResponseEntity<String> medicion(@PathVariable String codigo,
                                           @RequestParam(value = "v", required = false) String v) {
        int numero = v != null && v.matches("\\d{1,6}") ? Integer.parseInt(v) : 0;
        String js = codigo == null || !CODIGO.matcher(codigo).matches() || numero < 1 ? GuionMedicion.VACIO
                : guion.guion(medicion.paraGuion(codigo, numero));
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "javascript", StandardCharsets.UTF_8))
                .header("X-Content-Type-Options", "nosniff")
                // Lo que se cambia en el CRM se aplica en la próxima visita: como mucho un minuto en caché.
                .header(HttpHeaders.CACHE_CONTROL, "public, max-age=60")
                .body(js);
    }

    /** 204 guardada o repetida, 400 si viene mal, 404 si la landing o su versión no existen. */
    @PostMapping(value = "/l/{codigo}/etapas", consumes = {MediaType.TEXT_PLAIN_VALUE, MediaType.APPLICATION_JSON_VALUE})
    public ResponseEntity<Void> etapa(@PathVariable String codigo, @RequestBody String cuerpo) {
        if (codigo == null || !CODIGO.matcher(codigo).matches()) {
            return ResponseEntity.notFound().build();
        }
        if (cuerpo == null || cuerpo.length() > MAX_ETAPA) {
            return ResponseEntity.badRequest().build();
        }
        try {
            recorrido.registrar(codigo, JSON.readValue(cuerpo, RecorridoLanding.EtapaRecibida.class));
        } catch (JacksonException e) {
            return ResponseEntity.badRequest().build();
        } catch (RecorridoLanding.EtapaRechazadaException e) {
            return e.noExiste() ? ResponseEntity.notFound().build() : ResponseEntity.badRequest().build();
        }
        return ResponseEntity.noContent().header(HttpHeaders.CACHE_CONTROL, "no-store").build();
    }

    @GetMapping({"/l/{codigo}", "/l/{codigo}/"})
    public ResponseEntity<byte[]> aprobada(@PathVariable String codigo, HttpServletRequest pedido) {
        Optional<Variante> variante = variante(codigo);
        Integer numero = variante.map(Variante::getVersionAprobada).orElse(null);
        if (numero == null || publicable(variante.get(), numero).isEmpty()) {
            return noExiste();
        }
        String query = pedido.getQueryString();
        return ResponseEntity.status(HttpStatus.FOUND)
                .header(HttpHeaders.LOCATION, "/l/" + codigo + "/v" + numero + "/" + (query == null ? "" : "?" + query))
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .build();
    }

    @GetMapping("/l/{codigo}/{version:v\\d{1,6}}/{*resto}")
    public ResponseEntity<byte[]> archivo(@PathVariable String codigo, @PathVariable String version,
                                          @PathVariable String resto, HttpServletRequest pedido) {
        int numero = Integer.parseInt(version.substring(1));
        Optional<Variante> variante = variante(codigo);
        Optional<Version> publicable = variante.flatMap(v -> publicable(v, numero));
        if (publicable.isEmpty()) {
            return noExiste();
        }
        String base = "/l/" + codigo + "/" + version + "/";
        if (!publicable.get().esSitio()) {
            return servirPagina(variante.get(), numero, base, resto, pedido, "public, max-age=300");
        }
        // Una versión no cambia nunca: lo de /_astro/ se guarda un año; la página, unos minutos.
        return servir(variante.get(), numero, manifiesto(publicable.get()), base, resto, pedido,
                "public, max-age=300", "public, max-age=31536000, immutable");
    }

    /** La raíz de un dominio de las landings: adonde diga su raíz configurada, o «Esta página no existe». */
    @GetMapping("/l/ruta/")
    public ResponseEntity<byte[]> raizDelDominio(HttpServletRequest pedido) {
        return dominio.raiz(pedido.getServerName())
                .map(raiz -> ResponseEntity.status(HttpStatus.FOUND).header(HttpHeaders.LOCATION, raiz)
                        .header(HttpHeaders.CACHE_CONTROL, "no-store").<byte[]>build())
                .orElseGet(LandingPublicaController::noExiste);
    }

    /** La versión aprobada de la landing con esa «Ruta URL», sin redirigir: la dirección que se ve es la bonita. */
    @GetMapping("/l/ruta/{ruta}/{*resto}")
    public ResponseEntity<byte[]> porRuta(@PathVariable String ruta, @PathVariable String resto,
                                          HttpServletRequest pedido) {
        // Por un dominio de las landings, solo la que eligió ese dominio; por el del CRM, la que tenga esa ruta.
        String host = pedido.getServerName();
        boolean porDominio = dominio.esUnDominio(host);
        String suyo = DominioLandings.limpiarDominio(host);
        Optional<Variante> variante = DominioLandings.rutaValida(ruta)
                ? variantes.findAllByRutaUrl(ruta).stream()
                        .filter(v -> !v.archivada())
                        .filter(v -> !porDominio || suyo.equals(dominio.deLaLanding(v.getDominioUrl())))
                        .findFirst()
                : Optional.empty();
        Integer numero = variante.map(Variante::getVersionAprobada).orElse(null);
        Optional<Version> publicable = numero == null ? Optional.empty() : publicable(variante.get(), numero);
        if (publicable.isEmpty()) {
            return noExiste();
        }
        // En el subdominio la ruta vive en la raíz (Caddy le quitó el /l/ruta); en el dominio del CRM, con él.
        String base = (porDominio ? "/" : "/l/ruta/") + ruta + "/";
        // La misma dirección pasa a mostrar otra versión al aprobarla: aquí nada se guarda mucho tiempo.
        if (!publicable.get().esSitio()) {
            return servirPagina(variante.get(), numero, base, resto, pedido, "public, max-age=60");
        }
        return servir(variante.get(), numero, manifiesto(publicable.get()), base, resto, pedido,
                "public, max-age=60", "public, max-age=300");
    }

    /**
     * Un archivo del sitio servido bajo {@code base} (termina en «/»). {@code resto} es lo que viene después, con su
     * barra inicial; vacío o sin barra final en una página, redirige con la barra para que las rutas relativas valgan.
     */
    private ResponseEntity<byte[]> servir(Variante variante, int numero, Sitios.Manifiesto sitio, String base,
                                          String resto, HttpServletRequest pedido, String cachePagina,
                                          String cacheArchivo) {
        String ruta = resto == null ? "" : resto.startsWith("/") ? resto.substring(1) : resto;
        // Sin barra final, las rutas relativas de la página apuntarían a otro lado: /v1 → /v1/, /gracias → /gracias/.
        if (resto == null || resto.isEmpty() || (!ruta.isEmpty() && !ruta.endsWith("/") && Sitios.tipo(ruta).isEmpty())) {
            String query = pedido.getQueryString();
            return ResponseEntity.status(HttpStatus.MOVED_PERMANENTLY)
                    .header(HttpHeaders.LOCATION, base + ruta + (ruta.isEmpty() ? "" : "/")
                            + (query == null ? "" : "?" + query))
                    .build();
        }
        if (ruta.isEmpty() || ruta.endsWith("/")) {
            ruta = ruta + "index.html";
        }
        if (!Sitios.rutaValida(ruta) || Sitios.tipo(ruta).isEmpty()) {
            return noExiste();
        }
        byte[] contenido = leer(sitio.prefijo() + ruta);
        if (contenido == null) {
            return noExiste();
        }
        boolean html = ruta.endsWith(".html");
        ResponseEntity.BodyBuilder r = ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(Sitios.tipo(ruta).orElseThrow()))
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CACHE_CONTROL, html ? cachePagina : cacheArchivo);
        if (!numeroAprobado(variante, numero)) {
            r.header("X-Robots-Tag", "noindex");
        }
        return r.body(contenido);
    }

    /**
     * La página final de una landing pegada, en {@code base} o {@code base + "index.html"}. No tiene más archivos: sus
     * imágenes y estilos están en otro lado (Systeme.io, un CDN) o dentro del mismo documento.
     */
    private ResponseEntity<byte[]> servirPagina(Variante variante, int numero, String base, String resto,
                                                HttpServletRequest pedido, String cachePagina) {
        if (resto == null || resto.isEmpty()) {
            String query = pedido.getQueryString();
            return ResponseEntity.status(HttpStatus.MOVED_PERMANENTLY)
                    .header(HttpHeaders.LOCATION, base + (query == null ? "" : "?" + query))
                    .build();
        }
        if (!resto.equals("/") && !resto.equals("/index.html")) {
            return noExiste();
        }
        byte[] contenido = pagina(variante.getId(), numero, numeroAprobado(variante, numero));
        if (contenido == null) {
            return noExiste();
        }
        ResponseEntity.BodyBuilder r = ResponseEntity.ok()
                .contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8))
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CACHE_CONTROL, cachePagina);
        if (!numeroAprobado(variante, numero)) {
            r.header("X-Robots-Tag", "noindex");
        }
        return r.body(contenido);
    }

    private byte[] pagina(UUID varianteId, int numero, boolean aprobada) {
        String clave = varianteId + "/" + numero + (aprobada ? "/final" : "/vista");
        long ahora = System.nanoTime();
        synchronized (paginas) {
            PaginaMontada guardada = paginas.get(clave);
            if (guardada != null && ahora - guardada.montadaEn() < VIGENCIA_PAGINA_NANOS) {
                return guardada.contenido();
            }
        }
        byte[] contenido;
        try {
            contenido = aprobacion.paginaPublica(varianteId, numero)
                    .map(html -> html.getBytes(StandardCharsets.UTF_8)).orElse(null);
        } catch (RuntimeException e) {
            log.warn("landing.pagina_no_montada variante={} version={}", varianteId, numero, e);
            return null;
        }
        if (contenido == null) {
            return null;
        }
        synchronized (paginas) {
            paginas.put(clave, new PaginaMontada(contenido, ahora));
            var it = paginas.entrySet().iterator();
            while (paginas.size() > MAX_PAGINAS && it.hasNext()) {
                it.next();
                it.remove();
            }
        }
        return contenido;
    }

    private Optional<Variante> variante(String codigo) {
        if (codigo == null || !CODIGO.matcher(codigo).matches()) {
            return Optional.empty();
        }
        return variantes.findByCodigo(codigo).filter(v -> !v.archivada());
    }

    /** La versión, si se puede servir: un sitio del generador o una landing de un solo archivo. */
    private Optional<Version> publicable(Variante variante, int numero) {
        return versiones.findByVarianteIdAndNumero(variante.getId(), numero)
                .filter(v -> v.esSitio() || v.getClaveObjeto() != null);
    }

    private static Sitios.Manifiesto manifiesto(Version version) {
        return Sitios.Manifiesto.leer(version.getSitio());
    }

    private static boolean numeroAprobado(Variante variante, int numero) {
        return variante.getVersionAprobada() != null && variante.getVersionAprobada() == numero;
    }

    private byte[] leer(String clave) {
        synchronized (cache) {
            byte[] guardado = cache.get(clave);
            if (guardado != null) {
                return guardado;
            }
        }
        byte[] contenido;
        try {
            contenido = almacen.leer(clave);
        } catch (RuntimeException e) {
            return null;
        }
        synchronized (cache) {
            if (contenido.length < MAX_CACHE / 8 && cache.putIfAbsent(clave, contenido) == null) {
                enCache += contenido.length;
                var it = cache.entrySet().iterator();
                while (enCache > MAX_CACHE && it.hasNext()) {
                    enCache -= it.next().getValue().length;
                    it.remove();
                }
            }
        }
        return contenido;
    }

    private static ResponseEntity<byte[]> noExiste() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8))
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(NO_EXISTE.getBytes(StandardCharsets.UTF_8));
    }
}
