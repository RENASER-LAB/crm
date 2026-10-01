package com.renaser.crm.renaser_crm.scheduling.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoEntity;
import com.renaser.crm.renaser_crm.shared.ports.AgentClient;
import com.renaser.crm.renaser_crm.shared.ports.ChannelPolicy;
import com.renaser.crm.renaser_crm.shared.ports.EventConfig;
import com.renaser.crm.renaser_crm.shared.ports.Lugar;
import com.renaser.crm.renaser_crm.shared.ports.MensajeLibre;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContext;
import com.renaser.crm.renaser_crm.whatsapp.ResultadoEnvio;

/**
 * «IA libre cuando la ventana está abierta, plantilla cuando no.»
 *
 * <p>WhatsApp solo deja escribir texto libre dentro de las 24 h desde el último mensaje de la
 * persona; fuera de eso, solo plantillas aprobadas. Si a quien le toca un recordatorio o la encuesta
 * nos escribió hace poco, sale un mensaje escrito para ella (más cálido, con su sede y su hora, y
 * terminando en una pregunta para que la conversación siga) en lugar de la plantilla.
 *
 * <p>Decide aquí, y en {@code EnvioEjecutor} solo se usa:
 * <ul>
 *   <li>interruptor {@code renaser.mensajes.libres.habilitado} apagado → plantilla, como siempre;</li>
 *   <li>ventana cerrada o con menos de {@code margen} (15 min) por delante → plantilla;</li>
 *   <li>ventana abierta → el texto del agente ({@code /agent/redactar-mensaje}, ~4 s) y, si no llega
 *       o no cumple, un texto de respaldo determinista con los mismos datos.</li>
 * </ul>
 *
 * <p>El gate sigue siendo la última red: si rechaza el texto (la ventana se cerró justo), el
 * ejecutor manda la plantilla en la misma ejecución ({@link #reintentarConPlantilla}).
 */
@Component
public class MensajesLibres {

    private static final Logger log = LoggerFactory.getLogger(MensajesLibres.class);

    private static final Locale ES_PE = Locale.forLanguageTag("es-PE");
    private static final DateTimeFormatter FECHA_LARGA = DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", ES_PE);
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm", ES_PE);

    /** Motivos que quedan en la fila de agenda: dicen por qué camino salió el paso. */
    public static final String VIA_LIBRE_IA = "texto libre (IA): ventana de 24 h abierta";
    public static final String VIA_LIBRE_RESPALDO = "texto libre (respaldo): ventana de 24 h abierta";
    public static final String VIA_PLANTILLA_TRAS_LIBRE = "plantilla: el texto libre no salió";

    /** Lo que el agente escribió o, si no, el respaldo. */
    public record Redaccion(String texto, boolean deIa) {

        public String via() {
            return deIa ? VIA_LIBRE_IA : VIA_LIBRE_RESPALDO;
        }
    }

    private final Supplier<AgentClient> agente;
    private final Supplier<ChannelPolicy> canal;
    private final LecturaConversacion lectura;
    private final Clock reloj;
    private final boolean habilitado;
    private final Duration margen;
    private final Set<MensajeLibre.Tipo> pasos;

    @Autowired
    public MensajesLibres(ObjectProvider<AgentClient> agente,
                          ObjectProvider<ChannelPolicy> canal,
                          LecturaConversacion lectura,
                          Clock reloj,
                          @Value("${renaser.mensajes.libres.habilitado:false}") boolean habilitado,
                          @Value("${renaser.mensajes.libres.margen:PT15M}") Duration margen,
                          @Value("${renaser.mensajes.libres.pasos:RECORDATORIO}") List<String> pasos) {
        this(agente::getIfAvailable, canal::getIfAvailable, lectura, reloj, habilitado, margen, pasos);
    }

    MensajesLibres(Supplier<AgentClient> agente, Supplier<ChannelPolicy> canal, LecturaConversacion lectura,
                   Clock reloj, boolean habilitado, Duration margen, List<String> pasos) {
        this.agente = agente;
        this.canal = canal;
        this.lectura = lectura;
        this.reloj = reloj;
        this.habilitado = habilitado;
        this.margen = margen;
        this.pasos = pasos == null ? Set.of() : pasos.stream()
                .map(p -> p.strip().toUpperCase(Locale.ROOT))
                .filter(p -> !p.isEmpty())
                .map(MensajeLibre.Tipo::valueOf)
                .collect(Collectors.toUnmodifiableSet());
    }

    public boolean habilitado() {
        return habilitado;
    }

    /**
     * El texto libre para este paso, o vacío si tiene que salir la plantilla (interruptor apagado,
     * paso no incluido, ventana cerrada o sin margen, o no se pudo leer la ventana).
     */
    public Optional<Redaccion> redactar(EnvioProgramadoEntity fila, MessagingContext contexto, EventConfig config,
                                        MensajeLibre.Tipo tipo) {
        if (!habilitado || tipo == null || !pasos.contains(tipo) || fila.isAPedido()) {
            return Optional.empty();
        }
        String telefono = contexto.telefonoE164();
        try {
            if (!ventanaConMargen(telefono)) {
                return Optional.empty();
            }
        } catch (RuntimeException e) {
            // Sin saber de la ventana, lo seguro es la plantilla.
            log.warn("libre.ventana_ilegible asistenteId={} detalle={}", contexto.asistenteId(), e.getMessage());
            return Optional.empty();
        }
        MensajeLibre.Peticion peticion = peticion(fila, contexto, config, tipo);
        Optional<String> deIa = delAgente(peticion);
        Redaccion redaccion = deIa.map(t -> new Redaccion(t, true))
                .orElseGet(() -> new Redaccion(respaldo(peticion), false));
        log.info("libre.redactado asistenteId={} tipo={} ia={}", contexto.asistenteId(), tipo, redaccion.deIa());
        return Optional.of(redaccion);
    }

