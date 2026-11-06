package com.renaser.crm.renaser_crm.campanas.montaje;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * La página final lista para pegar en el bloque de código de Systeme.io: el bloque HTML personalizado rechaza un
 * documento completo («El código no es válido»), así que se le quitan {@code <!doctype>}, {@code <html>},
 * {@code <head>} y {@code <body>} y queda lo que diseño entregó: {@code <style>} + {@code <div>} + {@code <script>}.
 *
 * <p>Del {@code <head>} solo pasa lo que cambia cómo se ve o funciona la landing —{@code <style>}, {@code <link>}
 * (fuentes, hojas de estilo), {@code <script>} y {@code <noscript>}— y va delante del cuerpo, en su orden. El
 * {@code <meta charset>}, el viewport, el {@code <title>} y las demás {@code <meta>} los pone la página de
 * Systeme.io. Los atributos de {@code <body>} se pierden: el bloque no tiene dónde ponerlos.
 *
 * <p>Como el montaje, son recortes de texto, nunca reserializar: lo de dentro queda byte a byte (imágenes en
 * base64 incluidas), y el resultado es igual en cada descarga. Un texto que ya es fragmento no se toca.
 */
public final class FragmentoHtml {

    private static final int CI = Pattern.CASE_INSENSITIVE;
    private static final Pattern DOCUMENTO = Pattern.compile("<!doctype\\b|<html[\\s>]|<head[\\s>]|<body[\\s>]", CI);
    private static final Pattern DOCTYPE = Pattern.compile("<!doctype\\b[^>]*>", CI);
    private static final Pattern ABRE_HTML = Pattern.compile("<html(?:\\s[^>]*)?>", CI);
    private static final Pattern CIERRA_HTML = Pattern.compile("</html\\s*>", CI);
    private static final Pattern ABRE_HEAD = Pattern.compile("<head(?:\\s[^>]*)?>", CI);
    private static final Pattern CIERRA_HEAD = Pattern.compile("</head\\s*>", CI);
    private static final Pattern ABRE_BODY = Pattern.compile("<body(?:\\s[^>]*)?>", CI);
    private static final Pattern CIERRA_BODY = Pattern.compile("</body\\s*>", CI);
    /** Lo que se rescata del {@code <head>}. */
    private static final Pattern DEL_HEAD = Pattern.compile("<(style|script|noscript|link)\\b[^>]*>", CI);
    private static final Map<String, Pattern> CIERRES = Map.of(
            "style", Pattern.compile("</style\\s*>", CI),
            "script", Pattern.compile("</script\\s*>", CI),
            "noscript", Pattern.compile("</noscript\\s*>", CI));

    private FragmentoHtml() {
    }

    public static String paraPegar(String html) {
        if (html == null || !DOCUMENTO.matcher(html).find()) {
            return html;
        }
        int fin = ultimo(CIERRA_HTML, html, 0, html.length());
        if (fin < 0) {
            fin = html.length();
        }

        int desde = 0;
        Matcher raiz = ABRE_HTML.matcher(html);
        if (raiz.find()) {
            desde = raiz.end();
        }

        StringBuilder salida = new StringBuilder(html.length());
        Matcher head = ABRE_HEAD.matcher(html).region(desde, fin);
        if (head.find()) {
            Matcher cierre = CIERRA_HEAD.matcher(html).region(head.end(), fin);
            int finHead;
            if (cierre.find()) {
                finHead = cierre.start();
                desde = cierre.end();
            } else {
                // Sin </head>: el <head> acaba donde empieza el <body>.
                Matcher cuerpo = ABRE_BODY.matcher(html).region(head.end(), fin);
                finHead = cuerpo.find() ? cuerpo.start() : head.end();
                desde = finHead;
            }
            rescatarDelHead(html.substring(head.end(), finHead), salida);
        }

        Matcher body = ABRE_BODY.matcher(html).region(desde, fin);
        String cuerpo;
        if (body.find()) {
            int cierre = ultimo(CIERRA_BODY, html, body.end(), fin);
            cuerpo = cierre < 0 ? html.substring(body.end(), fin)
                    // Lo que quedó entre </body> y </html> el navegador lo mete en el cuerpo: se conserva.
                    : html.substring(body.end(), cierre) + "\n" + html.substring(cierre, fin)
                            .replaceFirst("(?i)^</body\\s*>", "");
        } else {
            cuerpo = html.substring(desde, fin);
        }
        salida.append(DOCTYPE.matcher(cuerpo).replaceAll("").strip());

        String fragmento = salida.toString().strip();
        return fragmento.isEmpty() ? html : fragmento + "\n";
    }

    private static void rescatarDelHead(String head, StringBuilder salida) {
        Matcher m = DEL_HEAD.matcher(head);
        int desde = 0;
        while (m.find(desde)) {
            String nombre = m.group(1).toLowerCase(Locale.ROOT);
            int fin = m.end();
            Pattern cierre = CIERRES.get(nombre);
            if (cierre != null) {
                Matcher c = cierre.matcher(head);
                fin = c.find(m.end()) ? c.end() : head.length();
            }
            salida.append(head, m.start(), fin).append('\n');
            desde = fin;
        }
    }

    private static int ultimo(Pattern p, String texto, int desde, int hasta) {
        Matcher m = p.matcher(texto).region(desde, hasta);
        int donde = -1;
        while (m.find()) {
            donde = m.start();
        }
        return donde;
    }
}
