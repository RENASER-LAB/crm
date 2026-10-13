package com.renaser.crm.renaser_crm.shared;

/** Presentación de teléfonos. La consola nunca muestra el número completo. */
public final class Telefonos {

    private Telefonos() {
    }

    /** Huella estable y no reversible a simple vista (16 hex de SHA-256) para claves y logs. */
    public static String huella(String e164) {
        try {
            byte[] h = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(("renaser-telefono:" + e164).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(h, 0, 8);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * {@code +51999888777} → {@code +51 9** *** 777} (formato del OpenAPI). Si el número no tiene
     * la forma esperada, degrada a primer dígito + asteriscos + últimos tres.
     */
    public static String enmascarar(String e164) {
        if (e164 == null || e164.isBlank()) {
            return "";
        }
        String limpio = e164.trim();
        String prefijo = "";
        String nacional = limpio;
        if (limpio.startsWith("+51") && limpio.length() > 6) {
            prefijo = "+51 ";
            nacional = limpio.substring(3);
        } else if (limpio.startsWith("+") && limpio.length() > 6) {
            prefijo = limpio.substring(0, 3) + " ";
            nacional = limpio.substring(3);
        }
        if (nacional.length() < 4) {
            return prefijo + "*".repeat(nacional.length());
        }
        String primero = nacional.substring(0, 1);
        String ultimos = nacional.substring(nacional.length() - 3);
        int ocultos = nacional.length() - 4;
        if (ocultos == 5) {
            return prefijo + primero + "** *** " + ultimos;
        }
        return prefijo + primero + "*".repeat(Math.max(ocultos, 0)) + " " + ultimos;
    }
}
