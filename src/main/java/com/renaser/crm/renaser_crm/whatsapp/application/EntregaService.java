package com.renaser.crm.renaser_crm.whatsapp.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.whatsapp.domain.EntradaWebhook;
import com.renaser.crm.renaser_crm.whatsapp.domain.EstadoOutbox;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.MensajeRepository;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.WhatsAppOutboxRepository;

/**
 * Aplica al outbox los estados de entrega que llegan por webhook.
 *
 * <p>Es lo que convierte un «el proveedor lo aceptó» en un «le llegó» o un «falló». Sin esto,
 * {@code ACEPTADO} sería el estado final de todo y nadie sabría qué mensajes no llegaron.
 *
 * <p><b>Actualiza dos sitios, y ninguno duplica nada.</b> El outbox es el registro de envíos; el
 * historial de la conversación es lo que lee la consola. Los dos guardan el mismo
 * {@code wamid}, así que un {@code sent}, un {@code delivered} y un {@code read} del mismo
 * mensaje mueven el estado de las mismas dos filas — no crean copias del contenido.
 */
@Service
public class EntregaService {

    private static final Logger log = LoggerFactory.getLogger(EntregaService.class);

    private final WhatsAppOutboxRepository outbox;
    private final MensajeRepository mensajes;

    public EntregaService(WhatsAppOutboxRepository outbox, MensajeRepository mensajes) {
        this.outbox = outbox;
        this.mensajes = mensajes;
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

        // El mismo estado al historial, para que /conversaciones no tenga que consultar el outbox
        // ni el equipo tenga que abrir psql para saber si un mensaje llegó.
        mensajes.findByProviderMessageId(estado.providerMessageId()).ifPresent(mensaje -> {
            mensaje.setEstado(EstadoOutbox.valueOf(estado.estado().name()).name());
            if (estado.errorResumen() != null) {
                mensaje.setMotivo(estado.errorResumen());
            }
        });
    }
}
