/**
 * Agendas de citas uno a uno (spec 040, C7): horarios semanales por agenda, citas sin choques, avisos (confirmación, recordatorios,
 * preparación y reagendar) por la cola del bot con origen {@code AGENDA}, reagendar, asistencia y etapa «Cita». Un Google Calendar opcional por
 * agenda ({@code CalendarioDeResponsable}) apagado hasta que haya credenciales.
 *
 * <p>No usa {@code envio_programado} (atada a la inscripción de un asistente): los avisos viven en {@code cita_aviso} y salen por la ruta del
 * bot, que decide baja, ventana de 24 h, horario de contacto y plantillas aprobadas. Solo agrega: sin agendas el CRM se comporta como antes.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Agendas y citas")
package com.renaser.crm.renaser_crm.citas;
