/**
 * Lo que el bot sabe en general: preguntas frecuentes que no son de un evento («¿dónde quedan?»),
 * escritas y aprobadas desde Ajustes de la consola (specs/011-consola-unica-facil, research R5).
 *
 * <p>Solo guarda en {@code crm.conocimiento_faq}. Al bot llegan por el feed de publicaciones de
 * siempre ({@code conversationclient.PublicacionesConversacion}), que las lee por SQL como
 * {@code faq:<id>}; retirar es un tombstone, nunca un borrado. De ese módulo solo usa la pregunta
 * «¿el bot ya consultó esta revisión?».
 */
@org.springframework.modulith.ApplicationModule(displayName = "Conocimiento del bot")
package com.renaser.crm.renaser_crm.conocimiento;
