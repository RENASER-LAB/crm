/**
 * Escalamiento de alertas (spec 042, R20): la lista ordenada de responsables de una marca (o de uno de sus números), con un jefe, y los minutos
 * a los que avisa a cada uno cuando un pase a humano queda sin atender. Es dato de la marca: el bot lo recibe en la publicación
 * {@code marca:<id>} ({@code facts.escalamiento}) y es quien manda las alertas. Nace <b>apagado</b>; sin regla, la marca publica lo de antes.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Escalamiento de alertas")
package com.renaser.crm.renaser_crm.escalamiento;
