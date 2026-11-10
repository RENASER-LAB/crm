/**
 * Calificación y Seguimiento de interesados (specs/031-calificacion-seguimiento): a quién atender primero entre quienes
 * dejaron sus datos en la landing, recibieron el mensaje único de la spec 026 y no terminaron de inscribirse, por qué, y
 * con un borrador listo que <b>solo sale si una persona lo aprueba</b>.
 *
 * <p>Dos pasos. La <b>calificación</b> es un puntaje de 0 a 100 con su desglose, calculado sin IA con reglas puras y pesos
 * de configuración ({@code renaser.seguimiento.pesos.*}). La <b>lectura</b> la hace el Analista de Seguimiento del
 * {@code agent-service} (puerto {@code shared.ports.AnalistaDeSeguimiento}): etiquetas de un conjunto cerrado con la frase
 * de la conversación que las respalda, un ajuste de hasta ±10 puntos y un borrador. El Validador de este módulo (reglas
 * puras) revisa todo lo que devuelve la IA: lo que no cita una frase real o pasa el tope se descarta.
 *
 * <p>Capas, como {@code agentes}: {@code dominio} (reglas puras), {@code aplicacion} (un caso de uso por clase),
 * {@code infraestructura} (SQL y trabajos en segundo plano) y {@code web} (rutas bajo {@code /api/admin/seguimiento},
 * detrás del {@code basic_auth} de Caddy). Los datos de otros módulos (interesados, eventos, pagos, cupos, consentimientos)
 * se leen por SQL en {@code infraestructura}, igual que {@code interesados} y {@code agentes}; al bot se le habla por
 * {@code shared.ports.InteresAlBot}, el mismo camino del mensaje único, que aplica el calendario de contacto, los topes y
 * la ventana de 24 h.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Calificación y seguimiento de interesados")
package com.renaser.crm.renaser_crm.seguimiento;
