/**
 * Vocabulario del canal: números, texto de baja, ids de botón y estados.
 *
 * <p>Se declara {@code @NamedInterface} para que {@code scheduling} y {@code agentclient}
 * puedan usarlo sin romper los límites de Spring Modulith. Es el lenguaje compartido de P1;
 * la infraestructura de Meta y la persistencia siguen siendo internas.
 */
@org.springframework.modulith.NamedInterface("dominio")
package com.renaser.crm.renaser_crm.whatsapp.domain;
