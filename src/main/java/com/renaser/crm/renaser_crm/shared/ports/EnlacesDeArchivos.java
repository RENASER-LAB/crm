package com.renaser.crm.renaser_crm.shared.ports;

import java.time.Instant;

/**
 * Un enlace HTTPS público, firmado y que vence, para que WhatsApp (Meta) descargue un archivo de una bienvenida
 * (specs/019). Se pide justo antes de enviar: nunca se guarda un enlace que después venza.
 *
 * <p>Determinista: la misma clave, tipo y vencimiento dan el mismo enlace. Un reintento del mismo envío arma la
 * misma solicitud y el servicio de conversación la reconoce como repetida, no como un conflicto.
 */
public interface EnlacesDeArchivos {

    String enlace(String clave, String mime, Instant vence);
}
