/**
 * Grupos de WhatsApp por zona (specs/013-grupos-whatsapp): la lista que mantiene el equipo en Ajustes y el grupo
 * por defecto de un evento o el propio de una campaña.
 *
 * <p>Solo guarda en {@code crm.grupo_whatsapp} y en las columnas {@code grupo_whatsapp_id} de {@code evento} y
 * {@code campana} (por SQL: no importa esos módulos). Al bot llegan por el feed de publicaciones de siempre
 * ({@code conversationclient.PublicacionesConversacion}), que lee la tabla por SQL: el catálogo como
 * {@code grupos:catalogo} y el grupo efectivo de cada campaña. Quitar un grupo en uso lo desactiva, no lo borra.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Grupos de WhatsApp")
package com.renaser.crm.renaser_crm.grupos;
