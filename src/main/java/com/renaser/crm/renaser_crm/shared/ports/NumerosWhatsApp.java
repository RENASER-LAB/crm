package com.renaser.crm.renaser_crm.shared.ports;

import java.util.List;
import java.util.UUID;

/**
 * Los números de WhatsApp que el bot tiene dados de alta (spec 025). Los números y sus tokens son del bot: el CRM
 * solo pregunta cuáles hay para que un evento elija los suyos. Lo implementa {@code conversationclient}.
 */
public interface NumerosWhatsApp {

    /**
     * @param cuentaId      la cuenta del bot (su {@code cuenta_canal.id})
     * @param numeroVisible dígitos con código de país, sin «+» (por ejemplo {@code 51969485100}); nulo mientras el
     *                      número está por conectar
     */
    record Numero(UUID cuentaId, String nombre, String numeroVisible) {
    }

    /** El bot no contestó. La API lo dice como 503 {@code bot_no_disponible}. */
    final class NoDisponible extends RuntimeException {
        public NoDisponible(String motivo) {
            super(motivo);
        }
    }

    /** Todos los números del bot. @throws NoDisponible si el bot no contesta */
    List<Numero> disponibles();

    /**
     * ¿Es el número principal (el de Renaser), el que usa la cuenta de WhatsApp por defecto del CRM? Las plantillas de ese
     * número se crean con la cuenta y el token del CRM, no por el bot (spec 032, FR-013). Por omisión, {@code false}.
     *
     * @throws NoDisponible si el bot no contesta
     */
    default boolean esPrincipal(UUID cuentaId) {
        return false;
    }
}
