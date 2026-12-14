package com.renaser.crm.renaser_crm.redes.analisis.dominio;

import java.util.Optional;

/**
 * Qué imagen es, por sus <b>bytes</b> y no por lo que diga la cabecera de la respuesta (plan «IA»): JPEG, PNG o WebP. Cualquier
 * otra cosa, incluido un HTML que se hace pasar por imagen, no es una imagen.
 */
public final class FormatoDeImagen {

    private FormatoDeImagen() {
    }

    /** El tipo MIME, o vacío si los bytes no son JPEG, PNG ni WebP. */
    public static Optional<String> detectar(byte[] bytes) {
        if (bytes == null) return Optional.empty();
        if (empieza(bytes, 0xFF, 0xD8, 0xFF)) return Optional.of("image/jpeg");
        if (empieza(bytes, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)) return Optional.of("image/png");
        // WebP: «RIFF», cuatro bytes de largo y «WEBP».
        if (bytes.length >= 12 && empieza(bytes, 'R', 'I', 'F', 'F') && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B'
                && bytes[11] == 'P') {
            return Optional.of("image/webp");
        }
        return Optional.empty();
    }

    private static boolean empieza(byte[] bytes, int... esperados) {
        if (bytes.length < esperados.length) return false;
        for (int i = 0; i < esperados.length; i++) {
            if ((bytes[i] & 0xFF) != esperados[i]) return false;
        }
        return true;
    }
}
