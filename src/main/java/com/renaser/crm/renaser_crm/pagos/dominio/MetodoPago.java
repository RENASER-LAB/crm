package com.renaser.crm.renaser_crm.pagos.dominio;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Las formas en que una persona puede pagar su orden (specs/022). Todas entran por la misma pasarela y la misma cuenta
 * de cobro; solo cambia cómo se le pide el dinero.
 */
public enum MetodoPago {
    /** El enlace de pago de la pasarela (tarjeta). Es el método base: lo crea el cobro de siempre. */
    TARJETA,
    /** Yape sin enlace: la persona da su celular y el código que genera en su app, y la pasarela aprueba al instante. */
    YAPE,
    /** Un código (CIP de PagoEfectivo) que se paga desde la banca por internet, la app o un agente de cualquier banco. */
    CIP;

    /** De la columna {@code cuenta_cobro.metodos}; vacío o desconocido queda en solo tarjeta. */
    public static Set<MetodoPago> leer(String texto) {
        Set<MetodoPago> metodos = EnumSet.noneOf(MetodoPago.class);
        if (texto != null) {
            Arrays.stream(texto.split(",")).map(String::strip).filter(s -> !s.isEmpty()).forEach(s -> {
                try {
                    metodos.add(valueOf(s.toUpperCase(Locale.ROOT)));
                } catch (IllegalArgumentException desconocido) {
                    // Un método que este CRM no conoce no se ofrece.
                }
            });
        }
        if (metodos.isEmpty()) {
            metodos.add(TARJETA);
        }
        return metodos;
    }

    public static String escribir(Set<MetodoPago> metodos) {
        return metodos.stream().sorted().map(Enum::name).collect(Collectors.joining(","));
    }
}
