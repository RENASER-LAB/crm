package com.renaser.crm.renaser_crm.shared;

/** El nombre corto que la consola manda en {@code X-Operador} para dejar quién hizo algo: sin caracteres de control y de hasta 60. */
public final class NombreDeOperador {

    private static final int MAXIMO = 60;

    private NombreDeOperador() {
    }

    public static String limpio(String cabecera, String siFalta) {
        if (cabecera == null || cabecera.isBlank()) {
            return siFalta;
        }
        String limpio = cabecera.strip().replaceAll("[\\p{Cntrl}]", "");
        return limpio.length() > MAXIMO ? limpio.substring(0, MAXIMO) : limpio;
    }
}
