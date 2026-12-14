package com.renaser.crm.renaser_crm.redes.analisis.aplicacion;

import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.PedidoDeExplicacion.PublicacionDelPedido;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * La IA conoce cada publicación como P1 a P6, pero quien lee la pantalla no. Si se le escapa una referencia en el texto, aquí
 * se cambia por el título de la publicación.
 */
record TitulosEnVezDeRefs(Map<String, String> titulos) {

    private static final Pattern REF = Pattern.compile("\\bP[1-6]\\b");
    private static final int LARGO = 45;

    static TitulosEnVezDeRefs de(PedidoDeExplicacion pedido) {
        Map<String, String> titulos = new HashMap<>();
        for (PublicacionDelPedido p : pedido.publicaciones()) titulos.put(p.ref(), titulo(p));
        return new TitulosEnVezDeRefs(titulos);
    }

    String poner(String texto) {
        return REF.matcher(texto).replaceAll(m -> Matcher.quoteReplacement(titulos.getOrDefault(m.group(), m.group())));
    }

    private static String titulo(PublicacionDelPedido p) {
        String linea = p.texto() == null ? "" : p.texto().strip().lines().findFirst().orElse("").strip();
        if (linea.isEmpty()) return "la del " + p.fecha().getDayOfMonth() + "/" + p.fecha().getMonthValue();
        if (linea.codePointCount(0, linea.length()) <= LARGO) return "«" + linea + "»";
        String corto = linea.substring(0, linea.offsetByCodePoints(0, LARGO));
        int espacio = corto.lastIndexOf(' ');
        return "«" + (espacio > LARGO / 2 ? corto.substring(0, espacio) : corto).replaceAll("[\\s.,;:]+$", "") + "…»";
    }
}
