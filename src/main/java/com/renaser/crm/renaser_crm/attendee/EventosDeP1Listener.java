package com.renaser.crm.renaser_crm.attendee;

import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.events.AsistenteCancelo;
import com.renaser.crm.renaser_crm.shared.events.AsistenteConfirmo;
import com.renaser.crm.renaser_crm.shared.events.AsistenteEligioDias;
import com.renaser.crm.renaser_crm.shared.events.AsistentePidioReenvioQr;
import com.renaser.crm.renaser_crm.shared.events.EstadoEntregaActualizado;
import com.renaser.crm.renaser_crm.shared.events.FlowRespondido;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Lo que P1 trae del canal (botones, flows, acuses) y del agente, aplicado al dominio.
 *
 * <p><b>Nada se ejecuta sin validar contra el estado actual.</b> La validación la hace la máquina
 * de estados: un {@code AsistenteConfirmo} sobre alguien en {@code BAJA} se rechaza y queda
 * auditado. Esto cubre también las {@code acciones[]} que el agente propone y P1 publica como
 * eventos: son propuestas, no órdenes.
 *
 * <p>{@code fallbackExecution = true} para que los eventos publicados fuera de una transacción
 * (tests, componentes de P1 sin transacción) también lleguen.
 */
@Component
public class EventosDeP1Listener {

    private static final Logger log = LoggerFactory.getLogger(EventosDeP1Listener.class);
    private static final String ACTOR = "evento-p1";
    private static final String FLOW_DIAS = "seleccion_dias";
    private static final String FLOW_FEEDBACK = "feedback_evento";

