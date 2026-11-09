package com.renaser.crm.renaser_crm.campanas.medicion;

import java.net.URI;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Range;
import org.jsoup.parser.Parser;

import com.renaser.crm.renaser_crm.campanas.revision.FormularioDetectado;
import com.renaser.crm.renaser_crm.campanas.revision.LectorLanding;

/**
 * Lo que un HTML subido tiene para medirlo y las marcas que le pone el montaje (specs/025).
 *
 * <ul>
 *   <li><b>Pixel:</b> {@code fbq('init', '<id>')} y la imagen {@code facebook.com/tr?id=<id>}.</li>
 *   <li><b>Eventos estándar:</b> {@code fbq('track', 'PageView')} y el {@code ev=} de la imagen.</li>
 *   <li><b>Secciones:</b> cada {@code <section>} y cada bloque con {@code id}, con el nombre de su primer título. El
 *       montaje les pone {@code data-seccion="<id>"}: ahí cuenta la etapa {@code seccion:<id>}.</li>
 *   <li><b>Enlaces:</b> a WhatsApp, de pago (el de la campaña o de Hotmart) y al formulario. El montaje les pone
 *       {@code data-rn-clic="whatsapp|pago|registro"}: ahí cuentan los {@code clic:*}.</li>
 * </ul>
 *
 * <p>Como el montaje, <b>nunca reserializa</b>: jsoup solo dice dónde empieza cada etiqueta en el texto
 * original y la marca se escribe ahí; el resto queda byte a byte. Es determinista (mismo HTML, mismas marcas), así que
 * el HTML final sigue siendo reproducible. Se trabaja sobre el HTML ya encauzado ({@code MontadorLanding.encauzar}):
 * los enlaces a grupos de WhatsApp de diseño ya apuntan al formulario y cuentan como «registro».
 */
public final class DetectorMedicion {

    static final String MARCA_SECCION = "data-seccion";
    static final String MARCA_CLIC = "data-rn-clic";

    private static final Pattern INIT = Pattern.compile("fbq\\s*\\(\\s*['\"]init['\"]\\s*,\\s*['\"]?(\\d{10,20})");
    private static final Pattern IMAGEN = Pattern.compile(
            "facebook\\.com/tr/?\\?(?:[^\"'\\s<>]*?(?:&|&amp;))?id=(\\d{10,20})", Pattern.CASE_INSENSITIVE);
    private static final Pattern TRACK = Pattern.compile("fbq\\s*\\(\\s*['\"]track['\"]\\s*,\\s*['\"]([A-Za-z]{2,40})['\"]");
    private static final Pattern EV_IMAGEN = Pattern.compile(
            "facebook\\.com/tr/?\\?[^\"'\\s<>]*?(?:&|&amp;|\\?)ev=([A-Za-z]{2,40})", Pattern.CASE_INSENSITIVE);
    private static final Set<String> BLOQUES = Set.of("section", "div", "header", "footer", "main", "article", "aside",
            "nav", "form");
    private static final Set<String> SIN_MEDIR = Set.of("template", "noscript", "svg", "head");
    private static final int MAX_SECCIONES = 40;
    private static final int MAX_ID = 40;
    private static final int MAX_TITULO = 80;

    private DetectorMedicion() {
    }

    /** Lo que se detecta y dónde va cada marca. */
    private record Lectura(Deteccion deteccion, List<Marca> marcas) {
    }

    /** {@code texto} se escribe en {@code posicion} (justo después del nombre de la etiqueta). */
    private record Marca(int posicion, String texto) {
    }

    /** Lo que tiene el HTML (ya encauzado) para medirlo. {@code enlacePago}: el enlace de pago de la campaña. */
    public static Deteccion detectar(String html, String enlacePago) {
        return leer(html, enlacePago).deteccion();
    }

