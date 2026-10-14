package com.renaser.crm.renaser_crm.campanas.aplicacion;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

import com.renaser.crm.renaser_crm.campanas.infraestructura.AlmacenLandings;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sitios de varias páginas hechos con el generador de landings (specs/010-generador-landings): el zip que
 * sube el generador, lo que se guarda de él y cómo se lee para revisarlo.
 *
 * <p>Un sitio es la salida estática del generador: {@code index.html} (la landing) y, según el evento,
 * {@code corta/index.html}, {@code registro/index.html} (el cuestionario), {@code gracias/index.html} y
 * {@code privacidad/index.html}, con su CSS, JS, fuentes e imágenes. Viene compilado con la base
 * {@code /l/<código>/v<n>/}, que es donde lo sirve el CRM ({@code LandingPublicaController}).
 */
public final class Sitios {

    /** Lo que pesa como mucho el zip subido. */
    public static final int MAX_ZIP = 30 * 1024 * 1024;
    /** Lo que pesan como mucho todos los archivos descomprimidos (un zip que se infla al abrirlo se corta). */
    public static final long MAX_DESCOMPRIMIDO = 100L * 1024 * 1024;
    public static final int MAX_ARCHIVOS = 500;

    private static final ObjectMapper JSON = JsonMapper.builder().build();
    private static final Pattern RUTA = Pattern.compile("[A-Za-z0-9._@-]+(/[A-Za-z0-9._@-]+)*");
    private static final Map<String, String> TIPOS = Map.ofEntries(
            Map.entry("html", "text/html; charset=utf-8"), Map.entry("css", "text/css; charset=utf-8"),
            Map.entry("js", "text/javascript; charset=utf-8"), Map.entry("mjs", "text/javascript; charset=utf-8"),
            Map.entry("json", "application/json"), Map.entry("webmanifest", "application/manifest+json"),
            Map.entry("svg", "image/svg+xml"), Map.entry("png", "image/png"), Map.entry("jpg", "image/jpeg"),
            Map.entry("jpeg", "image/jpeg"), Map.entry("webp", "image/webp"), Map.entry("avif", "image/avif"),
            Map.entry("gif", "image/gif"), Map.entry("ico", "image/x-icon"), Map.entry("woff2", "font/woff2"),
            Map.entry("woff", "font/woff"), Map.entry("ttf", "font/ttf"), Map.entry("otf", "font/otf"),
            Map.entry("mp4", "video/mp4"), Map.entry("webm", "video/webm"), Map.entry("ics", "text/calendar; charset=utf-8"),
            Map.entry("txt", "text/plain; charset=utf-8"), Map.entry("xml", "application/xml"));

    private Sitios() {
    }

    /**
     * Lo que se guarda en {@code campana_version.sitio}.
     *
     * @param prefijo  clave del almacén bajo la que están todos los archivos (termina en "/")
     * @param paginas  las páginas ({@code index.html}, {@code gracias/index.html}…), en orden
     * @param archivos cuántos archivos tiene
     * @param bytesZip lo que pesaba el zip subido
     */
    public record Manifiesto(String prefijo, List<String> paginas, int archivos, int bytesZip) {

        public String escribir() {
            return JSON.writeValueAsString(this);
        }

        public static Manifiesto leer(String json) {
            return JSON.readValue(json, Manifiesto.class);
        }
    }

    /** El zip ya abierto y validado: cada ruta con su contenido, y las páginas. */
    public record Desempacado(Map<String, byte[]> archivos, List<String> paginas) {
    }

    /** El sitio no se puede aceptar: 415 si no es un zip válido, 413 si es demasiado grande. */
    public static class SitioRechazadoException extends ArchivoRechazadoException {
        public SitioRechazadoException(String mensaje, boolean demasiadoGrande) {
            super(mensaje, demasiadoGrande);
        }
    }

