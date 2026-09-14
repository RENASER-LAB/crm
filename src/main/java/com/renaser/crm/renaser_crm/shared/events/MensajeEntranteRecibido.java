package com.renaser.crm.renaser_crm.shared.events;

import java.util.Map;
import java.util.UUID;

/**
 * Publica P1 {@code whatsapp} · escucha P1 {@code agentclient}.
 *
 * <p>{@code asistenteId} puede ser {@code null}: el mensaje entra por número y la resolución
 * a asistente depende de un puerto de lectura de P2. Un entrante no resuelto <b>no se pierde</b>,
 * queda persistido en {@code whatsapp_inbox}.
 */
public record MensajeEntranteRecibido(
        UUID conversacionId,
        String telefono,
        UUID asistenteId,
        TipoMensajeEntrante tipo,
        String texto,
        String botonId,
        Map<String, Object> flowDatos,
        String providerMessageId) {
}
