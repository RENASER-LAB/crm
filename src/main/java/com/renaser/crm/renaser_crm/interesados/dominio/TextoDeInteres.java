package com.renaser.crm.renaser_crm.interesados.dominio;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Cómo se dice, en el español de Perú, lo que se le ofrece a la persona: sus eventos juntados con «o», el día como
 * «sáb 15/11 18:00» y el precio como «S/ 30.00». La plantilla y el mensaje normal usan estas mismas palabras.
 */
public final class TextoDeInteres {

    public static final String PLANTILLA_EVENTOS = "interes_evento";
    public static final String PLANTILLA_DIA = "interes_evento_dia";
    /** Cuántos nombres caben antes de decir «N eventos más». */
    static final int NOMBRES_MAXIMOS = 3;
    private static final String[] DIAS = {"lun", "mar", "mié", "jue", "vie", "sáb", "dom"};

    /** Lo que sale: la plantilla con sus variables y el mismo texto como mensaje normal. */
    public record Texto(String plantilla, Map<String, String> variables, String normal) {
    }

    private TextoDeInteres() {
    }

    /** «Ana Pérez» → «Ana». Sin saltos de línea ni tabulaciones, que Meta no admite en una variable. */
    public static String primerNombre(String nombre) {
        String limpio = limpio(nombre);
        int espacio = limpio.indexOf(' ');
        return espacio < 0 ? limpio : limpio.substring(0, espacio);
    }

    /** «A», «A o B», «A, B o C» y, con más de tres, «A, B o 2 eventos más». */
    public static String nombres(List<String> eventos) {
        List<String> n = eventos.stream().map(TextoDeInteres::limpio).toList();
        if (n.size() <= 1) {
            return n.isEmpty() ? "" : n.getFirst();
        }
        if (n.size() <= NOMBRES_MAXIMOS) {
            return String.join(", ", n.subList(0, n.size() - 1)) + " o " + n.getLast();
        }
        int resto = n.size() - (NOMBRES_MAXIMOS - 1);
        return String.join(", ", n.subList(0, NOMBRES_MAXIMOS - 1)) + " o " + resto + " eventos más";
    }

    /** «sáb 15/11 18:00». */
    public static String dia(LocalDateTime inicio) {
        return "%s %02d/%02d %02d:%02d".formatted(DIAS[inicio.getDayOfWeek().getValue() - 1], inicio.getDayOfMonth(),
                inicio.getMonthValue(), inicio.getHour(), inicio.getMinute());
    }

    /** «S/ 30.00»; otra moneda lleva su código. Nulo si el evento es gratuito. */
    public static String precio(BigDecimal monto, String moneda) {
        if (monto == null) {
            return null;
        }
        String cifra = monto.setScale(2, RoundingMode.HALF_UP).toPlainString();
        return moneda == null || moneda.isBlank() || "PEN".equalsIgnoreCase(moneda) ? "S/ " + cifra
                : moneda.toUpperCase() + " " + cifra;
    }

    /**
     * La plantilla del día solo cuando hay un único evento y está en la etapa {@link Etapa#DIA} con día que decir; en
     * cualquier otro caso, la de la lista de eventos.
     */
    public static Texto armar(String nombre, List<Evento> eventos) {
        String saludo = primerNombre(nombre);
        if (eventos.size() == 1 && eventos.getFirst().etapa() == Etapa.DIA && eventos.getFirst().dia() != null) {
            Evento e = eventos.getFirst();
            String normal = "Hola %s 👋 Vimos que elegiste *%s* (%s). ¿Te ayudo a terminar tu inscripción?"
                    .formatted(saludo, limpio(e.nombre()), e.dia());
            return new Texto(PLANTILLA_DIA, Map.of("1", saludo, "2", limpio(e.nombre()), "3", e.dia()), normal);
        }
        List<String> nombres = new ArrayList<>();
        eventos.forEach(e -> nombres.add(e.nombre()));
        String lista = nombres(nombres);
        String normal = "Hola %s 👋 ¿Te interesa *%s*? ¿Te ayudo a inscribirte?".formatted(saludo, lista);
        return new Texto(PLANTILLA_EVENTOS, Map.of("1", saludo, "2", lista), normal);
    }

    /** Lo que el texto necesita de cada evento. */
    public record Evento(String nombre, Etapa etapa, String dia) {
    }

    private static String limpio(String texto) {
        return texto == null ? "" : texto.replaceAll("\\s+", " ").trim();
    }
}