    /**
     * Abre el zip y lo valida: rutas sin {@code ..} ni absolutas, solo tipos de archivo de una web
     * estática, topes de tamaño y de cantidad, y un {@code index.html} en la raíz. Si todo el sitio
     * viene dentro de una sola carpeta (el .zip de la exportación trae {@code <evento>/}), se la quita.
     */
    public static Desempacado desempacar(byte[] zip) {
        if (zip == null || zip.length == 0) {
            throw new SitioRechazadoException("El archivo está vacío", false);
        }
        if (zip.length > MAX_ZIP) {
            throw new SitioRechazadoException("El sitio pesa más de " + (MAX_ZIP / 1024 / 1024) + " MB", true);
        }
        Map<String, byte[]> leidos = new LinkedHashMap<>();
        long total = 0;
        try (ZipInputStream entrada = new ZipInputStream(new ByteArrayInputStream(zip), StandardCharsets.UTF_8)) {
            ZipEntry e;
            while ((e = entrada.getNextEntry()) != null) {
                if (e.isDirectory()) {
                    continue;
                }
                String ruta = e.getName();
                if (!RUTA.matcher(ruta).matches() || ruta.contains("..") || ruta.startsWith(".")) {
                    throw new SitioRechazadoException("Ruta no permitida en el zip: " + ruta, false);
                }
                if (tipo(ruta).isEmpty()) {
                    throw new SitioRechazadoException("Tipo de archivo no permitido: " + ruta, false);
                }
                if (leidos.size() >= MAX_ARCHIVOS) {
                    throw new SitioRechazadoException("El sitio tiene más de " + MAX_ARCHIVOS + " archivos", true);
                }
                ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                byte[] trozo = new byte[64 * 1024];
                int n;
                while ((n = entrada.read(trozo)) > 0) {
                    total += n;
                    if (total > MAX_DESCOMPRIMIDO) {
                        throw new SitioRechazadoException("El sitio descomprimido pesa demasiado", true);
                    }
                    buffer.write(trozo, 0, n);
                }
                leidos.put(ruta, buffer.toByteArray());
            }
        } catch (IOException ex) {
            throw new SitioRechazadoException("No es un zip válido", false);
        }
        Map<String, byte[]> archivos = sinCarpetaComun(leidos);
        if (!archivos.containsKey("index.html")) {
            throw new SitioRechazadoException("Falta index.html en la raíz del sitio", false);
        }
        List<String> paginas = new ArrayList<>();
        paginas.add("index.html");
        archivos.keySet().stream().filter(r -> r.endsWith("/index.html")).sorted().forEach(paginas::add);
        return new Desempacado(archivos, paginas);
    }

    /** {@code evento/index.html, evento/_astro/x.css} → {@code index.html, _astro/x.css}. */
    private static Map<String, byte[]> sinCarpetaComun(Map<String, byte[]> leidos) {
        if (leidos.containsKey("index.html") || leidos.isEmpty()) {
            return leidos;
        }
        String primera = leidos.keySet().iterator().next();
        int barra = primera.indexOf('/');
        if (barra < 0) {
            return leidos;
        }
        String carpeta = primera.substring(0, barra + 1);
        if (!leidos.keySet().stream().allMatch(r -> r.startsWith(carpeta)) || !leidos.containsKey(carpeta + "index.html")) {
            return leidos;
        }
        Map<String, byte[]> sin = new LinkedHashMap<>();
        leidos.forEach((r, b) -> sin.put(r.substring(carpeta.length()), b));
        return sin;
    }

    /** El Content-Type de un archivo del sitio por su extensión; vacío si no es un tipo permitido. */
    public static Optional<String> tipo(String ruta) {
        int punto = ruta.lastIndexOf('.');
        if (punto < 0 || ruta.lastIndexOf('/') > punto) {
            return Optional.empty();
        }
        return Optional.ofNullable(TIPOS.get(ruta.substring(punto + 1).toLowerCase(Locale.ROOT)));
    }

    /** Una ruta pedida es una ruta de archivo del sitio (sin {@code ..}, sin rarezas). */
    public static boolean rutaValida(String ruta) {
        return ruta != null && RUTA.matcher(ruta).matches() && !ruta.contains("..") && !ruta.startsWith(".");
    }

    /**
     * Lo que revisa la revisión de siempre: el texto de todas las páginas como un solo documento. Las
     * fechas pueden estar en cualquiera y, con un cuestionario, el formulario vive en {@code registro/}.
     * La política de privacidad queda afuera: es texto legal, no del evento.
     */
    public static String htmlParaRevisar(AlmacenLandings almacen, Manifiesto sitio) {
        StringBuilder cuerpo = new StringBuilder();
        String titulo = "";
        for (String pagina : sitio.paginas()) {
            if (pagina.startsWith("privacidad/")) {
                continue;
            }
            Document doc = Jsoup.parse(new String(almacen.leer(sitio.prefijo() + pagina), StandardCharsets.UTF_8));
            if (pagina.equals("index.html")) {
                titulo = doc.title();
            }
            cuerpo.append("<section data-rn-pagina=\"").append(pagina).append("\">")
                    .append(doc.body().html()).append("</section>\n");
        }
        return "<!doctype html><html lang=\"es\"><head><meta charset=\"utf-8\"><title>"
                + org.jsoup.nodes.Entities.escape(titulo) + "</title></head><body>\n" + cuerpo + "</body></html>";
    }
}
