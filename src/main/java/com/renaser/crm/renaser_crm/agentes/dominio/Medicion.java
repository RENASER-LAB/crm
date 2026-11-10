package com.renaser.crm.renaser_crm.agentes.dominio;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Compara una cifra antes y después de una propuesta hecha (spec 032, FR-009 y D-03). Pura: sin Spring ni base.
 *
 * <p>La línea base son las 2 semanas anteriores a la aprobación. Como el período de después puede ser de 7 o de 14 días,
 * los conteos se comparan <b>por día</b>; una tasa (cifra que termina en {@code Pct}) se compara tal cual.
 */
public final class Medicion {

    public static final int DIAS_DE_LINEA_BASE = 14;

    private Medicion() {
    }

    /**
     * @param valorAntes   por día (o la tasa); {@code null} si no hay con qué comparar
     * @param valorDespues por día (o la tasa)
     * @param mejoraPct    {@code null} si no hay con qué comparar
     */
    public record Resultado(Veredicto veredicto, BigDecimal valorAntes, BigDecimal valorDespues, BigDecimal mejoraPct) {
    }

    public static boolean esTasa(String cifra) {
        return cifra != null && cifra.endsWith("Pct");
    }

    /**
     * @param antes   la cifra en la línea base: el total de los {@value #DIAS_DE_LINEA_BASE} días (o la tasa)
     * @param despues la cifra en el período medido: el total de {@code plazoDias} días (o la tasa)
     */
    public static Resultado evaluar(String cifra, BigDecimal antes, BigDecimal despues, int plazoDias,
                                    boolean muestraSuficiente, CriteriosDeEvidencia criterios) {
        if (antes == null || despues == null) {
            return new Resultado(Veredicto.SIN_EVIDENCIA, null, null, null);
        }
        boolean tasa = esTasa(cifra);
        BigDecimal base = tasa ? antes : antes.divide(BigDecimal.valueOf(DIAS_DE_LINEA_BASE), 4, RoundingMode.HALF_UP);
        BigDecimal ahora = tasa ? despues : despues.divide(BigDecimal.valueOf(plazoDias), 4, RoundingMode.HALF_UP);
        if (base.signum() <= 0) {
            return new Resultado(Veredicto.SIN_EVIDENCIA, base, ahora, null);
        }
        BigDecimal mejora = ahora.subtract(base).multiply(BigDecimal.valueOf(100)).divide(base, 2, RoundingMode.HALF_UP);
        if (!muestraSuficiente) {
            return new Resultado(Veredicto.SIN_EVIDENCIA, base, ahora, mejora);
        }
        Veredicto v = mejora.compareTo(criterios.mejoraMinimaPct()) >= 0 ? Veredicto.FUNCIONO : Veredicto.NO_FUNCIONO;
        return new Resultado(v, base, ahora, mejora);
    }
}
