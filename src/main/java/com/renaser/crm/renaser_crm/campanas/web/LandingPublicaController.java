package com.renaser.crm.renaser_crm.campanas.web;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import com.renaser.crm.renaser_crm.campanas.aplicacion.Sitios;
import com.renaser.crm.renaser_crm.campanas.dominio.Variante;
import com.renaser.crm.renaser_crm.campanas.dominio.VarianteRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.Version;
import com.renaser.crm.renaser_crm.campanas.dominio.VersionRepository;
import com.renaser.crm.renaser_crm.campanas.infraestructura.AlmacenLandings;

/**
 * Las landings hechas con el generador, servidas por el CRM en su propio dominio (specs/010-generador-landings).
 *
 * <ul>
 *   <li>{@code /l/<código>/} → 302 a la versión <b>aprobada</b>, con la misma query (UTM, fbclid): es el
 *       enlace que va en el anuncio y no cambia al aprobar otra versión.</li>
 *   <li>{@code /l/<código>/v<n>/…} → los archivos de esa versión. Las no aprobadas también se sirven (vista
 *       previa del equipo, con {@code ?rn_vista=1} no registra) pero con {@code noindex}.</li>
 * </ul>
 *
 * <p>Público y sin depender de {@code renaser.gestion-eventos}: una landing publicada no se puede caer porque se
 * apague la consola. Al estar en el mismo dominio que {@code /api/intake}, el registro no necesita CORS.
 */
@RestController
public class LandingPublicaController {

    private static final Pattern CODIGO = Pattern.compile("[0-9a-hjkmnp-tv-z]{8}");
    private static final long MAX_CACHE = 40L * 1024 * 1024;
    private static final String NO_EXISTE = "<!doctype html><html lang=\"es\"><head><meta charset=\"utf-8\">"
            + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>Página no encontrada</title></head>"
            + "<body style=\"font-family:system-ui;padding:40px;text-align:center\"><h1>Esta página no existe</h1>"
            + "<p>Puede que el evento ya no esté disponible.</p></body></html>";

    private final VarianteRepository variantes;
    private final VersionRepository versiones;
    private final AlmacenLandings almacen;
    /** Los archivos más pedidos, en memoria: el almacén (S3) es lento para cada imagen. Son inmutables. */
    private final Map<String, byte[]> cache = new LinkedHashMap<>(256, 0.75f, true);
    private long enCache;

    public LandingPublicaController(VarianteRepository variantes, VersionRepository versiones, AlmacenLandings almacen) {
        this.variantes = variantes;
        this.versiones = versiones;
        this.almacen = almacen;
    }

    @GetMapping({"/l/{codigo}", "/l/{codigo}/"})
    public ResponseEntity<byte[]> aprobada(@PathVariable String codigo, HttpServletRequest pedido) {
        Optional<Variante> variante = variante(codigo);
        Integer numero = variante.map(Variante::getVersionAprobada).orElse(null);
        if (numero == null || sitio(variante.get(), numero).isEmpty()) {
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
        Optional<Sitios.Manifiesto> sitio = variante.flatMap(v -> sitio(v, numero));
        if (sitio.isEmpty()) {
            return noExiste();
        }
        String ruta = resto == null ? "" : resto.startsWith("/") ? resto.substring(1) : resto;
        // Sin barra final, las rutas relativas de la página apuntarían a otro lado: /v1 → /v1/, /gracias → /gracias/.
        if (resto == null || resto.isEmpty() || (!ruta.isEmpty() && !ruta.endsWith("/") && Sitios.tipo(ruta).isEmpty())) {
            String query = pedido.getQueryString();
            return ResponseEntity.status(HttpStatus.MOVED_PERMANENTLY)
                    .header(HttpHeaders.LOCATION, "/l/" + codigo + "/" + version + "/" + ruta + (ruta.isEmpty() ? "" : "/")
                            + (query == null ? "" : "?" + query))
                    .build();
        }
        if (ruta.isEmpty() || ruta.endsWith("/")) {
            ruta = ruta + "index.html";
        }
        if (!Sitios.rutaValida(ruta) || Sitios.tipo(ruta).isEmpty()) {
            return noExiste();
        }
        byte[] contenido = leer(sitio.get().prefijo() + ruta);
        if (contenido == null) {
            return noExiste();
        }
        boolean html = ruta.endsWith(".html");
        ResponseEntity.BodyBuilder r = ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(Sitios.tipo(ruta).orElseThrow()))
                .header("X-Content-Type-Options", "nosniff")
                // Una versión no cambia nunca: lo de /_astro/ se guarda un año; la página, unos minutos.
                .header(HttpHeaders.CACHE_CONTROL, html ? "public, max-age=300" : "public, max-age=31536000, immutable");
        if (!numeroAprobado(variante.get(), numero)) {
            r.header("X-Robots-Tag", "noindex");
        }
        return r.body(contenido);
    }

    private Optional<Variante> variante(String codigo) {
        if (codigo == null || !CODIGO.matcher(codigo).matches()) {
            return Optional.empty();
        }
        return variantes.findByCodigo(codigo).filter(v -> !v.archivada());
    }

    private Optional<Sitios.Manifiesto> sitio(Variante variante, int numero) {
        return versiones.findByVarianteIdAndNumero(variante.getId(), numero)
                .filter(Version::esSitio)
                .map(v -> Sitios.Manifiesto.leer(v.getSitio()));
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
