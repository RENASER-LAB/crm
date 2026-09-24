package com.renaser.crm.renaser_crm.agentclient.application;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.renaser.crm.renaser_crm.shared.ports.EventoInfoSource;
import com.renaser.crm.renaser_crm.shared.ports.ProximosEventosSource.Dia;
import com.renaser.crm.renaser_crm.shared.ports.ProximosEventosSource.EventoProximo;

/**
 * Todo lo que escribe el menú del bot. Mismo tono que {@code agent-service/.../responses.py}: se
 * habla por el primer nombre, el evento en <i>negrita</i> de WhatsApp, pocos emojis y, cuando sirve,
 * qué pasa después.
 *
 * <p>Solo con datos del CRM: si falta la dirección no se inventa, se dice que aún no está.
 */
final class TextosBot {

    static final String VER_OPCIONES = "Ver opciones";
    static final String VER_EVENTOS = "Ver eventos";
    static final String BOTON_INSCRIBIRME = "✍️ Inscribirme";
    static final String BOTON_UBICACION = "📍 Ubicación";
    static final String BOTON_MENU = "🏠 Menú";
    static final String BOTON_PROXIMOS = "📅 Próximos eventos";
    static final String BOTON_PERSONA = "🙋 Hablar con alguien";
    /** Va pegado al cuerpo de una lista: WhatsApp pide elegir y además pulsar «Enviar». */
    static final String COMO_ELEGIR = "\n\nToca *Ver eventos*, elige uno y pulsa *Enviar*.";

    /**
     * Cuerpo de una lista con la instrucción de cómo usarla. En producción (24 sep) la gente abría
     * la lista y no sabía que además había que pulsar «Enviar».
     */
    static String conComoElegir(String cuerpo) {
        return cuerpo + "\n\nToca *" + VER_OPCIONES + "*, elige una y pulsa *Enviar*.";
    }
    static final String PARAR = "Entendido 🙏 Si ya no quieres recibir mensajes de RENASER, escribe *BAJA* y "
            + "no te escribiremos más. Si prefieres hablar con una persona del equipo, toca el botón 👇";

    static final String PROXIMOS = "📅 Estos son nuestros próximos eventos. Elige uno y te cuento los detalles 👇";
    static final String A_CUAL_INSCRIBIRTE = "✍️ ¿A qué evento te quieres inscribir? Elige uno 👇";
    static final String SIN_EVENTOS = "📅 Por ahora no tenemos eventos próximos publicados. "
            + "Escríbenos más adelante y te contamos 🙌";
    static final String SIN_EVENTO_UBICACION = "📍 Cuéntame de qué evento: elige uno en «Próximos eventos» "
            + "y te digo dónde es 🙂";
    static final String SIN_EVENTO_HORARIO = "🗓️ Cuéntame de qué evento: elige uno en «Próximos eventos» "
            + "y te digo cuándo es 🙂";
    /** Tras la tarjeta de un evento con flujos: la lista se abre con «Ver opciones». */
    static final String QUE_QUIERES_SABER = "¿Qué quieres saber? Elige una opción 👇";
    /** Tras una respuesta con IA: de vuelta a los flujos. */
    static final String ALGO_MAS = "¿Te ayudo con algo más? 👇";
    /** Tras dos «no te entendí» seguidos, antes del texto de respaldo. */
    static final String MIENTRAS_TANTO = "🤔 No estoy seguro de haberte entendido. Mientras alguien del equipo "
            + "te responde, quizá encuentres aquí lo que buscas 👇";
    /** Estrella del evento destacado en el menú. */
    static final String DESTACADO = "⭐ ";
    static final String NO_INSCRITO = "🙈 No te encuentro inscrito todavía con este número. "
            + "Mira los próximos eventos y te ayudo a inscribirte 👇";

    private static final String[] DIAS = {"lunes", "martes", "miércoles", "jueves", "viernes", "sábado", "domingo"};
    private static final String[] MESES = {"enero", "febrero", "marzo", "abril", "mayo", "junio", "julio",
            "agosto", "septiembre", "octubre", "noviembre", "diciembre"};
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("H:mm");

    private TextosBot() {
    }

    /** {@code {nombre}} es « María» si se sabe y nada si no: «¡Hola{nombre}!» queda bien de las dos formas. */
    static String conNombre(String texto, String primerNombre) {
        if (texto == null) {
            return null;
        }
        return texto.replace("{nombre}", primerNombre == null ? "" : " " + primerNombre);
    }

    static String fechaLegible(LocalDate fecha) {
        return DIAS[fecha.getDayOfWeek().getValue() - 1] + " " + fecha.getDayOfMonth() + " de "
                + MESES[fecha.getMonthValue() - 1];
    }

    /** Para la descripción de una fila de la lista: «sábado 27 de septiembre · 9:00». */
    static String cuando(Dia dia) {
        return dia.inicio() == null ? fechaLegible(dia.fecha())
                : fechaLegible(dia.fecha()) + " · " + hora(dia.inicio());
    }

    static String diaLegible(Dia dia) {
        String fecha = fechaLegible(dia.fecha());
        if (dia.inicio() != null && dia.fin() != null) {
            return fecha + " de " + hora(dia.inicio()) + " a " + hora(dia.fin());
        }
        return dia.inicio() == null ? fecha : fecha + " desde las " + hora(dia.inicio());
    }

