package com.renaser.crm.renaser_crm.whatsapp.application;

import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.whatsapp.domain.EntradaWebhook;
import com.renaser.crm.renaser_crm.whatsapp.domain.TipoEntradaInbox;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.WhatsAppInboxEntity;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.WhatsAppInboxRepository;

/**
 * Alta de una recepción en el inbox, con la idempotencia que exige el contrato.
 *
 * <p>La comprobación previa cubre el caso normal; el {@code catch} cubre la carrera real entre
 * dos entregas simultáneas de Meta. La garantía de verdad es
 * {@code whatsapp_inbox.provider_message_id UNIQUE}, no el {@code exists}.
 *
 * <p><b>No es transaccional.</b> Capturar la violación dentro de la misma transacción que se va
 * a confirmar no sirve: ya quedó marcada para rollback y el commit falla igual. El
 * {@code INSERT} vive en {@link InboxInsercion}, en su propia transacción, para que un
 * duplicado no arrastre a las demás entradas del mismo webhook.
 */
@Service
public class InboxEscritor {

    private final WhatsAppInboxRepository inbox;
    private final InboxInsercion insercion;

    public InboxEscritor(WhatsAppInboxRepository inbox, InboxInsercion insercion) {
        this.inbox = inbox;
        this.insercion = insercion;
    }

    /**
     * @return {@code true} si la entrada es nueva, {@code false} si ya estaba (duplicado)
     */
    public boolean guardarSiEsNueva(EntradaWebhook entrada, String payloadJson) {
        String clave = entrada.claveIdempotencia();
        if (inbox.existsByProviderMessageId(clave)) {
            return false;
        }
        TipoEntradaInbox tipo = entrada instanceof EntradaWebhook.Estado
                ? TipoEntradaInbox.ESTADO
                : TipoEntradaInbox.MENSAJE;
        try {
            insercion.insertar(new WhatsAppInboxEntity(UUID.randomUUID(), clave, tipo,
                    entrada.telefono(), payloadJson));
            return true;
        } catch (DataIntegrityViolationException e) {
            return false;
        }
    }
}
