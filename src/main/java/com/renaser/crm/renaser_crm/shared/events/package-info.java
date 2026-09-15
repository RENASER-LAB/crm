/**
 * Eventos de dominio internos de Spring ({@code ApplicationEvent}), espejo exacto de
 * {@code contracts/events.md}.
 *
 * <p>Todos son {@code record} inmutables. Se publican con {@code ApplicationEventPublisher} y se
 * escuchan con {@code @TransactionalEventListener} (después del commit del publicador).
 *
 * <p>Regla: <b>P1 nunca escribe en tablas de P2</b> — publica evento. <b>P2 nunca envía
 * WhatsApp</b> — publica evento o llama al puerto.
 */
@org.springframework.modulith.NamedInterface("events")
package com.renaser.crm.renaser_crm.shared.events;
