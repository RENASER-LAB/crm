package com.renaser.crm.renaser_crm.shared;

import java.util.List;

/**
 * Elige una redacción por persona, estable y repartida (spec 044, G9, FR-36 a FR-38). Es el mismo algoritmo que
 * {@code elegir_variante} del bot ({@code dominio/experimento.py}): los 8 primeros bytes del SHA-256 de la semilla, como entero sin signo
 * de 64 bits, módulo el número de variantes. Las dos pruebas comparten vectores fijos para que no se separen.
 *
 * <p>Pura: no toca reloj, red ni base. La semilla la arma quien llama (por ejemplo, el teléfono de la persona y el lugar del mensaje).
 */
public final class Variantes {

    private Variantes() {
    }

    /** El índice (0-based) que le toca a esta semilla entre {@code cuantas} variantes. */
    public static int indice(String semilla, int cuantas) {
        if (cuantas < 1) {
            throw new IllegalArgumentException("Tiene que haber al menos una variante.");
        }
        // Los 8 primeros bytes del SHA-256 son sus 16 primeros caracteres hexadecimales.
        long n = Long.parseUnsignedLong(Sha256.sha256(semilla).substring(0, 16), 16);
        return (int) Long.remainderUnsigned(n, cuantas);
    }

    /** La redacción de esta persona. Con una sola, esa; sin ninguna, es un error de quien arma el mensaje. */
    public static String elegir(List<String> redacciones, String semilla) {
        if (redacciones == null || redacciones.isEmpty()) {
            throw new IllegalArgumentException("No hay redacciones para elegir.");
        }
        return redacciones.get(indice(semilla, redacciones.size()));
    }
}
