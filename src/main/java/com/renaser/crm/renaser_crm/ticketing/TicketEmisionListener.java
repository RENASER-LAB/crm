package com.renaser.crm.renaser_crm.ticketing;

import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.events.AsistenteConfirmado;
import com.renaser.crm.renaser_crm.shared.events.AsistentePidioReenvioQr;
import com.renaser.crm.renaser_crm.shared.events.HorarioDeDiaCambiado;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Al confirmar, un ticket por cada día inscrito. Escucha el evento propio de P2
 * {@link AsistenteConfirmado} en vez de que {@code attendee} llame a {@code ticketing}: así la
 * dependencia va en un solo sentido.
 */
@Component
public class TicketEmisionListener {

    private static final Logger log = LoggerFactory.getLogger(TicketEmisionListener.class);

    private final TicketService tickets;
    private final AuditoriaService auditoria;
    private final TicketCheckinRepository ticketsDelDia;

    public TicketEmisionListener(TicketService tickets, AuditoriaService auditoria,
                                 TicketCheckinRepository ticketsDelDia) {
        this.tickets = tickets;
        this.auditoria = auditoria;
        this.ticketsDelDia = ticketsDelDia;
    }

    @TransactionalEventListener(fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void alConfirmar(AsistenteConfirmado evento) {
        log.debug("Emitiendo tickets de {} para {} día(s)", evento.asistenteId(),
                evento.diaEventoIds().size());
        evento.diaEventoIds()
                .forEach(dia -> tickets.emitirSiFalta(evento.asistenteId(), dia));
    }

    /**
     * El día termina más tarde: las entradas ya repartidas valen hasta el nuevo fin. El QR lleva
     * su vencimiento firmado dentro y no se puede cambiar sin reenviarlo, así que en la puerta manda
     * el vencimiento de la fila si es posterior ({@code CheckinService}).
     */
    @TransactionalEventListener(fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void alCambiarHorario(HorarioDeDiaCambiado evento) {
        if (!evento.fin().isAfter(evento.finAntes())) {
            return;
        }
        List<TicketCheckin> vigentes = ticketsDelDia.findByDiaEventoIdAndInvalidadoEnIsNull(evento.diaEventoId());
        vigentes.forEach(t -> t.extenderHasta(evento.fin()));
        log.info("Horario del día {} cambiado: {} entrada(s) valen hasta {}", evento.diaEventoId(),
                vigentes.size(), evento.fin());
    }

    /** La persona pide su entrada otra vez. Cada ticket reemitido publica {@code TicketEmitido}. */
    @TransactionalEventListener(fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void alPedirReenvio(AsistentePidioReenvioQr evento) {
        int reemitidos = tickets.reemitirVigentes(evento.asistenteId(), evento.diaEventoId()).size();
        if (reemitidos == 0) {
            auditoria.registrar("agente", Acciones.ACCION_AGENTE_RECHAZADA, "ASISTENTE",
                    evento.asistenteId(), "SIN_TICKET_VIGENTE", "accion=REENVIAR_QR");
        }
        log.info("Reenvío de QR para {}: {} ticket(s) reemitido(s)", evento.asistenteId(), reemitidos);
    }
}
