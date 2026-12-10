package com.renaser.crm.renaser_crm.difusiones.dominio;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;

/**
 * La celda opcional {@code fecha_aceptacion} de la lista: cuándo dijo la persona que sí. Es solo evidencia, así que una
 * fecha que no se entiende no rechaza la fila: se guarda tal cual (recortada). Se entienden {@code aaaa-mm-dd},
 * {@code d/m/aaaa} y el número de serie de Excel, que es como Excel guarda una fecha.
 */
public final class FechaDeAceptacion {

    private static final DateTimeFormatter DIA_MES_ANIO = DateTimeFormatter.ofPattern("d/M/uuuu").withResolverStyle(ResolverStyle.STRICT);
    private static final LocalDate ORIGEN_DE_EXCEL = LocalDate.of(1899, 12, 30);
    private static final int MAXIMO = 60;

    private FechaDeAceptacion() {
    }

    /** @return {@code aaaa-mm-dd} si se entiende; si no, el texto recortado; {@code null} si no hay nada */
    public static String normalizar(String celda) {
        if (celda == null || celda.isBlank()) {
            return null;
        }
        String texto = celda.strip();
        try {
            return LocalDate.parse(texto).toString();
        } catch (RuntimeException e) {
            // sigue con las otras formas
        }
        try {
            return LocalDateTime.parse(texto).toLocalDate().toString();
        } catch (RuntimeException e) {
            // sigue
        }
        try {
            return LocalDate.parse(texto, DIA_MES_ANIO).toString();
        } catch (RuntimeException e) {
            // sigue
        }
        try {
            BigDecimal serie = new BigDecimal(texto);
            if (serie.compareTo(BigDecimal.valueOf(1)) >= 0 && serie.compareTo(BigDecimal.valueOf(100_000)) < 0) {
                return ORIGEN_DE_EXCEL.plusDays(serie.longValue()).toString();
            }
        } catch (NumberFormatException e) {
            // no es un número
        }
        return texto.length() > MAXIMO ? texto.substring(0, MAXIMO) : texto;
    }
}
