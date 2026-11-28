package com.renaser.crm.renaser_crm.experimentos.dominio;

/**
 * Cuándo una variante es «ganadora» (spec 043, FR-14, Q-B2): al menos {@value #MINIMO_POR_VARIANTE} envíos medidos en cada una, una prueba de dos
 * proporciones al 95 % de confianza (z de 1,96) <b>y</b> una diferencia de al menos 5 puntos en la tasa de avance. Pura: solo recibe conteos.
 * La diferencia se compara con enteros, sin redondeos de punto flotante.
 */
public final class Ganadora {

    public static final int MINIMO_POR_VARIANTE = 100;
    static final double Z_MINIMO = 1.96;
    /** Puntos de diferencia (en cien) entre las dos tasas. */
    static final int PUNTOS_MINIMOS = 5;

    public enum Veredicto { FALTAN_ENVIOS, SIN_DIFERENCIA, GANADORA_A, GANADORA_B }

    /** @param faltan cuántos medidos le faltan a la variante más corta para llegar al mínimo (0 si ya llegaron) */
    public record Resultado(Veredicto veredicto, int faltan) {
    }

    private Ganadora() {
    }

    public static Resultado decidir(int medidosA, int avanzaronA, int medidosB, int avanzaronB) {
        int faltan = Math.max(Math.max(MINIMO_POR_VARIANTE - medidosA, MINIMO_POR_VARIANTE - medidosB), 0);
        if (faltan > 0) return new Resultado(Veredicto.FALTAN_ENVIOS, faltan);
        // diferencia de tasas = (xa·nb − xb·na) / (na·nb); se compara contra 5/100 sin dividir
        long diferencia = (long) avanzaronA * medidosB - (long) avanzaronB * medidosA;
        long cruzado = (long) medidosA * medidosB;
        if (Math.abs(diferencia) * 100 < PUNTOS_MINIMOS * cruzado || z(medidosA, avanzaronA, medidosB, avanzaronB) < Z_MINIMO) {
            return new Resultado(Veredicto.SIN_DIFERENCIA, 0);
        }
        return new Resultado(diferencia > 0 ? Veredicto.GANADORA_A : Veredicto.GANADORA_B, 0);
    }

    /** |z| de la prueba de dos proporciones con proporción combinada; 0 si no hay variación (todos o ninguno avanzaron). */
    static double z(int na, int xa, int nb, int xb) {
        double combinada = (double) (xa + xb) / (na + nb);
        double error = Math.sqrt(combinada * (1 - combinada) * (1.0 / na + 1.0 / nb));
        if (error == 0) return 0;
        return Math.abs((double) xa / na - (double) xb / nb) / error;
    }
}
