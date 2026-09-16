/**
 * Envío de la entrada por correo.
 *
 * <p>Módulo deliberadamente sordo: no conoce {@code attendee}, ni {@code ticketing}, ni
 * {@code intake}. Recibe primitivos —a quién, cómo se llama, qué sesión, qué enlace, qué PNG— y
 * manda el mensaje. Quien lo llama es {@code api}, que ya tiene todas esas piezas en la mano
 * después de registrar.
 *
 * <p>Esa sordera es lo que lo mantiene fuera del grafo de dependencias entre módulos de dominio:
 * añadir el correo no acopla nada con nada.
 */
package com.renaser.crm.renaser_crm.correo;
