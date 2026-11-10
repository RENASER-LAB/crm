package com.renaser.crm.renaser_crm.agentes.dominio;

import java.math.BigDecimal;

/**
 * Los umbrales de la spec 032 (D-03), configurables: la muestra mínima es de {@code muestraVisitas} visitas o
 * {@code muestraRegistros} registros; una propuesta funcionó si su cifra mejora al menos {@code mejoraMinimaPct} %.
 */
public record CriteriosDeEvidencia(int muestraVisitas, int muestraRegistros, BigDecimal mejoraMinimaPct) {

    public static final CriteriosDeEvidencia POR_DEFECTO = new CriteriosDeEvidencia(30, 10, BigDecimal.valueOf(15));

    /** Basta con alcanzar el mínimo de visitas <b>o</b> el de registros. */
    public boolean muestraSuficiente(BigDecimal visitas, BigDecimal registros) {
        return (visitas != null && visitas.compareTo(BigDecimal.valueOf(muestraVisitas)) >= 0)
                || (registros != null && registros.compareTo(BigDecimal.valueOf(muestraRegistros)) >= 0);
    }
}
