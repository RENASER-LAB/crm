package com.renaser.crm.renaser_crm.shared.ports;

import java.util.UUID;

/**
 * ¿La persona tiene un consentimiento aceptado y no revocado para que le escribamos? ({@code consent} lo implementa).
 * Quien se inscribió «sin recibir mensajes» (specs/021) no lo tiene: la agenda no le programa nada proactivo.
 */
public interface ConsentimientoVigente {

    boolean tiene(UUID asistenteId);
}
