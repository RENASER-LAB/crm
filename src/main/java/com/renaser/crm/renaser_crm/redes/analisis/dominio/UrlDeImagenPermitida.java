package com.renaser.crm.renaser_crm.redes.analisis.dominio;

import java.net.URI;
import java.util.List;
import java.util.Locale;

/**
 * A qué direcciones puede ir el CRM a buscar la imagen de una publicación (plan «IA»): solo HTTPS, sin usuario ni puerto, y solo
 * un subdominio de {@code fbcdn.net} o de {@code cdninstagram.com}, los CDN de Meta. La dirección sale de una respuesta de
 * Meta, así que no se le tiene confianza: sin esto, un dato raro podría mandar al servidor a una dirección interna.
 */
public final class UrlDeImagenPermitida {

    private static final List<String> DOMINIOS = List.of("fbcdn.net", "cdninstagram.com");

    private UrlDeImagenPermitida() {
    }

    public static boolean vale(String texto) {
        if (texto == null || texto.isBlank() || texto.length() > 4_000) return false;
        URI uri;
        try {
            uri = URI.create(texto.strip());
        } catch (IllegalArgumentException e) {
            return false;
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getRawUserInfo() != null || uri.getHost() == null) return false;
        if (uri.getPort() != -1 && uri.getPort() != 443) return false;
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        // Un subdominio: el punto delante impide «malafbcdn.net» y la raíz sola no es un servidor de imágenes.
        return DOMINIOS.stream().anyMatch(d -> host.endsWith("." + d) && host.length() > d.length() + 1);
    }
}
