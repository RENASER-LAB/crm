/**
 * A/B de mensajes (spec 043, R25): el bot dice qué variante le salió a cada persona en un paso con dos redacciones y el CRM, dueño de la etapa,
 * compara la etapa al enviar con la de 48 horas después. Nada se cambia solo: declarar «ganadora» solo informa; adoptarla es un cambio del
 * informe del coach que aprueba una persona. Capas: {@code dominio} (reglas puras), {@code aplicacion}, {@code infraestructura} y {@code web}.
 * Nace apagado: sin envíos, el panel está vacío y el bot manda los flujos como siempre.
 */
@org.springframework.modulith.ApplicationModule(displayName = "A/B de mensajes")
package com.renaser.crm.renaser_crm.experimentos;
