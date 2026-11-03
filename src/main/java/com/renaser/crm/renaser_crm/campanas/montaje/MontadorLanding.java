package com.renaser.crm.renaser_crm.campanas.montaje;

import com.renaser.crm.renaser_crm.campanas.medicion.DetectorMedicion;
import com.renaser.crm.renaser_crm.campanas.revision.FormularioDetectado;
import com.renaser.crm.renaser_crm.campanas.revision.LectorLanding;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Convierte el HTML de diseño en el HTML que registra en el CRM. Es el port a Java de
 * {@code crm-ui/tools/construir-landing.mjs} (encauzar + inyección), sin {@code config.json}: lo
 * que allí se escribía a mano aquí sale del CRM (el mapeo aprobado y {@code renaser.campanas.*}).
 *
 * <p><b>Reemplazos de texto, nunca reserializar.</b> Pasar el HTML por jsoup y volver a escribirlo
 * cambiaría comillas, espacios y entidades de todo el archivo: diseño no reconocería su landing y
 * dos versiones de jsoup darían dos HTML finales distintos. Aquí se tocan cuatro puntos y el resto
 * queda byte a byte como llegó.
 *
 * <p><b>Reproducible</b> (FR-016): la salida depende solo de las entradas (HTML, sesiones, config y
 * guion). Sin fechas, sin azar, sin orden de un {@code HashMap}. Dos descargas dan el mismo sha.
 *
 * <p>Dos modos: {@link Modo#FINAL} (lo que se descarga) y {@link Modo#VISTA_PREVIA} (lo que ve la
 * consola en un iframe aislado; el guion recibe {@code modo:'vista-previa'} y no hace el POST).
 */
@Component
public class MontadorLanding {

    public enum Modo {
        VISTA_PREVIA("vista-previa"), FINAL("final");

        private final String valor;

        Modo(String valor) {
            this.valor = valor;
        }
    }

    /** Una opción del selector: a qué día (fecha ISO) y a qué evento inscribe. Espejo de {@code Sesion} de registro.ts. */
    public record Sesion(String fecha, String eventoSlug) {
    }

    /** Lo que no depende de la landing: sale de {@code renaser.campanas.*} y {@code renaser.correo.base-entrada}. */
    public record Config(String apiBase, String baseEntrada, String consentimientoVersion,
                         String consentimientoTexto, String prefijoPais, String whatsappNumero,
                         String whatsappSaludo) {

        /** Sin botón de WhatsApp. */
        public Config(String apiBase, String baseEntrada, String consentimientoVersion,
                      String consentimientoTexto, String prefijoPais) {
            this(apiBase, baseEntrada, consentimientoVersion, consentimientoTexto, prefijoPais, null, null);
        }
    }

    /**
     * @param sesiones etiqueta del selector → sesión, en el orden del HTML. Sin selector, una sola
     *                 entrada con el día de la campaña (registro.js la usa cuando no hay {@code <select>})
     * @param medicion la landing tiene medición configurada (specs/025); {@code null} = sin medición
     */
    public record Entrada(String html, Modo modo, Map<String, Sesion> sesiones, String codigo, int version,
                          Config config, Medicion medicion) {

        public Entrada(String html, Modo modo, Map<String, Sesion> sesiones, String codigo, int version,
                       Config config) {
            this(html, modo, sesiones, codigo, version, config, null);
        }
    }

    /**
     * La medición en Meta y en el CRM (specs/025): el montaje marca las secciones ({@code data-seccion}) y los
     * enlaces de WhatsApp, pago y registro ({@code data-rn-clic}) y añade <b>un solo</b>
     * {@code <script src="<CRM>/l/<código>/medicion.js?v=<n>" async>}. Las etapas, el prefijo y el Pixel no van en
     * el HTML: el guion los lee del CRM en cada visita, así que cambiarlos no pide volver a pegar la página.
     *
     * @param enlacePago el enlace de pago de la campaña: sus enlaces cuentan como «tocó pagar», igual que los de Hotmart
     */
    public record Medicion(String enlacePago) {
    }

    static final String VIEWPORT = "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">";