    /**
     * ¿Probar con la plantilla tras un texto libre que no salió? Sí si lo rechazó el gate (la ventana
     * se cerró entre la lectura y el envío) o falló el proveedor (Meta también lo rechaza fuera de la
     * ventana). No si la persona está suprimida (BAJA) o el tier no alcanza: la plantilla correría
     * la misma suerte.
     */
    public static boolean reintentarConPlantilla(ResultadoEnvio resultado) {
        return resultado.estado() == ResultadoEnvio.Estado.RECHAZADO
                || resultado.estado() == ResultadoEnvio.Estado.FALLIDO;
    }

    boolean ventanaConMargen(String telefono) {
        ChannelPolicy politica = canal.get();
        if (politica != null && !politica.ventanaAbiertaPorTelefono(telefono)) {
            return false;
        }
        Instant ahora = reloj.instant();
        return lectura.ventanaHasta(telefono)
                .map(hasta -> !hasta.minus(margen).isBefore(ahora))
                .orElse(false);
    }

    private Optional<String> delAgente(MensajeLibre.Peticion peticion) {
        AgentClient cliente = agente.get();
        if (cliente == null) {
            return Optional.empty();
        }
        try {
            return cliente.redactarMensaje(peticion)
                    .filter(r -> r.enviable(peticion))
                    .map(r -> r.texto().strip());
        } catch (RuntimeException e) {
            // El cliente no debería lanzar; si lo hace, el respaldo.
            log.warn("libre.agente_fallo tipo={} detalle={}", peticion.tipo(), e.getMessage());
            return Optional.empty();
        }
    }

    /** Los datos tal como tienen que aparecer: el agente los copia, no los calcula. */
    MensajeLibre.Peticion peticion(EnvioProgramadoEntity fila, MessagingContext contexto, EventConfig config,
                                   MensajeLibre.Tipo tipo) {
        MessagingContext.Dia dia = ParametrosPlantilla.diaDe(contexto, fila.getDiaEventoId());
        Lugar lugar = dia == null ? null : dia.lugar();
        String sede = lugar != null && presente(lugar.sede()) != null ? lugar.sede().strip() : presente(config.sede());
        String direccion = lugar == null ? null : presente(lugar.direccion());
        Integer minutos = tipo == MensajeLibre.Tipo.RECORDATORIO ? Math.abs(fila.getOffsetMin()) : null;
        return new MensajeLibre.Peticion(
                tipo,
                presente(contexto.nombre()),
                config.nombre(),
                campana(contexto),
                dia == null || dia.fecha() == null ? null : dia.fecha().format(FECHA_LARGA),
                dia == null || dia.inicio() == null ? null : dia.inicio().format(HORA),
                dia == null || dia.fin() == null ? null : dia.fin().format(HORA),
                sede,
                direccion,
                minutos,
                minutos == null ? null : ParametrosPlantilla.tiempoRestante(minutos),
                ultimos(contexto.telefonoE164()));
    }

    /**
     * El texto de siempre cuando el agente no llega: mismos datos, mismo cierre con pregunta. Sin
     * asteriscos ni nada que dependa del formato de WhatsApp.
     */
    static String respaldo(MensajeLibre.Peticion p) {
        String nombre = primerNombre(p.nombre());
        String saludo = nombre == null ? "¡Hola! 👋 " : "¡Hola, " + nombre + "! 👋 ";
        if (p.tipo() == MensajeLibre.Tipo.ENCUESTA) {
            return saludo + "Gracias por acompañarnos en " + p.evento()
                    + ". Nos encantaría saber cómo te fue: ¿qué fue lo que más te gustó?";
        }
        StringBuilder texto = new StringBuilder(saludo).append("Te recuerdo que ").append(p.evento());
        texto.append(p.tiempoRestante() == null ? " se acerca" : " empieza en " + p.tiempoRestante());
        if (p.fecha() != null) {
            texto.append(": ").append(p.fecha());
            if (p.inicio() != null) {
                texto.append(", ").append(p.fin() == null || p.fin().compareTo(p.inicio()) <= 0
                        ? "a las " + p.inicio()
                        : "de " + p.inicio() + " a " + p.fin());
            }
        }
        String lugar = java.util.stream.Stream.of(p.sede(), p.direccion())
                .filter(s -> s != null && !s.isBlank())
                .distinct()
                .collect(Collectors.joining(", "));
        if (!lugar.isEmpty()) {
            texto.append(", en ").append(lugar);
        }
        return texto.append(". ¿Te queda alguna duda antes de llegar?").toString();
    }

    private String campana(MessagingContext contexto) {
        try {
            return lectura.campana(contexto.asistenteId()).orElse(null);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private List<MensajeLibre.MensajeReciente> ultimos(String telefono) {
        try {
            return lectura.ultimosMensajes(telefono, MensajeLibre.MAX_MENSAJES);
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    private static String primerNombre(String nombre) {
        if (nombre == null || nombre.isBlank()) {
            return null;
        }
        return nombre.strip().split("\\s+")[0];
    }

    private static String presente(String valor) {
        return valor == null || valor.isBlank() ? null : valor.strip();
    }
}
