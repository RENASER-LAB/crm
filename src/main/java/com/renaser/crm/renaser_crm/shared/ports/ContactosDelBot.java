package com.renaser.crm.renaser_crm.shared.ports;

import java.util.List;
import java.util.UUID;

/**
 * Quiénes le escribieron al bot por WhatsApp (spec 024, {@code GET /v1/contactos}). El bot es la autoridad de quién
 * escribió; el CRM solo la lee. Lo implementa {@code conversationclient}.
 */
public interface ContactosDelBot {

    /** El bot no contestó algo utilizable. */
    final class NoDisponible extends RuntimeException {
        public NoDisponible(String motivo) {
            super(motivo);
        }
    }

    /** @param telefono E.164 con «+»; @param nombre el del chat o el del perfil; vacío si no lo hay */
    record Contacto(String telefono, String nombre) {
    }

    /**
     * Todas las personas con al menos un mensaje entrante en ese número, de la más reciente a la más antigua.
     *
     * @param cuentaId el número (cuenta del bot); nulo = el número principal
     * @throws NoDisponible si el bot no responde o contesta fuera de contrato
     */
    List<Contacto> deLaCuenta(UUID cuentaId);
}