    private static final Pattern ENLACE_GRUPO =
            Pattern.compile("<a([^>]*)href=\"https://chat\\.whatsapp\\.com/[^\"]*\"([^>]*)>");
    private static final Pattern SECCION = Pattern.compile("<section[^>]*id=\"(registro|postulacion)\"");
    private static final Pattern NOTA_SYSTEME =
            Pattern.compile("<div class=\"(?:micro|note)\">[^<]*Systeme\\.io[^<]*</div>");
    private static final Pattern TIENE_VIEWPORT =
            Pattern.compile("<meta[^>]+name\\s*=\\s*[\"']?viewport", Pattern.CASE_INSENSITIVE);
    private static final Pattern HEAD = Pattern.compile("<head(\\s[^>]*)?>", Pattern.CASE_INSENSITIVE);
    private static final Pattern HTML = Pattern.compile("<html(\\s[^>]*)?>", Pattern.CASE_INSENSITIVE);
    private static final Pattern CIERRE_BODY = Pattern.compile("</body\\s*>", Pattern.CASE_INSENSITIVE);

    private final GuionRegistro guiones;
    private final ObjectMapper json;
    private final LectorLanding lector;

    public MontadorLanding(GuionRegistro guiones, ObjectMapper json, LectorLanding lector) {
        this.guiones = guiones;
        this.json = json;
        this.lector = lector;
    }

    public String montar(Entrada entrada) {
        String html = conViewport(encauzar(entrada.html()));
        if (entrada.medicion() == null) {
            return inyectar(html, bloque(entrada));
        }
        return inyectar(DetectorMedicion.marcar(html, entrada.medicion().enlacePago()),
                guionDeMedicion(entrada) + bloque(entrada));
    }

    /** {@code <script src="https://crm…/l/<código>/medicion.js?v=<n>" async>}; en la vista previa, sin medir. */
    static String guionDeMedicion(Entrada entrada) {
        String base = entrada.config().apiBase() == null ? "" : entrada.config().apiBase().replaceAll("/+$", "");
        String src = base + "/l/" + entrada.codigo() + "/medicion.js?v=" + entrada.version()
                + (entrada.modo() == Modo.VISTA_PREVIA ? "&amp;rn_vista=1" : "");
        return "<script src=\"" + src.replace("\"", "&quot;") + "\" async></script>\n";
    }

    // ------------------------------------------------------------------ encauzar

    /**
     * Endereza lo del HTML de diseño que sabotea la campaña (mismo razonamiento que en
     * {@code construir-landing.mjs}):
     * <ul>
     *   <li>los enlaces a {@code chat.whatsapp.com} se saltan el formulario: quien toca la barra
     *       fija del móvil entra al grupo sin registrarse, con el clic ya pagado. Se reapuntan a la
     *       sección del formulario; el grupo lo ofrece el guion después de registrar;</li>
     *   <li>la nota «En Systeme.io, configura…» es una instrucción interna que queda a la vista.</li>
     * </ul>
     */
    public static String encauzar(String html) {
        Matcher seccion = SECCION.matcher(html);
        String destino = seccion.find() ? "#" + seccion.group(1) : "#registro";

        Matcher m = ENLACE_GRUPO.matcher(html);
        StringBuilder sb = new StringBuilder(html.length());
        while (m.find()) {
            String atributos = (m.group(1) + m.group(2))
                    .replaceAll("\\s*target=\"[^\"]*\"", "")
                    .replaceAll("\\s*rel=\"[^\"]*\"", "")
                    .stripTrailing();
            m.appendReplacement(sb, Matcher.quoteReplacement("<a" + atributos + " href=\"" + destino + "\">"));
        }
        m.appendTail(sb);
        return NOTA_SYSTEME.matcher(sb.toString()).replaceAll("");
    }

    /** Sin {@code <meta viewport>} el móvil pinta la landing a 980 px y la encoge (SC-004: sin zoom a 360 px). */
    static String conViewport(String html) {
        if (TIENE_VIEWPORT.matcher(html).find()) {
            return html;
        }
        Matcher head = HEAD.matcher(html);
        if (head.find()) {
            return html.substring(0, head.end()) + "\n" + VIEWPORT + html.substring(head.end());
        }
        Matcher raiz = HTML.matcher(html);
        if (raiz.find()) {
            return html.substring(0, raiz.end()) + "\n<head>" + VIEWPORT + "</head>" + html.substring(raiz.end());
        }
        return VIEWPORT + "\n" + html;
    }

    // ------------------------------------------------------------------ inyección

    /** Antes del último {@code </body>}; si diseño no lo cerró, al final (el navegador lo cierra igual). */
    static String inyectar(String html, String bloque) {
        Matcher m = CIERRE_BODY.matcher(html);
        int donde = -1;
        while (m.find()) {
            donde = m.start();
        }
        return donde < 0 ? html + bloque : html.substring(0, donde) + bloque + html.substring(donde);
    }

