package com.renaser.crm.renaser_crm.api.dto;

/**
 * Qué pasó con un mensaje escrito desde la consola.
 *
 * <p>Siempre llega con {@code 200}: que el gate diga que no es una respuesta normal del negocio,
 * no un error de la petición. El intento queda en el hilo igual, con su motivo.
 *
 * @param estado  {@code ENVIADO}, {@code RECHAZADO}, {@code SUPRIMIDO}, {@code DIFERIDO} o
 *                {@code FALLIDO}: el vocabulario de {@code ResultadoEnvio}
 * @param motivo  por qué no salió, dicho para quien atiende y no para quien programa. Nulo si salió
 */
public record EnvioConsola(String estado, String motivo) {
}
