package com.renaser.crm.renaser_crm.correo;

import java.time.LocalDate;

/**
 * Lo que hace falta para mandarle a alguien su entrada. Todo primitivo: este módulo no conoce
 * ninguna entidad del dominio.
 *
 * <p>Lleva el <b>token</b>, no el enlace ya montado. El enlace depende de dónde esté desplegada
 * la aplicación, y eso lo sabe la configuración de este módulo, no quien registra.
 *
 * @param destinatario correo de la persona. Si viene vacío, no se manda nada.
 * @param nombre       nombre completo tal y como lo escribió en la landing.
 * @param sesion       etiqueta de la sesión elegida, o {@code null} si no se sabe.
 * @param fecha        día del evento.
 * @param token        token firmado del ticket. Es lo que se dibuja en el QR y lo que viaja
 *                     dentro del pase del enlace.
 */
public record EntradaPorCorreo(
        String destinatario,
        String nombre,
        String sesion,
        LocalDate fecha,
        String token) {

    public boolean tieneDestinatario() {
        return destinatario != null && !destinatario.isBlank();
    }

    public boolean tieneToken() {
        return token != null && !token.isBlank();
    }
}
