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
        EntradaWebhook entrada;
        try {
            entrada = objectMapper.readValue(fila.getPayload(), tipo);
        } catch (JacksonException e) {
            throw new IllegalStateException("payload de inbox ilegible: " + e.getOriginalMessage(), e);
        }
        exigirCampos(entrada);
        return entrada;
    }

    /**
     * Un JSON sintácticamente válido puede seguir sin tener nada dentro: {@code "{}"} deserializa
     * en un {@code Mensaje} con todos los campos nulos, y el despachador revienta más adelante con
     * un {@code NullPointerException} pelado. Esa fila queda entonces en {@code ERROR} con el
     * motivo «NullPointerException: null», que no dice absolutamente nada de qué pasó.
     *
     * <p>En producción no debería ocurrir —{@code InboxEscritor} siempre serializa una entrada
     * real— pero es justo el caso que aparece cuando cambia la forma del payload entre despliegues
     * o cuando alguien toca la tabla a mano. Vale más un motivo legible que una traza.
     */
    private static void exigirCampos(EntradaWebhook entrada) {
        if (entrada instanceof EntradaWebhook.Mensaje m
                && (m.providerMessageId() == null || m.telefono() == null || m.tipo() == null)) {
            throw new IllegalStateException(
                    "payload de inbox incompleto: faltan campos obligatorios del mensaje "
                            + "(providerMessageId, telefono o tipo)");
        }
        if (entrada instanceof EntradaWebhook.Estado e
                && (e.providerMessageId() == null || e.estado() == null)) {
            throw new IllegalStateException(
                    "payload de inbox incompleto: faltan campos obligatorios del estado "
                            + "(providerMessageId o estado)");
        }
    }
}
