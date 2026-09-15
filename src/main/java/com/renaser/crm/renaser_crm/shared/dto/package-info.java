/**
 * DTOs y enums compartidos entre módulos: estados del asistente, códigos de error, tipos de
 * mensaje y resultados de escaneo.
 *
 * <p>Se declara {@code @NamedInterface} porque es superficie pública del módulo {@code shared}:
 * la usan {@code attendee}, {@code api}, {@code whatsapp} y {@code agentclient}.
 */
@org.springframework.modulith.NamedInterface("dto")
package com.renaser.crm.renaser_crm.shared.dto;
