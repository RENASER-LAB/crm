package com.renaser.crm.renaser_crm.shared.ports;

import java.util.Optional;
import java.util.UUID;

/**
 * <b>PROPUESTA P1 — requiere aprobación de P2. No está en {@code contracts/}.</b>
 *
 * <p>HUECO A del análisis: {@code AsistenteConfirmado} trae {@code asistenteId} y
 * {@code diaEventoIds[]}, pero para enviar un WhatsApp hacen falta teléfono, nombre y evento;
 * y P1 tiene prohibido leer las tablas de P2. Este es el mínimo necesario.
 *
 * <p>Resuelve además §20 (mensajes de Meta llegan por número, no por asistente) y devuelve
 * exactamente el {@code contexto} que exige {@code contracts/openapi-agent.yaml}, de modo que
 * un solo puerto cubre agenda, webhook y agente sin duplicar lecturas.
 *
 * <p>Implementa P2 · consumen P1 {@code scheduling}, {@code whatsapp} y {@code agentclient}.
 */
public interface MessagingContextSource {

    Optional<MessagingContext> loadForMessaging(UUID asistenteId);

    /** Resolución inversa para el inbound. {@code empty} = número desconocido. */
    Optional<MessagingContext> porTelefono(String telefonoE164);

    /**
     * El número de WhatsApp por el que debe salir lo que se le manda a esta persona (spec 025): la cuenta del bot por
     * la que se inscribió o, si no, la del primer número de su evento. Vacío = el principal de siempre.
     */
    default Optional<UUID> cuentaWhatsapp(UUID asistenteId) {
        return Optional.empty();
    }
}