    /** El HTML (ya encauzado) con {@code data-seccion} en sus secciones y {@code data-rn-clic} en sus enlaces. */
    public static String marcar(String html, String enlacePago) {
        List<Marca> marcas = new ArrayList<>(leer(html, enlacePago).marcas());
        marcas.sort(Comparator.comparingInt(Marca::posicion).reversed());
        StringBuilder salida = new StringBuilder(html);
        for (Marca m : marcas) {
            salida.insert(m.posicion(), m.texto());
        }
        return salida.toString();
    }

    private static Lectura leer(String html, String enlacePago) {
        Document doc = Jsoup.parse(html, "", Parser.htmlParser().setTrackPosition(true));
        List<Marca> marcas = new ArrayList<>();
        FormularioDetectado formulario = LectorLanding.formularioEn(doc);
        Element form = formulario.formulario() == null ? null : doc.selectFirst(formulario.formulario());

        List<Deteccion.Seccion> secciones = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (Element e : doc.body() == null ? List.<Element>of() : doc.body().getAllElements()) {
            if (secciones.size() >= MAX_SECCIONES) {
                break;
            }
            if (e == doc.body() || dentroDe(e, SIN_MEDIR) || !esSeccion(e)) {
                continue;
            }
            String propio = e.attr(MARCA_SECCION).strip();
            String id = unico(normalizar(!propio.isEmpty() ? propio : e.id().isBlank() ? titulo(e) : e.id()), ids,
                    secciones.size() + 1);
            secciones.add(new Deteccion.Seccion(id, titulo(e)));
            if (propio.isEmpty()) {
                marca(html, e, " " + MARCA_SECCION + "=\"" + id + "\"").ifPresent(marcas::add);
            }
        }

        Set<String> alFormulario = destinosDelFormulario(form);
        int whatsapp = 0;
        int pago = 0;
        int registro = 0;
        for (Element a : doc.select("a[href]")) {
            if (dentroDe(a, SIN_MEDIR)) {
                continue;
            }
            String tipo = tipoDeEnlace(a.attr("href").strip(), alFormulario, enlacePago);
            if (tipo == null) {
                continue;
            }
            switch (tipo) {
                case "whatsapp" -> whatsapp++;
                case "pago" -> pago++;
                default -> registro++;
            }
            if (a.attr(MARCA_CLIC).isBlank()) {
                marca(html, a, " " + MARCA_CLIC + "=\"" + tipo + "\"").ifPresent(marcas::add);
            }
        }

        return new Lectura(new Deteccion(pixeles(html), eventos(html), secciones, whatsapp, pago, registro,
                formulario.formulario()), marcas);
    }

    /** Un {@code <section>}, o un bloque con {@code id} (no el {@code <form>} en sí si no tiene id). */
    private static boolean esSeccion(Element e) {
        String tag = e.normalName();
        if (tag.equals("section")) {
            return true;
        }
        return BLOQUES.contains(tag) && (!e.id().isBlank() || !e.attr(MARCA_SECCION).isBlank());
    }

    private static boolean dentroDe(Element e, Set<String> etiquetas) {
        for (Element p = e; p != null; p = p.parent()) {
            if (etiquetas.contains(p.normalName())) {
                return true;
            }
        }
        return false;
    }

    /** La marca justo después de {@code <tag}; nada si la etiqueta no está escrita en el HTML (la puso el parser). */
    private static java.util.Optional<Marca> marca(String html, Element e, String texto) {
        Range r = e.sourceRange();
        if (!r.isTracked() || r.isImplicit()) {
            return java.util.Optional.empty();
        }
        int inicio = r.start().pos();
        String tag = e.tagName();
        int fin = inicio + 1 + tag.length();
        if (inicio < 0 || fin > html.length() || html.charAt(inicio) != '<'
                || !html.regionMatches(true, inicio + 1, tag, 0, tag.length())) {
            return java.util.Optional.empty();
        }
        return java.util.Optional.of(new Marca(fin, texto));
    }

