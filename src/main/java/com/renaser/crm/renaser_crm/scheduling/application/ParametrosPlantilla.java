package com.renaser.crm.renaser_crm.scheduling.application;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import com.renaser.crm.renaser_crm.shared.ports.DiaConfig;
import com.renaser.crm.renaser_crm.shared.ports.EventConfig;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContext;

/**
 * Construcción de los parámetros de cada plantilla, en el orden exacto de
 * {@code contracts/templates.md}.
 *
 * <p>Un solo sitio para las cinco plantillas. Si el orden se arma en cada llamada, tarde o
 * temprano una manda la sede donde va el nombre y el mensaje sale al revés delante de un
 * cliente.
 *
 * <pre>
 *   confirmacion_registro  {{1}} nombre  {{2}} evento  {{3}} fecha
 *   recordatorio_evento    {{1}} nombre  {{2}} evento  {{3}} tiempoRestante  {{4}} sede
 *   ubicacion_evento       {{1}} nombre  {{2}} evento
 *   entrada_evento         {{1}} nombre  {{2}} evento + « a las <hora>»
 *   encuesta_post_evento   {{1}} nombre  {{2}} evento
 * </pre>
 */
public final class ParametrosPlantilla {

    private static final Locale ES_PE = Locale.forLanguageTag("es-PE");
    private static final DateTimeFormatter FECHA_LARGA =
            DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", ES_PE);
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm", ES_PE);

    private ParametrosPlantilla() {
    }

    public static List<String> confirmacion(MessagingContext contexto, EventConfig config) {
        return List.of(
                nombre(contexto),
                config.nombre(),
                fechaDelPrimerDia(contexto, config));
    }

    public static List<String> recordatorio(MessagingContext contexto, EventConfig config, int offsetMin) {
        return List.of(
                nombre(contexto),
                config.nombre(),
                tiempoRestante(Math.abs(offsetMin)),
                textoSede(config));
    }

    /** {@code ubicacion_evento} y {@code encuesta_post_evento}: nombre y evento. */
    public static List<String> nombreYEvento(MessagingContext contexto, EventConfig config) {
        return List.of(nombre(contexto), config.nombre());
    }

    /**
     * {@code entrada_evento}: nombre y evento, con la hora del día de esa entrada pegada al evento
     * («… · Sáb 26 a las 5:00 p. m.»). La plantilla aprobada no tiene un {@code {{3}}} para la hora
     * y pedir otra a Meta tarda; así sale ya. Sin día conocido, el evento solo, como antes.
     */
    public static List<String> entrada(MessagingContext contexto, EventConfig config, UUID diaEventoId) {
        MessagingContext.Dia dia = contexto.dias() == null ? null : contexto.dias().stream()
                .filter(d -> d.id().equals(diaEventoId))
                .findFirst()
                .orElseGet(() -> primerDiaInscrito(contexto));
        String evento = dia == null || dia.inicio() == null
                ? config.nombre()
                : config.nombre() + " a las " + horaLegible(dia.inicio());
        return List.of(nombre(contexto), evento);
    }

    /** «5:00 p. m.», «9:30 a. m.»: como se dice en Perú, sin depender del locale de la JVM. */
    static String horaLegible(LocalTime hora) {
        int h = hora.getHour() % 12 == 0 ? 12 : hora.getHour() % 12;
        return "%d:%02d %s".formatted(h, hora.getMinute(), hora.getHour() < 12 ? "a. m." : "p. m.");
    }

    /** «2 horas», «1 hora», «30 minutos», «4 minutos». Sin decimales ni jerga. */
    static String tiempoRestante(int minutos) {
        if (minutos < 60) {
            return minutos + (minutos == 1 ? " minuto" : " minutos");
        }
        int horas = minutos / 60;
        int resto = minutos % 60;
        String texto = horas + (horas == 1 ? " hora" : " horas");
        if (resto > 0) {
            texto += " y " + resto + (resto == 1 ? " minuto" : " minutos");
        }
        return texto;
    }

    /**
     * Fecha del primer día al que la persona está inscrita; si la inscripción no dice nada, el
     * primer día del evento según P2 y, en último caso, según el vault.
     *
     * <p><b>Nunca se inventa una fecha.</b> Sin ninguna, el envío falla con motivo en vez de salir
     * como «tu inscripción a RENASER DIRIGE del RENASER DIRIGE», que es lo que pasaba cuando aquí se
     * devolvía el nombre del evento.
     */
    private static String fechaDelPrimerDia(MessagingContext contexto, EventConfig config) {
        MessagingContext.Dia dia = primerDiaInscrito(contexto);
        if (dia != null) {
            return fechaYHora(dia.fecha(), dia.inicio());
        }
        return config.dias().stream()
                .min(Comparator.comparing(DiaConfig::fecha).thenComparing(DiaConfig::inicio))
                .map(d -> fechaYHora(d.fecha(), d.inicio()))
                .orElseThrow(() -> new EnvioEjecutor.DatosInsuficientes(
                        "confirmacion sin ninguna fecha para " + config.slug()));
    }

    private static String fechaYHora(LocalDate fecha, LocalTime inicio) {
        return "%s a las %s".formatted(capitalizar(fecha.format(FECHA_LARGA)), inicio.format(HORA));
    }

    /**
     * Primer día al que la persona está inscrita; si la inscripción no dice nada, el primero del
     * evento. Los días salen del contexto de P2, que es quien tiene sus ids y sus horas.
     */
    private static MessagingContext.Dia primerDiaInscrito(MessagingContext contexto) {
        if (contexto.dias() == null || contexto.dias().isEmpty()) {
            return null;
        }
        List<UUID> inscritos = contexto.inscripcion() == null ? null : contexto.inscripcion().dias();
        if (inscritos != null && !inscritos.isEmpty()) {
            MessagingContext.Dia dia = contexto.dias().stream()
                    .filter(d -> inscritos.contains(d.id()))
                    .min(ParametrosPlantilla::porFechaYHora)
                    .orElse(null);
            if (dia != null) {
                return dia;
            }
        }
        return contexto.dias().stream().min(ParametrosPlantilla::porFechaYHora).orElse(null);
    }

    private static int porFechaYHora(MessagingContext.Dia a, MessagingContext.Dia b) {
        LocalDate fechaA = a.fecha();
        LocalDate fechaB = b.fecha();
        int comparacion = fechaA.compareTo(fechaB);
        if (comparacion != 0) {
            return comparacion;
        }
        LocalTime horaA = a.inicio();
        LocalTime horaB = b.inicio();
        return horaA.compareTo(horaB);
    }

    private static String nombre(MessagingContext contexto) {
        return contexto.nombre() == null || contexto.nombre().isBlank() ? "Hola" : contexto.nombre();
    }

    private static String textoSede(EventConfig config) {
        return config.sede() == null || config.sede().isBlank() ? "la sede del evento" : config.sede();
    }

    private static String capitalizar(String texto) {
        if (texto == null || texto.isEmpty()) {
            return texto;
        }
        return texto.substring(0, 1).toUpperCase(ES_PE) + texto.substring(1);
    }
}
