package com.renaser.crm.renaser_crm.shared.ports;

import java.util.UUID;

/**
 * ¿Se le puede programar mensajes a la persona? ({@code consent} lo implementa). Es falso solo para quien se inscribió
 * «sin recibir mensajes» (specs/021) y no escribió ACEPTO: tiene un consentimiento no aceptado y ninguno aceptado.
 * La baja y la revocación las sigue decidiendo el filtro de envío, como antes.
 */
public interface ConsentimientoVigente {

    boolean tiene(UUID asistenteId);
}