    private String bloque(Entrada entrada) {
        var guion = guiones.guion();
        if (guion.isEmpty()) {
            if (entrada.modo() == Modo.FINAL) {
                throw new GuionNoDisponibleException("El CRM se construyó sin static/landing/registro.js: "
                        + "el HTML final no registraría a nadie. Hay que volver a construir la imagen");
            }
            return "<div style=\"position:fixed;left:0;right:0;bottom:0;z-index:2147483647;padding:10px 14px;"
                    + "background:#fef3c7;color:#78350f;font:600 13px/1.4 system-ui,sans-serif;text-align:center\">"
                    + "Vista previa sin el guion de registro: falta static/landing/registro.js en el CRM.</div>\n";
        }
        return "<style>" + guion.get().css() + "</style>\n"
                + "<script>" + codigoSeguroEnScript(guion.get().js()) + "\n"
                + "RenaserRegistro.iniciarRegistro(" + seguroEnScript(configJson(entrada)) + ");</script>\n";
    }

    /**
     * La forma de {@code ConfigRegistro} de registro.ts más {@code campana} y {@code modo}. Mapa
     * ordenado a mano: el orden de las claves es parte del byte a byte.
     */
    private String configJson(Entrada entrada) {
        Config c = entrada.config();
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("apiBase", c.apiBase());
        config.put("baseEntrada", c.baseEntrada());
        Map<String, Object> sesiones = new LinkedHashMap<>();
        entrada.sesiones().forEach((etiqueta, s) -> {
            Map<String, Object> sesion = new LinkedHashMap<>();
            sesion.put("fecha", s.fecha());
            sesion.put("eventoSlug", s.eventoSlug());
            sesiones.put(etiqueta, sesion);
        });
        config.put("sesiones", sesiones);
        Map<String, Object> consentimiento = new LinkedHashMap<>();
        consentimiento.put("version", c.consentimientoVersion());
        consentimiento.put("texto", c.consentimientoTexto());
        config.put("consentimiento", consentimiento);
        config.put("prefijoPais", c.prefijoPais());
        Map<String, Object> campana = new LinkedHashMap<>();
        campana.put("codigo", entrada.codigo());
        campana.put("version", entrada.version());
        config.put("campana", campana);
        config.put("modo", entrada.modo().valor);
        config.put("formulario", formularioJson(lector.formulario(entrada.html())));
        if (c.whatsappNumero() != null && !c.whatsappNumero().isBlank()) {
            // El mensaje lo compone registro.js con el evento de la sesión elegida: en una landing de
            // varios días cada uno es un evento distinto.
            Map<String, Object> whatsapp = new LinkedHashMap<>();
            whatsapp.put("numero", c.whatsappNumero());
            whatsapp.put("saludo", c.whatsappSaludo());
            config.put("whatsapp", whatsapp);
        }
        return json.writeValueAsString(config);
    }

    /**
     * Qué campo es cada dato, como selectores de documento. registro.js ya no busca {@code #phone}
     * a ciegas: diseño entrega su HTML tal cual. Sale del mismo HTML en cada montaje, así que el
     * HTML final sigue siendo reproducible byte a byte.
     */
    private static Map<String, Object> formularioJson(FormularioDetectado f) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("formulario", f.formulario());
        m.put("nombre", f.nombre());
        m.put("apellido", f.apellido());
        m.put("correo", f.correo());
        m.put("telefono", f.telefono());
        if (f.sesion() != null) {
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("tipo", f.sesion().tipo());
            s.put("selector", f.sesion().selector());
            m.put("sesion", s);
        } else {
            m.put("sesion", null);
        }
        m.put("envio", f.envio());
        return m;
    }

    /**
     * Para el JSON de configuración: solo lleva cadenas, y dentro de una cadena {@code <\/} es lo
     * mismo que {@code </}. Así un {@code </script>} en una etiqueta del selector no cierra el bloque.
     */
    static String seguroEnScript(String texto) {
        return texto.replace("</", "<\\/");
    }

    private static final java.util.regex.Pattern CIERRE_SCRIPT =
            java.util.regex.Pattern.compile("</(script)", java.util.regex.Pattern.CASE_INSENSITIVE);

    /**
     * Para el código de {@code registro.js}: aquí <b>no</b> se puede escapar todo {@code </}. El
     * guion minificado trae expresiones regulares como {@code /</g} (la de escapar HTML), y
     * convertirla en {@code /<\/g} deja la regex sin cerrar: el guion entero no carga y el
     * formulario queda sin conectar. Solo {@code </script} cierra el bloque, así que solo eso.
     */
    public static String codigoSeguroEnScript(String codigo) {
        return CIERRE_SCRIPT.matcher(codigo).replaceAll("<\\\\/$1");
    }
}
