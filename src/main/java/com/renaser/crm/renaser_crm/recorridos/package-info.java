/**
 * Conversación del bot por campaña (specs/012-flujos-por-campana): el flujo de cada campaña (pasos, mensajes
 * aprobados y botones), sus versiones inmutables y la proyección de dónde va cada persona.
 *
 * <p>El CRM es la autoridad de la campaña, de sus textos y de sus versiones; el bot, de la conversación. Por eso
 * lo publicado llega al bot por el feed de siempre ({@code conversationclient.PublicacionesConversacion}, que lo lee
 * por SQL como {@code recorrido:<campana_id>}), y lo que el bot informa de cada persona
 * ({@code recorrido.cambio}) aquí solo se proyecta: nunca decide nada. Las tablas de otros módulos (campaña,
 * eventos, plantillas) se leen por SQL, no se importan.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Conversación del bot por campaña")
package com.renaser.crm.renaser_crm.recorridos;
