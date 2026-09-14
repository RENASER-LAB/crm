package com.renaser.crm.renaser_crm.whatsapp.domain;

/**
 * Normalización y enmascarado de números. Punto único: si el enmascarado vive en varios
 * sitios, tarde o temprano uno de ellos loguea el número completo.
 */
public final class Telefono {

    private Telefono() {
    }

    /**
     * Forma canónica interna: {@code +} seguido de dígitos (E.164).
     * Meta manda el {@code wa_id} sin {@code +}; aquí se le añade.
     */
    public static String normalizar(String crudo) {
        if (crudo == null) {
            return null;
        }
        String digitos = crudo.replaceAll("[^0-9]", "");
        return digitos.isEmpty() ? null : "+" + digitos;
    }

    /** Lo que exige Graph API en {@code to}: sólo dígitos, sin {@code +} ni separadores. */
    public static String paraProveedor(String e164) {
        return e164 == null ? null : e164.replaceAll("[^0-9]", "");
    }

    /**
     * {@code +51987654321} → {@code +51******321}. <b>Único formato que puede ir a un log.</b>
     * Números muy cortos se enmascaran por completo: nunca se filtra "casi todo".
     */
    public static String enmascarar(String telefono) {
        if (telefono == null || telefono.isBlank()) {
            return "(sin numero)";
        }
        if (telefono.length() <= 6) {
            return "*".repeat(telefono.length());
        }
        String inicio = telefono.substring(0, 3);
        String fin = telefono.substring(telefono.length() - 3);
        return inicio + "*".repeat(telefono.length() - 6) + fin;
    }
}
