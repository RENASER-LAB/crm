package com.renaser.crm.renaser_crm.campanas.montaje;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cambia un texto de la landing por otro directamente en el HTML de diseño, para el botón
 * «Arreglar». Como el montaje, trabaja sobre el texto y no reserializa: el resto del archivo queda
 * byte a byte como lo entregó diseño.
 *
 * <ul>
 *   <li>Nunca dentro de {@code <script>}, {@code <style>} ni comentarios: ahí un «Jueves 17» es
 *       código o una nota, no lo que lee la gente.</li>
 *   <li>Los espacios del fragmento valen también como {@code &nbsp;}, saltos de línea o varios
 *       espacios: el fragmento viene del texto visible, que los normaliza.</li>
 *   <li>Todas las apariciones: la misma fecha equivocada suele estar en el héroe, en la tarjeta y
 *       en el selector.</li>
 * </ul>
 *
 * <p>Un fragmento partido por etiquetas («Mié. {@code <b>}16{@code </b>}») no se encuentra y se
 * informa como tal: mejor decirlo que adivinar dónde cortar.
 */
public final class ReemplazoEnHtml {

    private static final Pattern NO_TOCAR =
            Pattern.compile("(?is)<script\\b.*?</script\\s*>|<style\\b.*?</style\\s*>|<!--.*?-->");
    private static final String ESPACIO = "(?:\\s|&nbsp;|&#160;|&#xa0;| )+";

    public record Resultado(String html, int reemplazos) {
    }

    private ReemplazoEnHtml() {
    }

    public static Resultado reemplazar(String html, String de, String por) {
        Pattern buscado = patron(de);
        String sustituto = Matcher.quoteReplacement(escaparTexto(por));
        StringBuilder salida = new StringBuilder(html.length());
        int cuenta = 0;
        int desde = 0;
        Matcher bloque = NO_TOCAR.matcher(html);
        while (true) {
            boolean hay = bloque.find();
            int hasta = hay ? bloque.start() : html.length();
            Matcher m = buscado.matcher(html.substring(desde, hasta));
            StringBuilder tramo = new StringBuilder();
            while (m.find()) {
                cuenta++;
                m.appendReplacement(tramo, sustituto);
            }
            m.appendTail(tramo);
            salida.append(tramo);
            if (!hay) {
                break;
            }
            salida.append(bloque.group());
            desde = bloque.end();
        }
        return new Resultado(salida.toString(), cuenta);
    }

    private static Pattern patron(String texto) {
        String[] palabras = texto.strip().split("[\\s ]+");
        StringBuilder regex = new StringBuilder();
        for (int i = 0; i < palabras.length; i++) {
            if (i > 0) {
                regex.append(ESPACIO);
            }
            regex.append(Pattern.quote(palabras[i]));
        }
        return Pattern.compile(regex.toString());
    }

    /** Lo nuevo va como texto: un «<» escrito en la consola no puede abrir una etiqueta en la landing. */
    private static String escaparTexto(String texto) {
        return texto.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
