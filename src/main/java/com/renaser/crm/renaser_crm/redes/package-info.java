/**
 * Redes sociales: lee de Meta las cuentas de Instagram del equipo, sin escribir nunca en ellas, y guarda
 * en sus tablas la última copia buena y las ideas del pipeline de contenido
 * (specs/006-redes-sociales).
 *
 * <p>La clave de Meta solo vive en la configuración del servidor ({@link RedesProperties}): nunca llega al
 * navegador, a una URL ni a un registro. Es otra app de Meta que la de WhatsApp, y no usa nada de
 * {@code whatsapp}. Hacia afuera tiene un puerto propio, el lector de Instagram, real o falso según
 * {@code renaser.redes.modo}. De las campañas solo guarda el id y pregunta por el puerto
 * {@code shared.ports.EstadoDeCampanas}.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Redes sociales")
package com.renaser.crm.renaser_crm.redes;
