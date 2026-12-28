/**
 * Los archivos que el equipo manda desde el chat (spec 053): recibir la subida, comprobar qué es de verdad, guardarla en el almacén, darle a
 * WhatsApp un enlace firmado para bajarla y volver a mostrarla en el historial. La lista de chats, el envío y sus acuses siguen siendo del bot;
 * aquí solo se sabe de qué chat es cada archivo. También los stickers del equipo (spec 055), que se mandan como un archivo más. {@code api} usa {@link ArchivosDeChat}; nadie más.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Archivos del chat")
package com.renaser.crm.renaser_crm.archivosdechat;
