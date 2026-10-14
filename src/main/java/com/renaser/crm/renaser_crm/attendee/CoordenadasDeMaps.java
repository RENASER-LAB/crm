package com.renaser.crm.renaser_crm.attendee;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Las coordenadas del lugar a partir del enlace de Google Maps que pega el equipo.
 *
 * <p>Con coordenadas el bot manda un pin de ubicación, que WhatsApp dibuja como mapa; con solo
 * el enlace, la persona ve una línea de texto. Nadie escribe latitudes a mano, así que se sacan
 * del enlace: el largo ya las trae, y el corto ({@code maps.app.goo.gl}) redirige a uno largo.
 *
 * <p>Solo se consulta a Google (nunca a un host cualquiera que alguien pegue) y sin seguir la
 * redirección: basta leer la cabecera {@code Location}. Si algo falla, no hay pin y el bot sigue
 * mandando el enlace como siempre.
 */
@Component
public class CoordenadasDeMaps {

    private static final Logger log = LoggerFactory.getLogger(CoordenadasDeMaps.class);

    public record Coordenadas(double lat, double lng) {
    }

    /** {@code !3d<lat>!4d<lng>}: el punto exacto del lugar marcado. */
    private static final Pattern LUGAR = Pattern.compile("!3d(-?\\d+(?:\\.\\d+)?)!4d(-?\\d+(?:\\.\\d+)?)");
    /** {@code @<lat>,<lng>,<zoom>}: el centro de la vista. Menos preciso, solo si no hay lugar. */
    private static final Pattern VISTA = Pattern.compile("@(-?\\d+(?:\\.\\d+)?),(-?\\d+(?:\\.\\d+)?)");
    /** {@code ?q=<lat>,<lng>} o {@code query=<lat>,<lng>}: un punto escrito como búsqueda. */
    private static final Pattern CONSULTA = Pattern.compile(
            "[?&](?:q|query|ll)=(-?\\d+(?:\\.\\d+)?)(?:,|%2C)(-?\\d+(?:\\.\\d+)?)");
    private static final Set<String> CORTOS = Set.of("maps.app.goo.gl", "goo.gl");

    private final HttpClient http;
    private final Map<String, Optional<Coordenadas>> cache = new ConcurrentHashMap<>();

    public CoordenadasDeMaps() {
        this(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(4))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build());
    }

    CoordenadasDeMaps(HttpClient http) {
        this.http = http;
    }

    public Optional<Coordenadas> de(String mapsUrl) {
        if (mapsUrl == null || mapsUrl.isBlank()) {
            return Optional.empty();
        }
        String url = mapsUrl.strip();
        Optional<Coordenadas> guardadas = cache.get(url);
        if (guardadas != null) {
            return guardadas;
        }
        // Solo se recuerda lo encontrado: un fallo de red no puede dejar el evento sin pin para siempre.
        Optional<Coordenadas> encontradas = resolver(url);
        encontradas.ifPresent(c -> cache.put(url, encontradas));
        return encontradas;
    }

    private Optional<Coordenadas> resolver(String url) {
        Optional<Coordenadas> directas = leer(url);
        if (directas.isPresent()) {
            return directas;
        }
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                || !CORTOS.contains(uri.getHost().toLowerCase())) {
            return Optional.empty();
        }
        try {
            HttpResponse<Void> respuesta = http.send(HttpRequest.newBuilder(uri)
                            .timeout(Duration.ofSeconds(4)).GET().build(),
                    HttpResponse.BodyHandlers.discarding());
            Optional<Coordenadas> coordenadas = respuesta.headers().firstValue("location").flatMap(CoordenadasDeMaps::leer);
            log.info("maps.coordenadas url={} encontradas={}", url, coordenadas.isPresent());
            return coordenadas;
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            log.warn("maps.coordenadas.fallo url={} motivo={}", url, e.toString());
            return Optional.empty();
        }
    }

    /**
     * Si el texto parece un enlace de Google Maps (el corto de «Compartir» o uno largo de google.…/maps).
     * Sin consultar a nadie: sirve para decir junto al campo «ese enlace no es de Maps» antes de guardar.
     */
    public static boolean esEnlaceDeMaps(String url) {
        if (url == null || url.isBlank()) {
            return false;
        }
        URI uri;
        try {
            uri = URI.create(url.strip());
        } catch (IllegalArgumentException e) {
            return false;
        }
        String esquema = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase();
        String ruta = uri.getPath() == null ? "" : uri.getPath();
        if (!esquema.equals("https") && !esquema.equals("http")) {
            return false;
        }
        if (CORTOS.contains(host)) {
            return !ruta.isBlank() && !ruta.equals("/");
        }
        boolean google = host.matches("(www\\.)?google\\.[a-z.]{2,8}") || host.matches("maps\\.google\\.[a-z.]{2,8}");
        return google && (host.startsWith("maps.") || ruta.startsWith("/maps"));
    }

    /** Las coordenadas escritas en la propia URL, si las trae. */
    static Optional<Coordenadas> leer(String url) {
        for (Pattern patron : new Pattern[] {LUGAR, CONSULTA, VISTA}) {
            Matcher m = patron.matcher(url);
            if (m.find()) {
                double lat = Double.parseDouble(m.group(1));
                double lng = Double.parseDouble(m.group(2));
                if (Math.abs(lat) <= 90 && Math.abs(lng) <= 180) {
                    return Optional.of(new Coordenadas(lat, lng));
                }
            }
        }
        return Optional.empty();
    }
}
