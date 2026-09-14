package com.renaser.crm.renaser_crm.whatsapp.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.whatsapp.domain.EntradaWebhook;
import com.renaser.crm.renaser_crm.whatsapp.domain.EstadoOutbox;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.WhatsAppOutboxRepository;

/**
 * Aplica al outbox los estados de entrega que llegan por webhook.
 *
 * <p>Es lo que convierte un «el proveedor lo aceptó» en un «le llegó» o un «falló». Sin esto,
 * {@code ACEPTADO} sería el estado final de todo y nadie sabría qué mensajes no llegaron.
 */
@Service
public class EntregaService {

    private static final Logger log = LoggerFactory.getLogger(EntregaService.class);

    private final WhatsAppOutboxRepository outbox;

    public EntregaService(WhatsAppOutboxRepository outbox) {
        this.outbox = outbox;
    }

    public void registrar(EntradaWebhook.Estado estado) {
        outbox.findByProviderMessageId(estado.providerMessageId())
                .ifPresentOrElse(
                        fila -> {
                            fila.actualizarEntrega(EstadoOutbox.valueOf(estado.estado().name()));
                            if (estado.errorResumen() != null) {
                                fila.setMotivo(estado.errorResumen());
                            }
                        },
                        () -> log.info("whatsapp.inbound.estado_sin_outbox providerMessageId={}",
                                estado.providerMessageId()));
    }
}
