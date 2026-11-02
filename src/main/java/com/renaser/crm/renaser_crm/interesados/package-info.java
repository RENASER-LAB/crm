/**
 * Interesados de la landing (specs/026-interesados-landing): quien dejó su nombre y su celular, marcó la casilla y no
 * terminó de registrarse. El CRM guarda una fila por celular y evento, espera a que la persona termine de llenar
 * formularios, junta lo que sigue pendiente por número de WhatsApp y le pide <b>un</b> mensaje al bot por número.
 *
 * <p>Capas, como {@code pagos}: {@code dominio} (reglas puras, sin Spring ni base), {@code aplicacion} (un caso de uso por
 * clase), {@code infra} (SQL) y {@code web} (el endpoint público). Al bot se le habla por el puerto
 * {@code shared.ports.InteresAlBot}; los eventos, campañas, números y asistentes de otros módulos se leen por SQL en
 * {@code infra}, igual que {@code campanas.NumeroDelEvento}. Nadie más depende de este módulo, salvo
 * {@code conversationclient} para anotar la respuesta de la persona.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Interesados de la landing")
package com.renaser.crm.renaser_crm.interesados;
