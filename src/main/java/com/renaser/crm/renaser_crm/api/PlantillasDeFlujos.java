package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.attendee.RespuestasDelBot.FlujoBorrador;
import com.renaser.crm.renaser_crm.attendee.RespuestasDelBot.PasoBorrador;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.Accion;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.Boton;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Los flujos sugeridos de un evento, armados con plantillas y sus datos reales. Es la estructura
 * que siempre se usa (qué flujos, cuántos pasos, qué botones); la IA, si contesta, solo cambia los
 * textos. Sin IA, esto se guarda tal cual.
 *
 * <p>Seis flujos, cada uno de 1 a 2 respuestas encadenadas que terminan en una llamada clara:
 * «✍️ Inscribirme», «🙋 Hablar con alguien» o «🏠 Menú». Lo que el CRM no sabe (precio, medios de
 * pago, para quién es, beneficios, testimonios, qué llevar) va como {@code [COMPLETAR …]}: el
 * borrador no se puede activar hasta que alguien lo llene.
 *
 * <p>Pura: sin base ni red. Los títulos de las entradas caben en una fila de lista de WhatsApp (24).
 */
final class PlantillasDeFlujos {

    /** Lo que se sabe del evento. Cualquiera puede venir vacío. */
    record DatosEvento(String nombre, String descripcion, String sede, String direccion, String mapsUrl,
                       List<Dia> dias, List<String> notasUbicacion, List<String> notasHorario,
                       boolean inscripcionWhatsapp) {

        DatosEvento {
            dias = dias == null ? List.of() : List.copyOf(dias);
            notasUbicacion = notasUbicacion == null ? List.of() : List.copyOf(notasUbicacion);
            notasHorario = notasHorario == null ? List.of() : List.copyOf(notasHorario);
        }
    }

    record Dia(LocalDate fecha, LocalTime inicio, LocalTime fin) {
    }

    /**
     * Un flujo con lo que la IA necesita para redactarlo: su objetivo y el de cada paso.
     *
     * @param objetivos uno por paso, en el orden de {@code flujo.pasos()}
     */
    record Plantilla(FlujoBorrador flujo, String titulo, String objetivo, List<String> objetivos) {
    }

    static final Boton INSCRIBIRME = new Boton("✍️ Inscribirme", Accion.INSCRIBIRME, null);
    static final Boton HABLAR = new Boton("🙋 Hablar con alguien", Accion.HABLAR_CON_PERSONA, null);
    static final Boton MENU = new Boton("🏠 Menú", Accion.MENU, null);
    static final Boton VER_UBICACION = new Boton("📍 Ver ubicación", Accion.UBICACION, null);

    private static final String[] DIAS = {"lunes", "martes", "miércoles", "jueves", "viernes", "sábado", "domingo"};
    private static final String[] MESES = {"enero", "febrero", "marzo", "abril", "mayo", "junio", "julio",
            "agosto", "septiembre", "octubre", "noviembre", "diciembre"};

    private PlantillasDeFlujos() {
    }

