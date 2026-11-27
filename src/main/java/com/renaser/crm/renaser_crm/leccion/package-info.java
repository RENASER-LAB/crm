/**
 * Lecciones de una campaña (spec 044, G5, G6): una pieza opcional (audio, video, PDF o imagen de la biblioteca) más una pregunta obligatoria,
 * en un día y hora relativos a la inscripción. Aquí viven la lección, su validador y su gestión; programarlas y enviarlas es de
 * {@code scheduling}, que las lee por un puerto de {@code shared.ports}. Nace apagado: sin {@code campana.lecciones_activas}, nada se programa.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Lecciones")
package com.renaser.crm.renaser_crm.leccion;