    private final AsistenteService asistenteService;
    private final AsistenteRepository asistentes;
    private final DiaEventoRepository dias;
    private final FeedbackRepository feedbacks;
    private final ContactoLookup contactos;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public EventosDeP1Listener(AsistenteService asistenteService, AsistenteRepository asistentes,
                               DiaEventoRepository dias, FeedbackRepository feedbacks,
                               ContactoLookup contactos, AuditoriaService auditoria, Clock reloj) {
        this.asistenteService = asistenteService;
        this.asistentes = asistentes;
        this.dias = dias;
        this.feedbacks = feedbacks;
        this.contactos = contactos;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    /** Botón {@code CONFIRMO} o acción {@code CONFIRMAR_ASISTENCIA}: confirma y emite tickets. */
    @TransactionalEventListener(fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void alConfirmar(AsistenteConfirmo evento) {
        ResultadoTransicion resultado = asistenteService.confirmar(evento.asistenteId(),
                evento.diaEventoId(), ACTOR, "BOTON_CONFIRMO");
        log.debug("AsistenteConfirmo {} → {}", evento.asistenteId(), resultado);
    }

    /**
     * Pedir la entrada es decir «voy»: quien estaba {@code REGISTRADO} pasa a {@code CONFIRMADO},
     * como con el botón. Es lo que manda el formulario al terminar, y para llegar ahí la persona ya
     * marcó «Sí, me comprometo». Cualquier otro estado se queda como está: quien canceló, pidió la
     * baja o ya entró no se reconfirma por pedir un QR.
     */
    @TransactionalEventListener(fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void alPedirEntrada(AsistentePidioReenvioQr evento) {
        boolean registrado = asistentes.findById(evento.asistenteId())
                .map(a -> a.getEstado() == Estado.REGISTRADO)
                .orElse(false);
        if (registrado) {
            ResultadoTransicion resultado = asistenteService.confirmar(evento.asistenteId(), null, ACTOR,
                    "PIDIO_ENTRADA");
            log.debug("AsistentePidioReenvioQr {} → {}", evento.asistenteId(), resultado);
        }
    }

    /** Botón {@code NO_PODRE} o acción {@code CANCELAR_ASISTENCIA}. */
    @TransactionalEventListener(fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void alCancelar(AsistenteCancelo evento) {
        ResultadoTransicion resultado = asistenteService.cancelar(evento.asistenteId(), ACTOR,
                "BOTON_NO_PODRE");
        log.debug("AsistenteCancelo {} → {}", evento.asistenteId(), resultado);
    }

    /** Acción {@code ELEGIR_DIAS} del agente: el mismo efecto que el Flow {@code seleccion_dias}. */
    @TransactionalEventListener(fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void alElegirDias(AsistenteEligioDias evento) {
        Optional<Asistente> encontrado = asistentes.findById(evento.asistenteId());
        if (encontrado.isEmpty() || encontrado.get().getEstado().esTerminal()) {
            auditoria.registrar(ACTOR, Acciones.ACCION_AGENTE_RECHAZADA, "ASISTENTE",
                    evento.asistenteId(), "ASISTENTE_INVALIDO", "accion=ELEGIR_DIAS");
            return;
        }
        aplicarDias(encontrado.get(), evento.diaEventoIds(), "accion=ELEGIR_DIAS");
    }

    /** Flows {@code seleccion_dias} y {@code feedback_evento}. */
    @TransactionalEventListener(fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void alResponderFlow(FlowRespondido evento) {
        Optional<Asistente> encontrado = asistentes.findById(evento.asistenteId());
        if (encontrado.isEmpty() || encontrado.get().getEstado().esTerminal()) {
            auditoria.registrar(ACTOR, Acciones.ACCION_AGENTE_RECHAZADA, "ASISTENTE",
                    evento.asistenteId(), "ASISTENTE_INVALIDO", "flow=" + evento.flowId());
            return;
        }
        Asistente asistente = encontrado.get();
        switch (evento.flowId() == null ? "" : evento.flowId()) {
            case FLOW_DIAS -> aplicarDias(asistente, idsDeDias(evento.datos().get("dias")),
                    "flow=" + FLOW_DIAS);
            case FLOW_FEEDBACK -> aplicarFeedback(asistente, evento.datos());
            default -> auditoria.registrar(ACTOR, Acciones.ACCION_AGENTE_RECHAZADA, "ASISTENTE",
                    asistente.getId(), "FLOW_DESCONOCIDO", "flow=" + evento.flowId());
        }
    }

    /** Acuse del proveedor: última vez que se le habló. */
    @TransactionalEventListener(fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void alActualizarEntrega(EstadoEntregaActualizado evento) {
        contactos.asistenteDe(evento.providerMessageId()).ifPresentOrElse(
                asistenteId -> asistenteService.registrarContacto(asistenteId, reloj.instant()),
                () -> log.debug("Sin asistente para providerMessageId {}",
                        evento.providerMessageId()));
    }

    /**
     * Deja la inscripción en los días elegidos que sean <b>de su evento</b>. Un id de otro evento
     * existe en la tabla, así que comprobar solo que exista inscribiría a la persona en un
     * evento al que nunca se registró.
     */
    private void aplicarDias(Asistente asistente, Collection<UUID> propuestos, String origen) {
        List<UUID> delEvento = dias.findByEventoIdOrderByFechaAsc(asistente.getEventoId()).stream()
                .map(DiaEvento::getId)
                .filter(propuestos::contains)
                .toList();
        if (delEvento.isEmpty()) {
            auditoria.registrar(ACTOR, Acciones.ACCION_AGENTE_RECHAZADA, "ASISTENTE",
                    asistente.getId(), "SIN_DIAS_VALIDOS", origen);
            return;
        }
        asistenteService.actualizarDias(asistente.getId(), delEvento, ACTOR);
    }

    private void aplicarFeedback(Asistente asistente, Map<String, Object> datos) {
        Integer calificacion = entero(datos.get("calificacion"));
        String bien = texto(datos.get("bien"));
        String mejorar = texto(datos.get("mejorar"));
        feedbacks.findByAsistenteId(asistente.getId())
                .ifPresentOrElse(
                        f -> f.actualizar(calificacion, bien, mejorar, reloj.instant()),
                        () -> feedbacks.save(new Feedback(asistente.getId(),
                                asistente.getEventoId(), calificacion, bien, mejorar,
                                reloj.instant())));
        auditoria.registrar(ACTOR, Acciones.FEEDBACK_RECIBIDO, "ASISTENTE", asistente.getId(),
                null, "{\"calificacion\":" + calificacion + "}");
        ResultadoTransicion resultado = asistenteService.marcarRespondio(asistente.getId(), ACTOR,
                "FLOW_FEEDBACK");
        log.debug("Feedback de {} → {}", asistente.getId(), resultado);
    }

    /** Los ids llegan como texto desde el Flow; se descarta lo que no sea un UUID. */
    private List<UUID> idsDeDias(Object crudo) {
        List<UUID> ids = new ArrayList<>();
        if (crudo instanceof Iterable<?> lista) {
            for (Object item : lista) {
                try {
                    ids.add(item instanceof UUID uuid ? uuid : UUID.fromString(String.valueOf(item)));
                } catch (IllegalArgumentException e) {
                    log.debug("Id de día inválido en el flow: {}", item);
                }
            }
        }
        return ids;
    }

    private Integer entero(Object valor) {
        if (valor instanceof Number n) {
            return n.intValue();
        }
        try {
            return valor == null ? null : Integer.valueOf(String.valueOf(valor).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String texto(Object valor) {
        return valor == null ? null : String.valueOf(valor);
    }
}
