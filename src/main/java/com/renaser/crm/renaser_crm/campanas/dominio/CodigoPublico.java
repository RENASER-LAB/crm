package com.renaser.crm.renaser_crm.campanas.dominio;

import java.security.SecureRandom;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * El código de la URL pública: 8 caracteres de Crockford base32 (sin i, l, o, u), 40 bits de azar.
 *
 * <p>Ni el UUID, que es feo en un anuncio y el v7 deja ver la hora de alta, ni un slug legible,
 * que se puede adivinar. Con 40 bits, recorrer códigos a ciegas no encuentra nada.
 */
public final class CodigoPublico {

    public static final Pattern FORMA = Pattern.compile("^[0-9a-hjkmnp-tv-z]{8}$");
    private static final char[] ALFABETO = "0123456789abcdefghjkmnpqrstvwxyz".toCharArray();
    private static final SecureRandom AZAR = new SecureRandom();
    private static final int INTENTOS = 5;

    private CodigoPublico() {
    }

    public static String nuevo(Predicate<String> yaExiste) {
        for (int i = 0; i < INTENTOS; i++) {
            String codigo = aleatorio();
            if (!yaExiste.test(codigo)) {
                return codigo;
            }
        }
        throw new IllegalStateException("No se encontró un código libre en " + INTENTOS + " intentos");
    }

    static String aleatorio() {
        char[] c = new char[8];
        for (int i = 0; i < c.length; i++) {
            c[i] = ALFABETO[AZAR.nextInt(ALFABETO.length)];
        }
        return new String(c);
    }

    public static boolean valido(String codigo) {
        return codigo != null && FORMA.matcher(codigo).matches();
    }
}
