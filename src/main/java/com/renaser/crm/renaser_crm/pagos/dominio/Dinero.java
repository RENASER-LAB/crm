package com.renaser.crm.renaser_crm.pagos.dominio;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;
import java.util.Objects;

/**
 * Un monto con su moneda. Siempre {@link BigDecimal} con <b>exactamente dos decimales</b>: lo que no entra en
 * dos decimales se rechaza, nunca se redondea en silencio (un S/ 30.005 es un error de quien lo escribió, no
 * algo que el sistema deba «arreglar»). Dos montos solo se comparan en la misma moneda.
 */
public record Dinero(BigDecimal monto, Currency moneda) {

    public static final Currency SOLES = Currency.getInstance("PEN");

    public Dinero {
        Objects.requireNonNull(monto, "monto");
        Objects.requireNonNull(moneda, "moneda");
        if (monto.signum() <= 0) {
            throw new IllegalArgumentException("El monto tiene que ser mayor que cero: " + monto.toPlainString());
        }
        try {
            monto = monto.setScale(2, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException masDeDosDecimales) {
            throw new IllegalArgumentException("El monto va con hasta dos decimales: " + monto.toPlainString(),
                    masDeDosDecimales);
        }
    }

    public static Dinero de(String monto, String moneda) {
        return new Dinero(new BigDecimal(monto), Currency.getInstance(moneda));
    }

    public static Dinero soles(String monto) {
        return new Dinero(new BigDecimal(monto), SOLES);
    }

    public boolean mismaMoneda(Dinero otro) {
        return moneda.equals(otro.moneda);
    }

    @Override
    public String toString() {
        return moneda.getCurrencyCode() + " " + monto.toPlainString();
    }
}
