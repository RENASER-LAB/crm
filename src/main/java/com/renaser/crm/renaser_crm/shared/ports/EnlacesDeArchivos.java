package com.renaser.crm.renaser_crm.shared.ports;

import java.time.Duration;

/**
 * Un enlace HTTPS público, firmado y que vence, para que WhatsApp (Meta) descargue un archivo de una bienvenida
 * (specs/019). Se pide justo antes de enviar: nunca se guarda un enlace que después venza.
 */
public interface EnlacesDeArchivos {

    String enlace(String clave, String mime, Duration vigencia);
}
