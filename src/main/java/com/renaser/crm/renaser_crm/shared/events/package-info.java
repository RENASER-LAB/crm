/**
 * Eventos de dominio publicados como {@code ApplicationEvent} de Spring.
 *
 * <p>Fuente de verdad: {@code contracts/events.md}. Dueño del contrato: P2.
 * Estos records fueron materializados por P1 en la hora 0 porque la carpeta estaba vacía
 * y bloqueaba a todos (permiso explícito: copiar fielmente lo ya congelado en
 * {@code contracts/}, sin añadir lógica).
 *
 * <p>Regla del contrato: <b>P1 nunca escribe en tablas de P2; publica evento.
 * P2 nunca envía WhatsApp; publica evento o llama al puerto.</b>
 */
@org.springframework.modulith.NamedInterface("events")
package com.renaser.crm.renaser_crm.shared.events;
