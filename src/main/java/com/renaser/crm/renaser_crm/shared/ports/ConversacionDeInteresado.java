package com.renaser.crm.renaser_crm.shared.ports;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * La conversación de un interesado con el bot (spec 031, FR-005): sus últimos mensajes y si la ventana de 24 h de
 * WhatsApp sigue abierta. La conversación es del bot; el CRM solo la lee, para dársela al Analista de Seguimiento.
 * Lo implementa {@code conversationclient}. Nunca lanza: si el bot no contesta, devuelve vacío.
 */
public interface ConversacionDeInteresado {

    /** @param ventanaAbierta puede contestarse con texto libre (la persona escribió hace menos de 24 h) */
    record Hilo(List<AnalistaDeSeguimiento.Mensaje> mensajes, boolean ventanaAbierta) {
        public Hilo {
            mensajes = List.copyOf(mensajes);
        }

        public static Hilo sinConversacion() {
            return new Hilo(List.of(), false);
        }
    }

    /**
     * @param telefonoNormalizado E.164 con «+»
     * @param cuentaId            el número del bot por el que habla; nulo = cualquiera
     * @param maximo              cuántos mensajes como máximo, los más recientes
     */
    Optional<Hilo> de(String telefonoNormalizado, UUID cuentaId, int maximo);
}