    static String tarjeta(EventoProximo evento) {
        Dia primero = evento.primerDia().orElseThrow();
        int otros = evento.dias().size() - 1;
        StringBuilder texto = new StringBuilder(negrita(evento.nombre()))
                .append("\n🗓️ ").append(diaLegible(primero));
        if (otros > 0) {
            texto.append(otros == 1 ? " (y 1 día más)" : " (y " + otros + " días más)");
        }
        if (presente(evento.sede())) {
            texto.append("\n📍 ").append(evento.sede().strip());
        }
        return texto.toString();
    }

    /** Sin dirección ni horario a propósito: con ellos alguien podría ir y no encontrar nada. */
    static String yaPaso(EventoProximo evento, String primerNombre) {
        String fue = evento.ultimoDia() == null ? "" : " (fue el " + fechaLegible(evento.ultimoDia()) + ")";
        String cola = negrita(evento.nombre()) + " ya pasó" + fue
                + ". Si quieres venir a una próxima sesión, mira los próximos eventos 👇";
        return primerNombre == null ? cola : primerNombre + ", " + cola;
    }

    static String enlaceInscripcion(EventoProximo evento, String baseEntrada) {
        String ruta = "/pase?evento=" + evento.slug();
        if (baseEntrada == null || baseEntrada.isBlank()) {
            return "✍️ Para inscribirte a " + negrita(evento.nombre())
                    + " entra a nuestra página de inscripción (" + ruta + ") y completa tus datos 🙌";
        }
        return "✍️ Para inscribirte a " + negrita(evento.nombre()) + " entra aquí y completa tus datos 🙌\n"
                + baseEntrada + ruta;
    }

    static boolean daElLugar(EventoProximo evento, EventoInfoSource.InfoEvento info) {
        return !lugar(evento, info).isEmpty() || (info != null && presente(info.mapsUrl()));
    }

    static String ubicacion(EventoProximo evento, EventoInfoSource.InfoEvento info, String primerNombre) {
        String lugar = lugar(evento, info);
        List<String> notas = notas(info, "UBICACION");
        String mapa = info != null && presente(info.mapsUrl()) ? "Cómo llegar: " + info.mapsUrl().strip() : null;
        String base;
        if (!lugar.isEmpty()) {
            base = conNombreAlInicio("📍 ", primerNombre, negrita(evento.nombre()) + " es en " + lugar + ".");
        } else if (mapa != null || !notas.isEmpty()) {
            base = conNombreAlInicio("📍 ", primerNombre, "así llegas a " + negrita(evento.nombre()) + ":");
        } else {
            return "📍 Todavía estamos confirmando el lugar de " + negrita(evento.nombre())
                    + ". Pregúntame otra vez en unos días 🙏";
        }
        return unir(Stream.concat(Stream.of(base, mapa), notas.stream()));
    }

    static String horario(EventoProximo evento, EventoInfoSource.InfoEvento info, String primerNombre) {
        List<Dia> dias = evento.dias();
        String frase = dias.size() == 1
                ? negrita(evento.nombre()) + " es el " + diaLegible(dias.get(0)) + "."
                : negrita(evento.nombre()) + " tiene estos días:\n"
                        + dias.stream().map(d -> "• " + diaLegible(d)).collect(Collectors.joining("\n"));
        return unir(Stream.concat(Stream.of(conNombreAlInicio("🗓️ ", primerNombre, frase)),
                notas(info, "HORARIO").stream()));
    }

    static String entradaEnCamino(String primerNombre) {
        String saludo = primerNombre == null ? "¡Claro! " : "¡Claro, " + primerNombre + "! ";
        return saludo + "Te mando tu entrada 🎟️ Si tu inscripción sigue activa, en unos minutos te llega por aquí.";
    }

    // ------------------------------------------------------------------ piezas

    private static String conNombreAlInicio(String emoji, String primerNombre, String frase) {
        if (primerNombre == null) {
            return emoji + Character.toUpperCase(frase.charAt(0)) + frase.substring(1);
        }
        return emoji + primerNombre + ", " + frase;
    }

    private static String lugar(EventoProximo evento, EventoInfoSource.InfoEvento info) {
        return Stream.of(evento.sede(), info == null ? null : info.direccion())
                .filter(TextosBot::presente)
                .map(String::strip)
                .distinct()
                .collect(Collectors.joining(", "));
    }

    private static List<String> notas(EventoInfoSource.InfoEvento info, String tipo) {
        if (info == null) {
            return List.of();
        }
        return info.notas().stream()
                .filter(n -> tipo.equals(n.tipo()) && presente(n.texto()))
                .map(n -> n.texto().strip())
                .toList();
    }

    private static String unir(Stream<String> piezas) {
        return piezas.filter(TextosBot::presente).collect(Collectors.joining("\n"));
    }

    private static String negrita(String nombre) {
        return presente(nombre) ? "*" + nombre.strip() + "*" : "el evento";
    }

    private static String hora(LocalTime hora) {
        return HORA.format(hora);
    }

    private static boolean presente(String texto) {
        return texto != null && !texto.isBlank();
    }
}
