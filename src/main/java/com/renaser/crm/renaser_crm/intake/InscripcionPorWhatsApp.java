package com.renaser.crm.renaser_crm.intake;

import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.LugarDeDia;
import com.renaser.crm.renaser_crm.shared.ports.Lugar;
import com.renaser.crm.renaser_crm.attendee.DiaEventoRepository;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.attendee.EventoRepository;
import com.renaser.crm.renaser_crm.attendee.InscripcionDia;
import com.renaser.crm.renaser_crm.attendee.InscripcionDiaRepository;
import com.renaser.crm.renaser_crm.consent.ConsentimientoRepository;
import com.renaser.crm.renaser_crm.shared.TelefonoInvalidoException;
import com.renaser.crm.renaser_crm.shared.TelefonoNormalizador;
import com.renaser.crm.renaser_crm.shared.dto.CanalOrigen;
import com.renaser.crm.renaser_crm.shared.dto.CodigoError;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.events.AsistenteConfirmo;
import com.renaser.crm.renaser_crm.shared.ports.InscripcionPorChat;
import com.renaser.crm.renaser_crm.shared.ports.InteresadosSink;
import com.renaser.crm.renaser_crm.shared.ports.InteresadosSink.Temperatura;
import com.renaser.crm.renaser_crm.shared.ports.OrigenDelContacto;
import com.renaser.crm.renaser_crm.shared.ports.OrigenDelContacto.Origen;
import com.renaser.crm.renaser_crm.ticketing.TicketService;
import java.text.Normalizer;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sacar la entrada por WhatsApp.
 *
 * <p>El admin comparte {@code wa.me/<bot>?text=Hola, quiero mi entrada (slug)}. La persona lo
 * pulsa, escribe, y:
 * <ul>
 *   <li><b>ya inscrita</b> en ese evento → saludo y su QR otra vez;</li>
 *   <li><b>conocida</b> (se inscribió a otro evento y aceptó) → queda inscrita y recibe el QR;</li>
 *   <li><b>nueva</b> → se le pide el nombre, luego «SÍ, ACEPTO» con el enlace a la política de
 *       privacidad, y solo entonces se la inscribe y recibe el QR.</li>
 * </ul>
 *
 * <p>Es opcional por evento: solo atiende el enlace de un evento con
 * {@code inscripcion_whatsapp} activado en la consola. Los demás siguen como siempre.
 *
 * <p>La inscripción es la misma de la landing ({@link IntakeService#registrar}): mismas reglas
 * de consentimiento, supresión y cierre, y la persona aparece en el CRM igual que las demás.
 *
 * <p>Mientras no termina, la persona queda como <b>interesada</b> ({@link InteresadosSink}):
 * tibia al empezar, caliente al dar su nombre. Al inscribirse se convierte sola (lo escucha
 * {@code attendee}); si dice «NO», se borra, porque le dijimos que no guardábamos sus datos.
 *
 * <p><b>Desde una campaña (V17).</b> Si el bot sabe de qué campaña viene la persona
 * ({@link #atender(String, String, Origen)}), la inscripción a medias guarda la campaña, la variante
 * y el día en {@code inscripcion_chat}, y al terminar el registro lleva el código de la campaña o
 * variante ({@code SolicitudIntake.campana}) y ese día: la atribución la hace el mismo intake que la
 * landing, con {@code canal} WhatsApp. Sin origen, todo es exactamente como antes.
 */
@Service
public class InscripcionPorWhatsApp implements InscripcionPorChat {

    private static final Logger log = LoggerFactory.getLogger(InscripcionPorWhatsApp.class);

    /** El mismo texto que acepta quien se inscribe en la landing ({@code pase-page.ts}). */
    public static final String CONSENTIMIENTO_VERSION = "2026-09-v1";
    public static final String CONSENTIMIENTO_TEXTO =
            "Autorizo a RENASER a enviarme por WhatsApp y correo mi entrada, los recordatorios y la "
                    + "información de esta sesión. Puedo pedir la baja en cualquier momento respondiendo BAJA.";

    /** {@code (renaser-alto-rendimiento-26)} tal cual lo pone el enlace, o el slug suelto. */
    private static final Pattern ENTRE_PARENTESIS = Pattern.compile("\\(([a-z0-9]+(?:-[a-z0-9]+)*)\\)");
    private static final Pattern SLUG_SUELTO = Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+)+");
    private static final Pattern NOMBRE = Pattern.compile("[\\p{L}][\\p{L} .'-]{1,79}");
    private static final Locale ES = Locale.forLanguageTag("es-PE");
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", ES);
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("h:mm a", ES);

    private final IntakeService intake;
    private final InscripcionChatRepository pendientes;
    private final EventoRepository eventos;
    private final DiaEventoRepository dias;
    private final AsistenteRepository asistentes;
    private final InscripcionDiaRepository inscripciones;
    private final ConsentimientoRepository consentimientos;
    private final TicketService tickets;
    private final InteresadosSink interesados;
    private final TelefonoNormalizador normalizador;
    private final ApplicationEventPublisher publicador;
    private final TransactionTemplate transaccion;
    private final Clock reloj;
    private final String enlacePrivacidad;
    /** Campaña de la inscripción a medias y códigos públicos de campaña (V17); null en pruebas antiguas. */
    private final JdbcClient jdbc;

    public InscripcionPorWhatsApp(IntakeService intake, InscripcionChatRepository pendientes,
                                  EventoRepository eventos, DiaEventoRepository dias,
                                  AsistenteRepository asistentes, InscripcionDiaRepository inscripciones,
                                  ConsentimientoRepository consentimientos, TicketService tickets,
                                  InteresadosSink interesados, TelefonoNormalizador normalizador, ApplicationEventPublisher publicador,
                                  TransactionTemplate transaccion, Clock reloj, String enlacePrivacidad) {
        this(intake, pendientes, eventos, dias, asistentes, inscripciones, consentimientos, tickets, interesados,
                normalizador, publicador, transaccion, reloj, enlacePrivacidad, null);
    }

    @Autowired
    public InscripcionPorWhatsApp(IntakeService intake, InscripcionChatRepository pendientes,
                                  EventoRepository eventos, DiaEventoRepository dias,
                                  AsistenteRepository asistentes, InscripcionDiaRepository inscripciones,
                                  ConsentimientoRepository consentimientos, TicketService tickets,
                                  InteresadosSink interesados, TelefonoNormalizador normalizador, ApplicationEventPublisher publicador,
                                  TransactionTemplate transaccion, Clock reloj,
                                  @Value("${renaser.inscripcion-chat.enlace-privacidad:}") String enlacePrivacidad,
                                  JdbcClient jdbc) {
        this.intake = intake;
        this.pendientes = pendientes;
        this.eventos = eventos;
        this.dias = dias;
        this.asistentes = asistentes;
        this.inscripciones = inscripciones;
        this.consentimientos = consentimientos;
        this.tickets = tickets;
        this.interesados = interesados;
        this.normalizador = normalizador;
        this.publicador = publicador;
        // REQUIRES_NEW, como Interesados y RecorridosDelBot: quien llama es PuenteAgente, un listener
        // AFTER_COMMIT. Ahí la transacción del mensaje entrante ya terminó, y un save() que se «une» a
        // ella nunca llega a la base: la fila pendiente se perdía y el nombre caía en el menú.
        this.transaccion = new TransactionTemplate(transaccion.getTransactionManager());
        this.transaccion.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.reloj = reloj;
        this.enlacePrivacidad = enlacePrivacidad;
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Respuesta> atender(String telefonoCrudo, String texto) {
        return atender(telefonoCrudo, texto, null);
    }

    /**
     * Igual, sabiendo de qué campaña viene la persona. El origen solo cuenta si es del evento que se
     * pide (un enlace de otro evento no hereda la campaña) y si trae campaña.
     */
    @Override
    public Optional<Respuesta> atender(String telefonoCrudo, String texto, Origen origen) {
        if (texto == null || texto.isBlank()) {
            return Optional.empty();
        }
        String telefono;
        try {
            telefono = normalizador.normalizar(telefonoCrudo);
        } catch (TelefonoInvalidoException e) {
            return Optional.empty();
        }
        Instant ahora = reloj.instant();

        Optional<Evento> pedido = eventoDelEnlace(texto, Evento::isInscripcionWhatsapp);
        if (pedido.isEmpty()) {
            // Pedir su entrada ya inscrita (p. ej. el botón de WhatsApp de la landing) no es
            // inscribirse por chat: se le entrega aunque el evento no tenga activada esa opción.
            Optional<Evento> suyo = eventoDelEnlace(texto, e -> true);
            Optional<Asistente> inscrita = suyo.flatMap(e -> asistentes.findByTelefonoNormalizadoAndEventoId(telefono, e.getId()))
                    .filter(a -> a.getEstado() != Estado.BAJA);
            if (inscrita.isPresent()) {
                return Optional.of(yaInscrita(inscrita.get(), suyo.get()));
            }
        }
        if (pedido.isPresent()) {
            Origen suyo = origen != null && origen.campanaId() != null && jdbc != null
                    && pedido.get().getId().equals(origen.eventoId()) ? origen : null;
            return Optional.of(empezar(telefono, pedido.get(), ahora, suyo));
        }

        Optional<InscripcionChat> pendiente = pendientes.findById(telefono);
        if (pendiente.isEmpty()) {
            return Optional.empty();
        }
        if (pendiente.get().caducada(ahora)) {
            borrarPendiente(telefono);
            return Optional.empty();
        }
        Optional<Evento> evento = eventos.findById(pendiente.get().getEventoId())
                .filter(Evento::isInscripcionWhatsapp);
        if (evento.isEmpty()) {
            borrarPendiente(telefono);
            return Optional.empty();
        }
        return Optional.of(switch (pendiente.get().getPaso()) {
            case NOMBRE -> recibirNombre(pendiente.get(), evento.get(), texto, ahora);
            case CONSENTIMIENTO -> recibirConsentimiento(pendiente.get(), evento.get(), texto);
        });
    }

    // ------------------------------------------------------------------ pasos

    private Respuesta empezar(String telefono, Evento evento, Instant ahora, Origen origen) {
        borrarPendiente(telefono);

        Optional<Asistente> enEste = asistentes.findByTelefonoNormalizadoAndEventoId(telefono, evento.getId());
        if (enEste.isPresent() && enEste.get().getEstado() != Estado.BAJA) {
            return yaInscrita(enEste.get(), evento);
        }

        Optional<Asistente> conocida = asistentes.findByTelefonoNormalizado(telefono).stream()
                .filter(a -> a.getEstado() != Estado.BAJA)
                .filter(a -> consentimientos.existsByAsistenteIdAndAceptadoTrueAndRevocadoEnIsNull(a.getId()))
                .max(Comparator.comparing(Asistente::getCreadoEn));
        if (conocida.isPresent()) {
            return inscribir(telefono, conocida.get().getNombre(), evento,
                    "Reutiliza su consentimiento: pidió la entrada con el enlace del evento", origen);
        }

        if (abiertos(evento).isEmpty()) {
            return new Respuesta(null, cerrado(evento));
        }
        InscripcionChat nueva = new InscripcionChat(telefono, evento.getId(), ahora);
        if (origen != null) {
            nueva.desdeCampana(origen.campanaId(), origen.varianteId(), origen.diaEventoId());
        }
        guardarPendiente(nueva);
        interesados.registrar(telefono, evento.getId(), InteresadosSink.ORIGEN_INSCRIPCION_A_MEDIAS,
                Temperatura.TIBIO);
        log.info("inscripcion_chat.inicio evento={}", evento.getSlug());
        return new Respuesta(null, "¡Hola! 👋 Qué alegría que quieras ser parte de *" + evento.getNombre()
                + "*.\n🗓️ " + cuando(evento, origen == null || origen.diaEventoId() == null ? null
                        : List.of(origen.diaEventoId())) + "\n\nPara darte tu entrada, ¿me dices tu *nombre y apellido*?");
    }

    private Respuesta recibirNombre(InscripcionChat pendiente, Evento evento, String texto, Instant ahora) {
        String nombre = texto.strip().replaceAll("\\s+", " ");
        if (!NOMBRE.matcher(nombre).matches()) {
            return new Respuesta(null, "¿Me lo escribes solo con letras? Por ejemplo: *María Pérez* 🙂");
        }
        pendiente.conNombre(nombre, ahora);
        guardarPendiente(pendiente);
        interesados.registrar(pendiente.getTelefono(), evento.getId(),
                InteresadosSink.ORIGEN_INSCRIPCION_A_MEDIAS, Temperatura.CALIENTE, nombre);
        String politica = enlacePrivacidad.isBlank() ? ""
                : "\nAquí te contamos cómo cuidamos tus datos: " + enlacePrivacidad + "\n";
        return new Respuesta(null, "¡Gracias, " + primerNombre(nombre) + "! 🙌 Un último paso: para inscribirte "
                + "y mandarte por aquí tu entrada y los recordatorios necesitamos tu autorización.\n\n_"
                + CONSENTIMIENTO_TEXTO + "_\n" + politica
                + "\nSi estás de acuerdo, responde *SÍ, ACEPTO*.");
    }

    private Respuesta recibirConsentimiento(InscripcionChat pendiente, Evento evento, String texto) {
        String respuesta = sinTildes(texto);
        if (respuesta.equals("no") || respuesta.contains("no acepto")) {
            borrarPendiente(pendiente.getTelefono());
            interesados.descartar(pendiente.getTelefono(), evento.getId());
            return new Respuesta(null, "Entendido, " + primerNombre(pendiente.getNombre())
                    + ". No guardamos tus datos 🙏 Si cambias de opinión, vuelve a escribirnos con el enlace del evento.");
        }
        if (!(respuesta.contains("acepto") || respuesta.equals("si"))) {
            return new Respuesta(null, "Para inscribirte responde *SÍ, ACEPTO*. Si prefieres no hacerlo, responde *NO*.");
        }
        Origen origen = pendiente.getCampanaId() == null ? null
                : new Origen(evento.getId(), pendiente.getCampanaId(), pendiente.getVarianteId(),
                        pendiente.getDiaEventoId(), false, OrigenDelContacto.Fuente.INTERESADO);
        borrarPendiente(pendiente.getTelefono());
        return inscribir(pendiente.getTelefono(), pendiente.getNombre(), evento,
                "Escribió «" + texto.strip() + "» a: " + CONSENTIMIENTO_TEXTO, origen);
    }

    // ------------------------------------------------------------------ inscribir y entregar

    /**
     * La inscripción y el ticket en una transacción. Si {@code registrar} la rechaza (registro
     * cerrado, supresión), no queda nada escrito y se le explica a la persona.
     */
    private Respuesta inscribir(String telefono, String nombre, Evento evento, String textoAceptado,
                                Origen origen) {
        SolicitudIntake.DatosConsentimiento consentimiento = new SolicitudIntake.DatosConsentimiento(true,
                CONSENTIMIENTO_VERSION, textoAceptado, null, CanalOrigen.WHATSAPP);
        String codigo = origen == null ? null : codigoDe(origen);
        SolicitudIntake solicitud = codigo == null
                ? new SolicitudIntake(evento.getSlug(), nombre, telefono, null, List.of(), consentimiento,
                        "whatsapp", null)
                // Con campaña: su código (la atribución la hace el intake, canal WhatsApp por el
                // consentimiento) y el día de la campaña, si lo tiene.
                : new SolicitudIntake(evento.getSlug(), nombre, telefono, null, diaDe(origen, evento), consentimiento,
                        "whatsapp", null, null, null, codigo, null);
        try {
            ResultadoIntake inscrita = transaccion.execute(estado -> {
                ResultadoIntake resultado = intake.registrar(solicitud);
                resultado.diasInscritos().forEach(dia -> tickets.entregarYa(resultado.asistenteId(), dia));
                return resultado;
            });
            UUID asistenteId = inscrita.asistenteId();
            log.info("inscripcion_chat.inscrita evento={} asistenteId={}", evento.getSlug(), asistenteId);
            return new Respuesta(asistenteId, "¡Listo, " + primerNombre(nombre) + "! ✅ Ya estás inscrito en *"
                    + evento.getNombre() + "*.\n🗓️ " + cuando(evento, inscrita.diasInscritos())
                    + lugar(evento, inscrita.diasInscritos())
                    + "\n\nEn un momento te llega aquí tu entrada con el código QR 🎟️ Muéstrala en la puerta.");
        } catch (IntakeRechazadoException e) {
            log.info("inscripcion_chat.rechazada evento={} motivo={}", evento.getSlug(), e.getCodigo());
            if (e.getCodigo() == CodigoError.REGISTRO_CERRADO) {
                return new Respuesta(null, cerrado(evento));
            }
            // Pidió la baja: no se le inscribe, y el gate tampoco dejaría contestarle.
            return new Respuesta(null, "Tu número pidió no recibir más mensajes de RENASER, así que no podemos inscribirte por aquí.");
        }
    }

    /**
     * Ya estaba: su QR otra vez. Pedir la entrada es confirmar: quien estaba registrado (lo que
     * deja el formulario) o había cancelado pasa a confirmado.
     */
    private Respuesta yaInscrita(Asistente asistente, Evento evento) {
        List<UUID> vigentes = transaccion.execute(estado -> {
            Instant ahora = reloj.instant();
            List<UUID> suyos = inscripciones.findByAsistenteId(asistente.getId()).stream()
                    .map(InscripcionDia::getDiaEventoId)
                    .map(dias::findById)
                    .flatMap(Optional::stream)
                    .filter(d -> d.finEn(evento.getZona()).isAfter(ahora))
                    .map(DiaEvento::getId)
                    .toList();
            suyos.forEach(dia -> tickets.entregarYa(asistente.getId(), dia));
            boolean porConfirmar = asistente.getEstado() == Estado.REGISTRADO
                    || asistente.getEstado() == Estado.CANCELADO;
            if (porConfirmar && !suyos.isEmpty()) {
                publicador.publishEvent(new AsistenteConfirmo(asistente.getId(), null));
            }
            return suyos;
        });
        String hola = "¡Hola de nuevo, " + primerNombre(asistente.getNombre()) + "! 👋 ";
        if (vigentes == null || vigentes.isEmpty()) {
            return new Respuesta(asistente.getId(), hola + "*" + evento.getNombre()
                    + "* ya pasó, así que no hay entrada que enviar. ¡Gracias por acompañarnos! 🙏");
        }
        return new Respuesta(asistente.getId(), hola + "Ya estás inscrito en *" + evento.getNombre()
                + "*.\n🗓️ " + cuando(evento, vigentes) + lugar(evento, vigentes)
                + "\n\nTe mando tu entrada otra vez 🎟️");
    }

    // ------------------------------------------------------------------ fila pendiente

    /** Cada escritura en su propia transacción, que sí se confirma (ver el constructor). */
    private void guardarPendiente(InscripcionChat pendiente) {
        transaccion.executeWithoutResult(estado -> pendientes.save(pendiente));
    }

    private void borrarPendiente(String telefono) {
        transaccion.executeWithoutResult(estado -> pendientes.findById(telefono).ifPresent(pendientes::delete));
    }

    // ------------------------------------------------------------------ campaña (V17)

    /**
     * El código público de la variante (o de la campaña, si llegó por su enlace general): es lo que
     * el intake sabe atribuir, igual que el {@code origen.campana} de un HTML final. Solo lectura.
     */
    private String codigoDe(Origen origen) {
        if (jdbc == null || origen.campanaId() == null) {
            return null;
        }
        try {
            if (origen.varianteId() != null) {
                Optional<String> variante = jdbc.sql("select codigo from crm.campana_variante where id = ?")
                        .param(origen.varianteId()).query(String.class).optional();
                if (variante.isPresent()) {
                    return variante.get();
                }
            }
            return jdbc.sql("select codigo from crm.campana where id = ?")
                    .param(origen.campanaId()).query(String.class).optional().orElse(null);
        } catch (RuntimeException e) {
            log.warn("inscripcion_chat.codigo_ilegible detalle={}", e.getMessage());
            return null;
        }
    }

    /** El día de la campaña, si lo tiene y es de este evento; vacío = todos los días abiertos, como siempre. */
    private List<java.time.LocalDate> diaDe(Origen origen, Evento evento) {
        if (origen.diaEventoId() == null) {
            return List.of();
        }
        return dias.findById(origen.diaEventoId())
                .filter(d -> d.getEventoId().equals(evento.getId()))
                .map(d -> List.of(d.getFecha()))
                .orElse(List.of());
    }

    // ------------------------------------------------------------------ apoyo

    /**
     * Un evento con la inscripción por WhatsApp activada, por su slug en el texto del enlace. Sin
     * slug, o si el evento no la tiene activada, no es de este flujo.
     */
    private Optional<Evento> eventoDelEnlace(String texto, java.util.function.Predicate<Evento> vale) {
        String minusculas = texto.toLowerCase(Locale.ROOT);
        Matcher entre = ENTRE_PARENTESIS.matcher(minusculas);
        while (entre.find()) {
            Optional<Evento> evento = eventos.findBySlug(entre.group(1)).filter(vale);
            if (evento.isPresent()) {
                return evento;
            }
        }
        Matcher suelto = SLUG_SUELTO.matcher(minusculas);
        while (suelto.find()) {
            Optional<Evento> evento = eventos.findBySlug(suelto.group()).filter(vale);
            if (evento.isPresent()) {
                return evento;
            }
        }
        return Optional.empty();
    }

    /** Los días en los que todavía se puede inscribir (también lo mira el recordatorio). */
    List<DiaEvento> abiertos(Evento evento) {
        Instant limite = reloj.instant().plusSeconds(60L * evento.getCierreRegistroMin());
        return dias.findByEventoIdOrderByFechaAsc(evento.getId()).stream()
                .filter(d -> d.inicioEn(evento.getZona()).isAfter(limite))
                .toList();
    }

    /** «sábado 26 de septiembre, 6:00 p. m.» por cada día suyo que queda (todos los del evento si no se sabe). */
    private String cuando(Evento evento, List<UUID> suyos) {
        List<DiaEvento> proximos = proximos(evento, suyos);
        if (proximos.isEmpty()) {
            return "Fecha por confirmar";
        }
        return proximos.stream()
                .map(d -> capitalizar(FECHA.format(d.getFecha())) + ", " + HORA.format(d.getInicio()))
                .collect(Collectors.joining(" y "));
    }

    /** Los días que quedan, de entre los suyos (o del evento entero si no se sabe cuáles). */
    private List<DiaEvento> proximos(Evento evento, List<UUID> suyos) {
        Instant ahora = reloj.instant();
        return dias.findByEventoIdOrderByFechaAsc(evento.getId()).stream()
                .filter(d -> suyos == null || suyos.isEmpty() || suyos.contains(d.getId()))
                .filter(d -> d.finEn(evento.getZona()).isAfter(ahora))
                .toList();
    }

    /**
     * Dónde: el lugar de su primer día (el del día si tiene sede propia, si no el del evento). Con
     * la dirección si la hay: es lo que sirve para llegar.
     */
    private String lugar(Evento evento, List<UUID> suyos) {
        Lugar lugar = proximos(evento, suyos).stream().findFirst()
                .map(d -> LugarDeDia.de(d, evento))
                .orElseGet(() -> LugarDeDia.delEvento(evento));
        String donde = lugar.texto();
        return donde.isEmpty() ? "" : "\n📍 " + donde;
    }

    private static String cerrado(Evento evento) {
        return "¡Hola! 👋 Las inscripciones para *" + evento.getNombre() + "* ya cerraron 🙏 Gracias por tu interés.";
    }

    static String primerNombre(String nombre) {
        return nombre == null || nombre.isBlank() ? "" : nombre.strip().split("\\s+")[0];
    }

    private static String capitalizar(String texto) {
        return texto.isEmpty() ? texto : Character.toUpperCase(texto.charAt(0)) + texto.substring(1);
    }

    static String sinTildes(String texto) {
        return Normalizer.normalize(texto, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z ]", " ")
                .replaceAll("\\s+", " ")
                .strip();
    }
}
