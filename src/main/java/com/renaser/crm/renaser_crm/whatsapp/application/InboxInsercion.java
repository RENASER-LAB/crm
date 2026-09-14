package com.renaser.crm.renaser_crm.whatsapp.application;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.WhatsAppInboxEntity;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.WhatsAppInboxRepository;

/** El {@code INSERT} del inbox, aislado en su propia transacción. Ver {@link InboxEscritor}. */
@Service
public class InboxInsercion {

    private final WhatsAppInboxRepository inbox;

    public InboxInsercion(WhatsAppInboxRepository inbox) {
        this.inbox = inbox;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void insertar(WhatsAppInboxEntity fila) {
        inbox.saveAndFlush(fila);
    }
}
