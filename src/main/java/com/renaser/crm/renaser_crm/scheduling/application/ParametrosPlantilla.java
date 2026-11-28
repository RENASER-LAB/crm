package com.renaser.crm.renaser_crm.scheduling.application;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import com.renaser.crm.renaser_crm.shared.FormatoParaPersonas;
import com.renaser.crm.renaser_crm.shared.ports.DiaConfig;
import com.renaser.crm.renaser_crm.shared.ports.EventConfig;
import com.renaser.crm.renaser_crm.shared.ports.Lugar;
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
 *   confirmacion_registro  {{1}} nombre  {{2}} evento  {{3}} fecha + horario
 *   recordatorio_evento    {{1}} nombre  {{2}} evento  {{3}} tiempoRestante + (día, horario)  {{4}} sede, dirección
 *   ubicacion_evento       {{1}} nombre  {{2}} evento
 *   entrada_evento         {{1}} nombre  {{2}} evento + « a las <hora>»
 *   entrada_dia            {{1}} nombre  {{2}} evento  {{3}} día y hora (specs/021)
 *   encuesta_post_evento   {{1}} nombre  {{2}} evento
 * </pre>
 *
 * <p><b>Sin plantillas nuevas.</b> Cuando cada campaña trae su fecha y su sede, el día, el horario y
 * el lugar viajan dentro de los parámetros que ya aprobó Meta: {@code {{3}}} del recordatorio dice
 * «2 horas (jueves 2 de octubre, de 17:00 a 20:00)» y {@code {{4}}} la sede de ese día con su
 * dirección. Meta rechaza un parámetro con saltos de línea, tabuladores o más de cuatro espacios
 * seguidos: todo sale por {@link #limpio(String)}.
 */
public final class ParametrosPlantilla {

    private static final Locale ES_PE = Locale.forLanguageTag("es-PE");
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm", ES_PE);

    private ParametrosPlantilla() {
    }

    public static List<String> confirmacion(MessagingContext contexto, EventConfig config) {
        return parametros(
                nombre(contexto),
                config.nombre(),
                fechaDelPrimerDia(contexto, config));
    }

    /** Sin día conocido: el primero al que está inscrita. */
    public static List<String> recordatorio(MessagingContext contexto, EventConfig config, int offsetMin) {
        return recordatorio(contexto, config, offsetMin, null);
    }

    /**
     * {@code {{3}}}: cuánto falta y, entre paréntesis, el día y su horario («2 horas (jueves 2 de
     * octubre, de 17:00 a 20:00)»). {@code {{4}}}: la sede de ese día con su dirección.
     */
    public static List<String> recordatorio(MessagingContext contexto, EventConfig config, int offsetMin,
                                            UUID diaEventoId) {
        MessagingContext.Dia dia = diaDe(contexto, diaEventoId);
        String falta = tiempoRestante(Math.abs(offsetMin));
        if (dia != null && dia.fecha() != null && dia.inicio() != null) {
            falta += " (" + FormatoParaPersonas.fecha(dia.fecha()) + ", " + horario(dia.inicio(), dia.fin()) + ")";
        }
        return parametros(
                nombre(contexto),
                config.nombre(),
                falta,
                textoSede(dia, config));
    }

    /** {@code ubicacion_evento} y {@code encuesta_post_evento}: nombre y evento. */
    public static List<String> nombreYEvento(MessagingContext contexto, EventConfig config) {
        return parametros(nombre(contexto), config.nombre());
    }

    /**
     * {@code entrada_evento}: nombre y evento, con la hora del día de esa entrada pegada al evento
     * («… · Sáb 26 a las 5:00 p. m.»). La plantilla aprobada no tiene un {@code {{3}}} para la hora
     * y pedir otra a Meta tarda; así sale ya. Sin día conocido, el evento solo, como antes.
     */
    public static List<String> entrada(MessagingContext contexto, EventConfig config, UUID diaEventoId) {
        MessagingContext.Dia dia = diaDe(contexto, diaEventoId);
        String evento = dia == null || dia.inicio() == null
                ? config.nombre()
                : config.nombre() + " a las " + horaLegible(dia.inicio());
        return parametros(nombre(contexto), evento);
    }

    /**
     * {@code entrada_dia} (specs/021): nombre, evento y el día con su hora («Jueves 30 de octubre, 6:00 p. m.»).
     * Lleva el día aparte y no pegado al evento: la plantilla pregunta «¿vienes?» por ese día.
     */
    public static List<String> entradaDia(MessagingContext contexto, EventConfig config, UUID diaEventoId) {
        MessagingContext.Dia dia = diaDe(contexto, diaEventoId);
        if (dia == null || dia.fecha() == null || dia.inicio() == null) {
            throw new EnvioEjecutor.DatosInsuficientes("entrada_dia sin el día " + diaEventoId);
        }
        return parametros(nombre(contexto), config.nombre(),
                capitalizar(FormatoParaPersonas.fecha(dia.fecha())) + ", " + horaLegible(dia.inicio()));
    }

    /** El día de esa fila; si no se conoce, el primero al que la persona está inscrita. */
    static MessagingContext.Dia diaDe(MessagingContext contexto, UUID diaEventoId) {
        if (contexto.dias() == null) {
            return null;
        }
        return contexto.dias().stream()
                .filter(d -> d.id() != null && d.id().equals(diaEventoId))
                .findFirst()
                .orElseGet(() -> primerDiaInscrito(contexto));
    }

    /**
     * Meta rechaza (#132000) un parámetro con saltos de línea, tabuladores o más de cuatro
     * espacios seguidos. Una dirección pegada desde otro sitio los trae a menudo.
     */
    static String limpio(String texto) {
        if (texto == null) {
            return "";
        }
        return texto.replaceAll("[\\r\\n\\t]+", " ").replaceAll(" {2,}", " ").strip();
    }

    private static List<String> parametros(String... valores) {
        return java.util.Arrays.stream(valores).map(ParametrosPlantilla::limpio).toList();
    }

    /** «de 17:00 a 20:00»; sin fin conocido, «a las 17:00». */
    private static String horario(LocalTime inicio, LocalTime fin) {
        return fin == null || !fin.isAfter(inicio)
                ? "a las " + inicio.format(HORA)
                : "de %s a %s".formatted(inicio.format(HORA), fin.format(HORA));
    }

    /** «5:00 p. m.», «9:30 a. m.»: vive en {@link FormatoParaPersonas#hora}, que comparte con el flyer. */
    static String horaLegible(LocalTime hora) {
        return FormatoParaPersonas.hora(hora);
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
            return fechaYHora(dia.fecha(), dia.inicio(), dia.fin());
        }
        return config.dias().stream()
                .min(Comparator.comparing(DiaConfig::fecha).thenComparing(DiaConfig::inicio))
                .map(d -> fechaYHora(d.fecha(), d.inicio(), d.fin()))
                .orElseThrow(() -> new EnvioEjecutor.DatosInsuficientes(
                        "confirmacion sin ninguna fecha para " + config.slug()));
    }

    /** «Jueves 2 de octubre de 17:00 a 20:00». */
    private static String fechaYHora(LocalDate fecha, LocalTime inicio, LocalTime fin) {
        return "%s %s".formatted(capitalizar(FormatoParaPersonas.fecha(fecha)), horario(inicio, fin));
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

    /**
     * La sede de ese día con su dirección («Auditorio Umacollo, Av. Belaúnde 117»). El lugar del día
     * ya viene resuelto (el suyo o el del evento); sin él, la sede de la configuración.
     */
    private static String textoSede(MessagingContext.Dia dia, EventConfig config) {
        Lugar lugar = dia == null ? null : dia.lugar();
        if (lugar != null && lugar.tieneEnlaceVirtual()) {
            // Spec 039: con enlace, solo virtual («la sesión en línea: …») o mixta («sede, o en línea: …»). El valor
            // se arma al enviar: un cambio de enlace llega a todo recordatorio que aún no salió.
            String enlace = lugar.enlaceVirtual().strip();
            return lugar.conocido() ? lugar.texto() + ", o en línea: " + enlace : "la sesión en línea: " + enlace;
        }
        if (lugar != null && lugar.conocido()) {
            return lugar.texto();
        }
        return config.sede() == null || config.sede().isBlank() ? "la sede del evento" : config.sede();
    }

    private static String capitalizar(String texto) {
        if (texto == null || texto.isEmpty()) {
            return texto;
        }
        return texto.substring(0, 1).toUpperCase(ES_PE) + texto.substring(1);
    }
}
