package com.renaser.crm.renaser_crm.shared;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Detector de datos personales en un texto (correos y teléfonos): una sola definición para el Validador de los agentes y el del coach. */
public final class DatosPersonales {

    private static final Pattern CORREO = Pattern.compile("[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+");
    private static final Pattern POSIBLE_TELEFONO = Pattern.compile("\\+?\\d(?:[ .-]?\\d){8,}");
    private static final Pattern DNI = Pattern.compile("(?<![\\d])\\d{8}(?![\\d])");

    private DatosPersonales() {
    }

    public static boolean contiene(String texto) {
        if (texto == null) return false;
        if (CORREO.matcher(texto).find()) return true;
        Matcher m = POSIBLE_TELEFONO.matcher(texto);
        while (m.find()) {
            // Una fecha ISO («2026-11-02») tiene 8 dígitos y no llega; un número de teléfono tiene 9 o más.
            if (m.group().chars().filter(Character::isDigit).count() >= 9) return true;
        }
        return false;
    }

    /** Lo anterior más un número de 8 dígitos suelto (un DNI). */
    public static boolean contieneOdocumento(String texto) {
        return contiene(texto) || (texto != null && DNI.matcher(texto).find());
    }
}
