package com.renaser.crm.renaser_crm.shared;

import org.springframework.stereotype.Component;

/**
 * Normalización a E.164 con Perú por defecto. Escrito a mano a propósito: la alternativa
 * (libphonenumber) son 10 MB de metadatos para un caso de uso de un país.
 *
 * <p>Vive en {@code shared} porque lo necesitan {@code intake}, {@code consent} (bajas por
 * teléfono) y {@code policy} (el gate recibe teléfonos de P1 sin normalizar).
 *
 * <p>Reglas:
 * <ul>
 *   <li>se ignoran espacios, guiones, paréntesis y puntos;</li>
 *   <li>prefijo internacional {@code +} o {@code 00}: si el país es 51 se valida como peruano, si
 *       no se deja pasar tal cual;</li>
 *   <li>ceros iniciales de marcación nacional se descartan;</li>
 *   <li>9 dígitos que empiezan en 9 ⇒ celular {@code +51XXXXXXXXX};</li>
 *   <li>8 dígitos ⇒ fijo peruano {@code +51XXXXXXXX}.</li>
 * </ul>
 */
@Component
public class TelefonoNormalizador {

    private static final String PERU = "51";
    private static final int MIN_INTERNACIONAL = 8;
    private static final int MAX_INTERNACIONAL = 15;

    public String normalizar(String crudo) {
        if (crudo == null || crudo.isBlank()) {
            throw new TelefonoInvalidoException("El teléfono es obligatorio");
        }
        String limpio = crudo.trim();
        String digitos = limpio.replaceAll("\\D", "");
        if (digitos.isEmpty()) {
            throw new TelefonoInvalidoException("El teléfono no tiene dígitos: " + crudo);
        }

        boolean internacional = limpio.startsWith("+");
        if (digitos.startsWith("00")) {
            digitos = digitos.substring(2);
            internacional = true;
        }
        if (digitos.isEmpty()) {
            throw new TelefonoInvalidoException("El teléfono no tiene dígitos: " + crudo);
        }

        if (internacional) {
            return digitos.startsWith(PERU)
                    ? peruano(digitos.substring(PERU.length()), crudo)
                    : internacional(digitos, crudo);
        }

        String nacional = sinCerosIniciales(digitos);
        if (nacional.startsWith(PERU) && (nacional.length() == 11 || nacional.length() == 10)) {
            return peruano(nacional.substring(PERU.length()), crudo);
        }
        return peruano(nacional, crudo);
    }

    private String peruano(String nacional, String crudo) {
        String n = sinCerosIniciales(nacional);
        if (n.length() == 9 && n.startsWith("9")) {
            return "+" + PERU + n;
        }
        if (n.length() == 8 && !n.startsWith("9")) {
            return "+" + PERU + n;
        }
        throw new TelefonoInvalidoException(
                "Teléfono peruano inválido (se esperan 9 dígitos empezando en 9): " + crudo);
    }

    private String internacional(String digitos, String crudo) {
        if (digitos.length() < MIN_INTERNACIONAL || digitos.length() > MAX_INTERNACIONAL) {
            throw new TelefonoInvalidoException("Teléfono internacional inválido: " + crudo);
        }
        return "+" + digitos;
    }

    private String sinCerosIniciales(String digitos) {
        int i = 0;
        while (i < digitos.length() - 1 && digitos.charAt(i) == '0') {
            i++;
        }
        return digitos.substring(i);
    }
}
