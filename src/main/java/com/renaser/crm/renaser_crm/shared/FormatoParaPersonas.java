package com.renaser.crm.renaser_crm.shared;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Fechas y horas como las lee una persona en Perú: «sábado 26 de setiembre», «5:00 p. m.».
 * Las usan los mensajes de WhatsApp y el flyer (specs/003), que tienen que decir lo mismo.
 *
 * <p>El mes 9 es «setiembre», la forma de Perú: es la que da es-PE (CLDR, que viene con el JDK,
 * no el locale del sistema) y la que ya salía en las confirmaciones y en los flyers de UHGO. La
 * hora se arma a mano para no depender de cómo escriba cada JDK el «p. m.».
 */
public final class FormatoParaPersonas {

    private static final Locale ES_PE = Locale.forLanguageTag("es-PE");
    private static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("EEEE d", ES_PE);
    private static final DateTimeFormatter MES = DateTimeFormatter.ofPattern("MMMM", ES_PE);

    private FormatoParaPersonas() {
    }

    /** «5:00 p. m.», «9:30 a. m.», «12:00 p. m.» (mediodía), «12:15 a. m.» (madrugada). */
    public static String hora(LocalTime hora) {
        int h = hora.getHour() % 12 == 0 ? 12 : hora.getHour() % 12;
        return "%d:%02d %s".formatted(h, hora.getMinute(), hora.getHour() < 12 ? "a. m." : "p. m.");
    }

    /** «sábado 26 de setiembre», en minúscula: quien la pone al principio de una frase la capitaliza. */
    public static String fecha(LocalDate fecha) {
        return fecha.format(DIA) + " de " + fecha.format(MES);
    }

    /**
     * Varios días, cada uno con su nombre y el mes una sola vez por mes: «viernes 25, sábado 26 y
     * domingo 27 de setiembre», «miércoles 30 de setiembre y jueves 1 de octubre». Ordena y quita
     * repetidos; con un solo día es {@link #fecha}. Sin días no hay nada que decir: nunca se inventa
     * una fecha.
     *
     * @throws IllegalArgumentException si la lista no trae ninguna fecha
     */
    public static String fechas(List<LocalDate> fechas) {
        List<LocalDate> dias = fechas == null ? List.of()
                : fechas.stream().filter(Objects::nonNull).distinct().sorted().toList();
        if (dias.isEmpty()) {
            throw new IllegalArgumentException("fechas() sin ninguna fecha");
        }
        List<String> partes = new ArrayList<>(dias.size());
        for (int i = 0; i < dias.size(); i++) {
            LocalDate dia = dias.get(i);
            boolean ultimoDeSuMes = i == dias.size() - 1 || !mismoMes(dia, dias.get(i + 1));
            partes.add(ultimoDeSuMes ? fecha(dia) : dia.format(DIA));
        }
        if (partes.size() == 1) {
            return partes.getFirst();
        }
        return String.join(", ", partes.subList(0, partes.size() - 1)) + " y " + partes.getLast();
    }

    private static boolean mismoMes(LocalDate a, LocalDate b) {
        return a.getYear() == b.getYear() && a.getMonth() == b.getMonth();
    }
}