    static List<Plantilla> para(DatosEvento e) {
        String nombre = negrita(e.nombre());
        List<Plantilla> lista = new ArrayList<>();

        lista.add(new Plantilla(new FlujoBorrador("QUE_ES", List.of(
                paso("🎯 ¿De qué trata?",
                        List.of("de que trata", "de que se trata", "que es el evento", "en que consiste", "info del evento"),
                        "🎯 " + nombre + "\n" + (presente(e.descripcion()) ? e.descripcion().strip()
                                : "[COMPLETAR de qué trata el evento]")
                                + "\n\n¿Quieres saber para quién es? 👇",
                        siguiente("👉 ¿Para quién es?"), INSCRIBIRME, MENU),
                paso("👉 ¿Para quién es?",
                        List.of("para quien es", "es para mi", "quienes pueden ir", "puedo ir"),
                        "👥 " + nombre + " es para [COMPLETAR para quién es el evento]. Si te identificas, ¡te esperamos! 🙌",
                        INSCRIBIRME, HABLAR, MENU))),
                "🎯 ¿De qué trata?", "Explicar de qué trata el evento y para quién es",
                List.of("De qué trata el evento, con su descripción", "Para quién es el evento")));

        lista.add(new Plantilla(new FlujoBorrador("PRECIO", List.of(
                paso("💰 Precio y pago",
                        List.of("precio", "cuanto cuesta", "costo", "cuanto es", "cuanto sale", "es gratis"),
                        "💰 La entrada a " + nombre + " cuesta [COMPLETAR precio].\n¿Te cuento cómo pagar? 👇",
                        siguiente("💳 Cómo pagar"), INSCRIBIRME, HABLAR),
                paso("💳 Cómo pagar",
                        List.of("como pago", "medios de pago", "formas de pago", "yape", "plin", "transferencia"),
                        "💳 Puedes pagar con [COMPLETAR medios de pago]. Después de pagar, [COMPLETAR qué hacer después de pagar].",
                        INSCRIBIRME, HABLAR, MENU))),
                "💰 Precio y pago", "Decir cuánto cuesta y cómo se paga",
                List.of("El precio de la entrada", "Los medios de pago y qué hacer después de pagar")));

        String lugar = Stream.of(e.sede(), e.direccion()).filter(PlantillasDeFlujos::presente).map(String::strip)
                .distinct().collect(Collectors.joining(", "));
        String llegar = "📍 " + nombre + " es en " + (lugar.isEmpty() ? "[COMPLETAR dirección]" : lugar) + "."
                + (presente(e.mapsUrl()) ? "\nCómo llegar: " + e.mapsUrl().strip() : "")
                + e.notasUbicacion().stream().filter(PlantillasDeFlujos::presente).map(n -> "\n" + n.strip())
                        .collect(Collectors.joining());
        lista.add(new Plantilla(new FlujoBorrador("LLEGAR", List.of(
                paso("📍 Cómo llegar",
                        List.of("como llego", "como llegar", "donde queda", "direccion del evento", "referencia"),
                        llegar, VER_UBICACION, INSCRIBIRME, MENU))),
                "📍 Cómo llegar", "Decir dónde es y cómo llegar",
                List.of("La sede, la dirección y el enlace del mapa")));

        String cuando = e.dias().isEmpty() ? "[COMPLETAR fecha y hora]"
                : e.dias().stream().map(d -> "• " + diaLegible(d)).collect(Collectors.joining("\n"));
        String horario = "🗓️ " + nombre + ":\n" + cuando
                + e.notasHorario().stream().filter(PlantillasDeFlujos::presente).map(n -> "\n" + n.strip())
                        .collect(Collectors.joining())
                + "\n\n¿Te digo qué llevar? 👇";
        lista.add(new Plantilla(new FlujoBorrador("HORARIO", List.of(
                paso("🗓️ Horario y qué llevar",
                        List.of("horario", "a que hora", "que dia es", "cuando es", "fecha del evento"),
                        horario, siguiente("🎒 Qué llevar"), INSCRIBIRME, MENU),
                paso("🎒 Qué llevar",
                        List.of("que llevo", "que debo llevar", "que llevar", "hay que llevar algo"),
                        "🎒 Para " + nombre + " te recomendamos llevar [COMPLETAR qué llevar]. "
                                + "No olvides tu entrada con QR 🎟️",
                        INSCRIBIRME, HABLAR, MENU))),
                "🗓️ Horario y qué llevar", "Decir cuándo es y qué llevar",
                List.of("Los días y horas del evento", "Qué llevar el día del evento")));

        lista.add(new Plantilla(new FlujoBorrador("BENEFICIOS", List.of(
                paso("✅ Beneficios",
                        List.of("beneficios", "que gano", "vale la pena", "por que ir", "que aprendo"),
                        "✅ Esto te llevas de " + nombre + ":\n[COMPLETAR beneficios concretos del evento]",
                        siguiente("💬 Testimonios"), INSCRIBIRME, MENU),
                paso("💬 Testimonios",
                        List.of("testimonios", "opiniones", "que dicen", "como les fue"),
                        "💬 Esto dicen quienes ya vinieron:\n«[COMPLETAR testimonio]»",
                        INSCRIBIRME, HABLAR, MENU))),
                "✅ Beneficios", "Contar qué gana la persona y qué dicen quienes ya fueron",
                List.of("Los beneficios de ir", "Un testimonio de alguien que ya fue")));

        lista.add(new Plantilla(new FlujoBorrador("QUIERO_IR", List.of(
                paso("🙌 Quiero ir",
                        List.of("quiero ir", "me interesa", "quiero participar", "como me inscribo"),
                        "🙌 ¡Qué bueno que quieras venir a " + nombre + "! "
                                + (e.inscripcionWhatsapp()
                                        ? "Te inscribes aquí mismo por WhatsApp: toca «✍️ Inscribirme»."
                                        : "Toca «✍️ Inscribirme» y te paso el enlace para completar tus datos.")
                                + " Si tienes dudas, te paso con alguien del equipo.",
                        INSCRIBIRME, HABLAR, MENU))),
                "🙌 Quiero ir", "Llevar a la persona a inscribirse",
                List.of("Invitar a inscribirse y explicar cómo")));
        return List.copyOf(lista);
    }

    // ------------------------------------------------------------------ piezas

    private static PasoBorrador paso(String titulo, List<String> disparadores, String texto, Boton... botones) {
        return new PasoBorrador(titulo, disparadores, texto, List.of(botones));
    }

    /** Lleva al paso siguiente del mismo flujo (el destino se pone al guardar). */
    private static Boton siguiente(String titulo) {
        return new Boton(titulo, Accion.RESPUESTA, null);
    }

    static String diaLegible(Dia d) {
        String fecha = DIAS[d.fecha().getDayOfWeek().getValue() - 1] + " " + d.fecha().getDayOfMonth() + " de "
                + MESES[d.fecha().getMonthValue() - 1];
        if (d.inicio() != null && d.fin() != null) {
            return fecha + " de " + hora(d.inicio()) + " a " + hora(d.fin());
        }
        return d.inicio() == null ? fecha : fecha + " desde las " + hora(d.inicio());
    }

    private static String hora(LocalTime t) {
        return t.getHour() + ":" + "%02d".formatted(t.getMinute());
    }

    private static String negrita(String nombre) {
        return presente(nombre) ? "*" + nombre.strip() + "*" : "el evento";
    }

    private static boolean presente(String texto) {
        return texto != null && !texto.isBlank();
    }
}
