package com.renaser.crm.renaser_crm.ticketing;

import com.renaser.crm.renaser_crm.shared.events.AsistenteConfirmado;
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

    public TicketEmisionListener(TicketService tickets) {
        this.tickets = tickets;
    }

    @TransactionalEventListener(fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void alConfirmar(AsistenteConfirmado evento) {
        log.debug("Emitiendo tickets de {} para {} día(s)", evento.asistenteId(),
                evento.diaEventoIds().size());
        evento.diaEventoIds()
                .forEach(dia -> tickets.emitirSiFalta(evento.asistenteId(), dia));
    }
}
