package com.renaser.crm.renaser_crm.whatsapp.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import com.renaser.crm.renaser_crm.whatsapp.domain.EntradaWebhook;
import com.renaser.crm.renaser_crm.whatsapp.domain.TipoEntradaInbox;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.WhatsAppInboxEntity;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.WhatsAppInboxRepository;

/**
 * Las transacciones del procesamiento del inbox, separadas del worker que las orquesta.
 *
 * <p>Están en su propio bean porque {@code @Transactional} sobre una llamada a {@code this} no
 * pasa por el proxy y no haría nada. Es el bug silencioso clásico de los workers.
 */
@Service
public class InboxTransaccion {

    private final WhatsAppInboxRepository inbox;
    private final InboundDespachador despachador;
    private final ObjectMapper objectMapper;

    public InboxTransaccion(WhatsAppInboxRepository inbox,
                            InboundDespachador despachador,
                            ObjectMapper objectMapper) {
        this.inbox = inbox;
        this.despachador = despachador;
        this.objectMapper = objectMapper;
    }

    /**
     * Reclamo con {@code FOR UPDATE SKIP LOCKED}: dos instancias del backend nunca procesan la
     * misma entrada. La transacción es corta y no hace ninguna llamada de red.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public List<UUID> reclamar(int limite) {
        List<UUID> ids = inbox.idsParaReclamar(limite);
        if (!ids.isEmpty()) {
            inbox.reclamar(ids, Instant.now());
        }
        return ids;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int liberarAbandonados(Instant limite) {
        return inbox.liberarAbandonados(limite);
    }

    /**
     * Una entrada, una transacción. Los eventos publicados aquí llegan a los
     * {@code @TransactionalEventListener(AFTER_COMMIT)} cuando la fila ya quedó en
     * {@code PROCESADO}: nadie reacciona a algo que todavía podría deshacerse.
     *
     * @return la clave de idempotencia procesada, para el log del worker
     */
    @Transactional
    public String procesar(UUID inboxId) {
        WhatsAppInboxEntity fila = inbox.findById(inboxId).orElseThrow(
                () -> new IllegalStateException("inbox " + inboxId + " desapareció tras reclamarlo"));
        despachador.despachar(deserializar(fila));
        fila.marcarProcesado();
        return fila.getProviderMessageId();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void marcarError(UUID inboxId, String resumen) {
        inbox.findById(inboxId).ifPresent(f -> f.marcarError(resumen));
    }

    /**
     * El tipo concreto sale de {@code tipo_entrada}, no de metadatos dentro del JSON: la
     * columna ya lo sabe y así el payload guardado no arrastra nombres de clases Java.
     */
    private EntradaWebhook deserializar(WhatsAppInboxEntity fila) {
        Class<? extends EntradaWebhook> tipo = fila.getTipoEntrada() == TipoEntradaInbox.ESTADO
                ? EntradaWebhook.Estado.class
                : EntradaWebhook.Mensaje.class;
        try {
            return objectMapper.readValue(fila.getPayload(), tipo);
        } catch (JacksonException e) {
            throw new IllegalStateException("payload de inbox ilegible: " + e.getOriginalMessage(), e);
        }
    }
}
