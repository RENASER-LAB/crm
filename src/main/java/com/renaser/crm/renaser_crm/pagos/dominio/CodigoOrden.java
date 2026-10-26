package com.renaser.crm.renaser_crm.pagos.dominio;

import java.security.SecureRandom;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * El código que ve la persona y que viaja con el pago (por ejemplo {@code RN-7K4Q2M}). Sin letras que se
 * confunden al dictarlo o escribirlo (0/O, 1/I/L), para que alguien del equipo lo pueda leer por teléfono.
 */
public record CodigoOrden(String valor) {

    private static final String ALFABETO = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";
    private static final Pattern FORMA = Pattern.compile("RN-[" + ALFABETO + "]{6}");
    private static final SecureRandom AZAR = new SecureRandom();

    public CodigoOrden {
        Objects.requireNonNull(valor, "valor");
        if (!FORMA.matcher(valor).matches()) {
            throw new IllegalArgumentException("Código de orden con forma inválida: " + valor);
        }
    }

    public static CodigoOrden nuevo() {
        StringBuilder sb = new StringBuilder("RN-");
        for (int i = 0; i < 6; i++) {
            sb.append(ALFABETO.charAt(AZAR.nextInt(ALFABETO.length())));
        }
        return new CodigoOrden(sb.toString());
    }

    @Override
    public String toString() {
        return valor;
    }
}