    /** El primer título dentro del bloque, en una línea. */
    private static String titulo(Element e) {
        Element h = e.selectFirst("h1, h2, h3, h4, h5, h6");
        if (h == null) {
            return null;
        }
        String t = h.text().replaceAll("\\s+", " ").strip();
        if (t.isEmpty()) {
            return null;
        }
        return t.length() > MAX_TITULO ? t.substring(0, MAX_TITULO).strip() + "…" : t;
    }

    /** {@code Reserva tu lugar} → {@code reserva-tu-lugar}: lo que acepta {@code seccion:<id>} (a-z, 0-9, - y _). */
    static String normalizar(String texto) {
        if (texto == null) {
            return "";
        }
        String s = Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]+", "-").replaceAll("^-+|-+$", "");
        if (s.length() > MAX_ID) {
            s = s.substring(0, MAX_ID).replaceAll("-+$", "");
        }
        return s;
    }

    private static String unico(String id, Set<String> usados, int numero) {
        String base = id.isEmpty() ? "seccion-" + numero : id;
        String candidato = base;
        for (int n = 2; usados.contains(candidato); n++) {
            String sufijo = "-" + n;
            candidato = (base.length() + sufijo.length() > MAX_ID ? base.substring(0, MAX_ID - sufijo.length()) : base)
                    + sufijo;
        }
        usados.add(candidato);
        return candidato;
    }

    /** {@code #<id>} del formulario y de los bloques que lo contienen; sin formulario, {@code #registro}. */
    private static Set<String> destinosDelFormulario(Element form) {
        Set<String> destinos = new HashSet<>();
        for (Element p = form; p != null; p = p.parent()) {
            if (!p.id().isBlank()) {
                destinos.add("#" + p.id());
            }
        }
        if (destinos.isEmpty()) {
            destinos.add("#registro");
            destinos.add("#postulacion");
        }
        return destinos;
    }

    /** {@code whatsapp}, {@code pago}, {@code registro} o {@code null} si el enlace no es de ninguno. */
    static String tipoDeEnlace(String href, Set<String> alFormulario, String enlacePago) {
        if (href.isEmpty()) {
            return null;
        }
        if (href.startsWith("#")) {
            return alFormulario.contains(href) ? "registro" : null;
        }
        String host = host(href);
        if (host == null) {
            return href.toLowerCase(Locale.ROOT).startsWith("whatsapp:") ? "whatsapp" : null;
        }
        if (host.equals("wa.me") || host.equals("api.whatsapp.com") || host.equals("chat.whatsapp.com")
                || host.equals("web.whatsapp.com")) {
            return "whatsapp";
        }
        if (host.equals("hotmart.com") || host.endsWith(".hotmart.com")) {
            return "pago";
        }
        if (enlacePago != null && !enlacePago.isBlank() && sinBarra(href).startsWith(sinBarra(enlacePago.strip()))) {
            return "pago";
        }
        return null;
    }

    private static String host(String href) {
        try {
            URI uri = URI.create(href.replace(" ", "%20"));
            return uri.getHost() == null ? null : uri.getHost().toLowerCase(Locale.ROOT).replaceFirst("^www\\.", "");
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String sinBarra(String url) {
        return url.replaceAll("/+$", "");
    }

    private static List<String> pixeles(String html) {
        Set<String> ids = new LinkedHashSet<>();
        for (Pattern p : List.of(INIT, IMAGEN)) {
            Matcher m = p.matcher(html);
            while (m.find()) {
                ids.add(m.group(1));
            }
        }
        return List.copyOf(ids);
    }

    private static List<String> eventos(String html) {
        Set<String> nombres = new LinkedHashSet<>();
        for (Pattern p : List.of(TRACK, EV_IMAGEN)) {
            Matcher m = p.matcher(html);
            while (m.find()) {
                nombres.add(m.group(1));
            }
        }
        return List.copyOf(nombres);
    }
}
