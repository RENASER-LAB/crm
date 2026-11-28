package com.renaser.crm.renaser_crm.shared.ports;

import java.util.UUID;

/**
 * La opción de campaña «Al confirmarse el pago, marcar como cliente de la marca» (spec 040, C8). Lo implementa {@code clientes}; lo consume el
 * módulo de campañas para mostrarla y guardarla junto con el resto de la campaña, sin importar las tripas de {@code clientes}.
 */
public interface MarcaClienteAlPagar {

    /** Lo puesto a mano manda; si nunca se puso, está activada en las campañas de pago y apagada en las gratuitas. */
    boolean activaEn(UUID campanaId);

    void fijar(UUID campanaId, boolean activa);
}
