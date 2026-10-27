package com.renaser.crm.renaser_crm.policy;

import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.DiaEventoRepository;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.attendee.EventoRepository;
import com.renaser.crm.renaser_crm.consent.ConsentimientoRepository;
import com.renaser.crm.renaser_crm.consent.SupresionGlobalRepository;
import com.renaser.crm.renaser_crm.shared.TelefonoInvalidoException;
import com.renaser.crm.renaser_crm.shared.TelefonoNormalizador;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaRepository;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.ports.ChannelPolicy;
import com.renaser.crm.renaser_crm.shared.ports.Decision;
import com.renaser.crm.renaser_crm.shared.ports.EstadoPlantilla;
import com.renaser.crm.renaser_crm.shared.ports.EventConfigSource;
import com.renaser.crm.renaser_crm.shared.ports.MotivoDecision;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;
import com.renaser.crm.renaser_crm.shared.ports.PagosConfirmados;
import com.renaser.crm.renaser_crm.shared.ports.PolicyGate;
import com.renaser.crm.renaser_crm.shared.ports.SolicitudEnvio;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Filtro único de salida. Seis pasos en orden, corta en el primero que falla y <b>audita todo
 * rechazo con su motivo</b>. No hay segundo camino: quien quiera mandar algo pasa por aquí.
 *
 * <p>Pasos 4-6 dependen de {@link ChannelPolicy}, que implementa P1. Mientras ese bean no exista se
 * inyecta vacío: en perfil {@code dev} los tres pasos se dejan pasar pero la autorización queda
 * auditada con motivo {@code SIN_CHANNEL_POLICY}; fuera de {@code dev} la decisión es
 * {@code DIFERIDO} (nunca autorizar a ciegas en producción).
 *
 * <p>El tope diario (paso 3) se cuenta sobre {@code auditoria}: como el gate es el único punto de
 * salida, cada autorización deja fila y contar esas filas equivale a contar mensajes. Así P2 no lee
 * las tablas de envío de P1.
 *
 * <p><b>A quién puede contestar sin que sea asistente todavía.</b> Solo a quien acaba de escribir y
 * solo con texto o botones —nunca con plantilla, que es lo que serviría para escribirle en frío—:
 * la inscripción por WhatsApp ({@link OrigenEnvio#INSCRIPCION}) y el menú del bot
 * ({@link OrigenEnvio#MENU}), que a un número desconocido le enseña qué puede pedir en vez de
 * dejarlo sin respuesta. Para ambos siguen valiendo supresión, tope de respuestas y ventana de 24 h.
 * A un asistente conocido el menú le contesta con las mismas reglas que el agente: sin
 * consentimiento vigente, no.
 *
 * <p><b>La consola que escribe texto es una respuesta.</b> Una persona del equipo contestando desde
 * {@code /conversaciones} ({@link OrigenEnvio#CONSOLA} sin plantilla) está haciendo lo mismo que el
 * bot pero con más criterio: responde a alguien que nos escribió. Se trata como el menú —cuenta en
 * el tope de respuestas y no en el de envíos, puede contestar a un número que todavía no es
 * asistente, exige la ventana de 24 h abierta, y la supresión (la baja) siempre gana—. Antes
 * contaba como envío nuestro y pedía asistente: el equipo no podía contestarle a un interesado ni
 * a nadie cuando la agenda ya había gastado el tope del día. Una plantilla desde la consola sí es
 * escribir en frío, y sigue las reglas de siempre: asistente con consentimiento y tope diario.
 *
 * <p><b>La entrada que la persona pagó (specs/021, D4).</b> Quien eligió «sin recibir mensajes» no tiene
 * consentimiento vigente y el gate no le deja pasar nada. Hay <b>una sola excepción, estrecha y explícita</b>:
 * {@link OrigenEnvio#ENTREGA_PAGADA}, que deja pasar únicamente la plantilla de la entrada del evento
 * ({@link #PLANTILLAS_DE_ENTRADA}; nunca {@code entrada_dia}, que lleva la pregunta «¿vienes?»), solo si esa persona tiene
 * un pago confirmado y solo si a su evento le queda algún día por delante. Se hace porque es la entrega de lo que la
 * persona compró —sin la entrada no puede entrar—, no un mensaje de marketing ni de seguimiento. Todo lo demás
 * (recordatorios, ubicación, encuesta, bienvenida, texto libre) sigue bloqueado sin consentimiento, y la supresión
 * (la baja) gana siempre. Por ser una entrega y no una iniciativa nuestra no gasta el tope diario de envíos.
 */
@Component
public class PolicyGateImpl implements PolicyGate {

    private static final Logger log = LoggerFactory.getLogger(PolicyGateImpl.class);
    private static final String ACTOR = "policy-gate";
    private static final int TOPE_POR_DEFECTO = 4;
    /**
     * Freno para las respuestas: no es antispam —la persona nos escribió— sino una red por si una
     * conversación se desboca (dos bots hablándose, alguien pegado al teclado).
     */
    static final int TOPE_RESPUESTAS_DIA = 30;
    /** Lo único que {@link OrigenEnvio#ENTREGA_PAGADA} puede llevar a quien no dio consentimiento: la entrada. */
    static final Set<String> PLANTILLAS_DE_ENTRADA = Set.of("entrada_evento", "qr_acceso");

    private final AsistenteRepository asistentes;
    private final ConsentimientoRepository consentimientos;
    private final SupresionGlobalRepository supresiones;
    private final EventoRepository eventos;
    private final DiaEventoRepository dias;
    private final PagosConfirmados pagos;
    private final AuditoriaService auditoria;
    private final AuditoriaRepository auditorias;
    private final ObjectProvider<ChannelPolicy> channelPolicy;
    private final ConversacionLookup conversaciones;
    private final TelefonoNormalizador normalizador;
    private final EventConfigSource configuracion;
    private final Clock reloj;
    private final ZoneId zona;
    private final boolean perfilDev;

    public PolicyGateImpl(AsistenteRepository asistentes, ConsentimientoRepository consentimientos,
                          SupresionGlobalRepository supresiones, EventoRepository eventos,
                          DiaEventoRepository dias, PagosConfirmados pagos, AuditoriaService auditoria, AuditoriaRepository auditorias,
                          ObjectProvider<ChannelPolicy> channelPolicy,
                          ConversacionLookup conversaciones, TelefonoNormalizador normalizador,
                          EventConfigSource configuracion, Clock reloj, ZoneId zona,
                          Environment entorno) {
        this.asistentes = asistentes;
        this.consentimientos = consentimientos;
        this.supresiones = supresiones;
        this.eventos = eventos;
        this.dias = dias;
        this.pagos = pagos;
        this.auditoria = auditoria;
        this.auditorias = auditorias;
        this.channelPolicy = channelPolicy;
        this.conversaciones = conversaciones;
        this.normalizador = normalizador;
        this.configuracion = configuracion;
        this.reloj = reloj;
        this.zona = zona;
        this.perfilDev = List.of(entorno.getActiveProfiles()).contains("dev");
    }

    @Override
    public Decision evaluar(SolicitudEnvio solicitud) {
        String telefono;
        try {
            telefono = normalizador.normalizar(solicitud.telefono());
        } catch (TelefonoInvalidoException e) {
            return rechazar(solicitud, solicitud.telefono(), MotivoDecision.ASISTENTE_DESCONOCIDO,
                    e.getMessage());
        }

        // La inscripción por WhatsApp es la única conversación con alguien que todavía no es
        // asistente: nos escribió pidiendo su entrada y le preguntamos el nombre y si acepta.
        // Se salta estos dos pasos y nada más: supresión, tope y ventana de 24 h siguen.
        boolean inscripcion = solicitud.origen() == OrigenEnvio.INSCRIPCION && !solicitud.esPlantilla();

        List<Asistente> personas = asistentes.findByTelefonoNormalizado(telefono);
        // El menú o una persona del equipo contestando a alguien que no conocemos: le escribió al
        // número y le contestamos. Mismo hueco que la inscripción y nada más ancho: ni plantillas
        // ni asistentes sin consentimiento.
        boolean respuestaADesconocido = personas.isEmpty()
                && (solicitud.origen() == OrigenEnvio.MENU || solicitud.origen() == OrigenEnvio.CONSOLA)
                && !solicitud.esPlantilla();
        if (personas.isEmpty() && !inscripcion && !respuestaADesconocido) {
            return rechazar(solicitud, telefono, MotivoDecision.ASISTENTE_DESCONOCIDO,
                    "El teléfono no corresponde a ningún asistente");
        }

        // La entrada pagada es la única excepción al consentimiento (ver la nota de la clase).
        boolean entregaPagada = esEntregaPagada(solicitud, personas);

        // Paso 1 — consentimiento vigente.
        boolean consentido = inscripcion || respuestaADesconocido || entregaPagada || personas.stream()
                .filter(a -> a.getEstado() != Estado.BAJA)
                .anyMatch(a -> consentimientos
                        .existsByAsistenteIdAndAceptadoTrueAndRevocadoEnIsNull(a.getId()));
        if (!consentido) {
            return rechazar(solicitud, telefono, MotivoDecision.SIN_CONSENTIMIENTO,
                    "No hay consentimiento aceptado y vigente");
        }

        // Paso 2 — supresión global (por teléfono).
        if (supresiones.existsByTelefonoNormalizado(telefono)) {
            return suprimir(solicitud, telefono);
        }

        // Paso 3 — tope de mensajes del día.
        //
        // Cuenta aparte lo que iniciamos nosotros (agenda, plantilla desde la consola) y lo que responde a alguien
        // que acaba de escribir (agente, texto de respaldo, inscripción, menú, texto de la consola). Antes contaban
        // juntos: el día del evento la agenda gastaba el tope y el bot dejaba de contestar a quien preguntaba
        // «¿dónde es?» — y lo contrario, charlar con el bot se comía los recordatorios.
        Instant desde = LocalDate.now(reloj.withZone(zona)).atStartOfDay(zona).toInstant();
        Instant hasta = desde.plusSeconds(86_400L);
        boolean esRespuesta = esRespuesta(solicitud);
        String contador = esRespuesta ? Acciones.RESPUESTA_AUTORIZADA : Acciones.ENVIO_AUTORIZADO;
        int tope = esRespuesta ? TOPE_RESPUESTAS_DIA : topeDiario(personas);
        long enviadosHoy = auditorias.contarPorClave(contador, telefono, desde, hasta);
        if (enviadosHoy >= tope) {
            return rechazar(solicitud, telefono, MotivoDecision.TOPE_DIARIO,
                    "Ya se " + (esRespuesta ? "respondieron " : "enviaron ") + enviadosHoy + " de " + tope
                            + " mensajes hoy");
        }

        // Pasos 4-6 — reglas del canal, en manos de P1.
        ChannelPolicy canal = channelPolicy.getIfAvailable();
        MotivoDecision aviso = null;
        if (canal == null) {
            if (!perfilDev) {
                return diferir(solicitud, telefono, MotivoDecision.SIN_CHANNEL_POLICY,
                        "ChannelPolicy no disponible: no se autoriza a ciegas fuera de dev");
            }
            aviso = MotivoDecision.SIN_CHANNEL_POLICY;
            log.debug("Sin ChannelPolicy (perfil dev): pasos 4-6 sin verificar para {}", telefono);
        } else {
            // Paso 4 — ventana de 24 h. Una plantilla aprobada es justamente el mecanismo para
            // escribir con la ventana cerrada, así que solo corta si el envío es texto libre.
            boolean ventana = conversaciones.porTelefono(telefono)
                    .map(canal::ventanaAbierta)
                    .orElse(false);
            if (!ventana && !solicitud.esPlantilla()) {
                return rechazar(solicitud, telefono, MotivoDecision.VENTANA_CERRADA,
                        "Ventana de 24 h cerrada y el envío no usa plantilla");
            }
            // Paso 5 — plantilla aprobada en Meta.
            if (solicitud.esPlantilla()) {
                EstadoPlantilla estado = canal.estadoDe(solicitud.plantilla());
                if (estado != EstadoPlantilla.APROBADA) {
                    return rechazar(solicitud, telefono, MotivoDecision.PLANTILLA_NO_APROBADA,
                            "Plantilla " + solicitud.plantilla() + " en estado " + estado);
                }
            }
            // Paso 6 — tier del número.
            long destinatariosHoy = auditorias.contarDestinatarios(Acciones.ENVIO_AUTORIZADO, desde,
                    hasta);
            if (!canal.tierPermite((int) destinatariosHoy)) {
                return rechazar(solicitud, telefono, MotivoDecision.TIER_EXCEDIDO,
                        "El tier no admite más destinatarios hoy (" + destinatariosHoy + ")");
            }
        }

        auditoria.registrarSiempreConClave(ACTOR, contador, "TELEFONO", null,
                telefono, aviso == null ? null : aviso.name(), detalle(solicitud));
        return Decision.autorizado();
    }

    /**
     * Responde a alguien: el agente, el texto de respaldo, algo que la persona pidió, su inscripción,
     * el menú del bot o una persona del equipo escribiendo texto desde la consola. Una plantilla
     * desde la consola no: eso es escribir en frío.
     */
    private static boolean esRespuesta(SolicitudEnvio solicitud) {
        return solicitud.origen() == OrigenEnvio.AGENTE || solicitud.origen() == OrigenEnvio.FALLBACK
                || solicitud.origen() == OrigenEnvio.A_PEDIDO || solicitud.origen() == OrigenEnvio.INSCRIPCION
                || solicitud.origen() == OrigenEnvio.MENU || solicitud.origen() == OrigenEnvio.ENTREGA_PAGADA
                || (solicitud.origen() == OrigenEnvio.CONSOLA && !solicitud.esPlantilla());
    }

    /**
     * ¿Es la entrega de una entrada pagada? Sí solo si el origen es {@link OrigenEnvio#ENTREGA_PAGADA}, lleva la
     * plantilla de la entrada, la persona (no dada de baja) tiene un pago confirmado y su evento aún tiene un día por
     * delante. Cualquier otra cosa con ese origen es falso y cae en las reglas de siempre (sin consentimiento, no).
     */
    private boolean esEntregaPagada(SolicitudEnvio solicitud, List<Asistente> personas) {
        if (solicitud.origen() != OrigenEnvio.ENTREGA_PAGADA || !solicitud.esPlantilla()
                || !PLANTILLAS_DE_ENTRADA.contains(solicitud.plantilla())) {
            return false;
        }
        return personas.stream()
                .filter(a -> a.getEstado() != Estado.BAJA)
                .filter(a -> pagos.tienePagoConfirmado(a.getId()))
                .anyMatch(a -> quedaUnDiaPorDelante(a.getEventoId()));
    }

    private boolean quedaUnDiaPorDelante(UUID eventoId) {
        ZoneId zonaEvento = eventos.findById(eventoId).map(Evento::getZona).orElse(zona);
        Instant ahora = reloj.instant();
        return dias.findByEventoIdOrderByFechaAsc(eventoId).stream()
                .map(d -> d.finEn(zonaEvento))
                .anyMatch(fin -> fin.isAfter(ahora));
    }

    private int topeDiario(List<Asistente> personas) {
        return personas.stream()
                .map(Asistente::getEventoId)
                .distinct()
                .map(eventos::findById)
                .flatMap(Optional::stream)
                .mapToInt(this::topeDeEvento)
                .min()
                .orElse(TOPE_POR_DEFECTO);
    }

    /** El vault manda; si no se puede leer la nota, vale lo que quedó en la fila del evento. */
    private int topeDeEvento(Evento evento) {
        try {
            return configuracion.load(evento.getSlug()).topeMensajesDia();
        } catch (RuntimeException e) {
            return evento.getTopeMensajesDia();
        }
    }

    private Decision rechazar(SolicitudEnvio solicitud, String telefono, MotivoDecision motivo,
                              String detalle) {
        auditar(Acciones.ENVIO_RECHAZADO, telefono, motivo, detalle, solicitud);
        return Decision.rechazado(motivo, detalle);
    }

    private Decision suprimir(SolicitudEnvio solicitud, String telefono) {
        String detalle = "El teléfono está en supresión global";
        auditar(Acciones.ENVIO_RECHAZADO, telefono, MotivoDecision.SUPRIMIDO, detalle, solicitud);
        return Decision.suprimido(MotivoDecision.SUPRIMIDO, detalle);
    }

    private Decision diferir(SolicitudEnvio solicitud, String telefono, MotivoDecision motivo,
                             String detalle) {
        auditar(Acciones.ENVIO_DIFERIDO, telefono, motivo, detalle, solicitud);
        return Decision.diferido(motivo, detalle);
    }

    private void auditar(String accion, String telefono, MotivoDecision motivo, String detalle,
                         SolicitudEnvio solicitud) {
        log.info("PolicyGate {} para {}: {} ({})", accion, telefono, motivo, detalle);
        auditoria.registrarSiempreConClave(ACTOR, accion, "TELEFONO", (UUID) null, telefono,
                motivo.name(), detalle(solicitud));
    }

    private String detalle(SolicitudEnvio solicitud) {
        return "{\"origen\":\"" + texto(solicitud.origen() == null ? null : solicitud.origen().name()) + "\",\"plantilla\":\""
                + texto(solicitud.plantilla()) + "\"}";
    }

    private String texto(String valor) {
        return valor == null ? "" : valor.replace("\"", "'");
    }
}
