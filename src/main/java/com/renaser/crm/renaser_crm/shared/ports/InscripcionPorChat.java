package com.renaser.crm.renaser_crm.shared.ports;

import java.util.Optional;
import java.util.UUID;

/**
 * Sacar la entrada por WhatsApp: la persona escribe con el enlace del evento, se inscribe en la
 * conversación y recibe su QR. Lo implementa P2 {@code intake}; lo llama P1 antes que al agente.
 *
 * <p>Es determinista a propósito: inscribir a alguien no puede depender de cómo interpretó el
 * modelo una frase.
 */
public interface InscripcionPorChat {

    /**
     * @return la respuesta si el mensaje es parte de una inscripción (trae el código de un evento
     *         o continúa una que quedó a medias); vacío si no le toca y sigue el agente.
     */
    Optional<Respuesta> atender(String telefono, String texto);

    /** @param asistenteId null mientras la persona todavía no está inscrita. */
    record Respuesta(UUID asistenteId, String texto) {
    }
}
