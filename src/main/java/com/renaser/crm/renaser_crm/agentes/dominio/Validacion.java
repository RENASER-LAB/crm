package com.renaser.crm.renaser_crm.agentes.dominio;

/**
 * El veredicto del Validador.
 *
 * @param detalle qué se encontró, <b>sin repetir datos personales</b> (un teléfono o un correo nunca se copia aquí)
 */
public record Validacion(ResultadoValidacion resultado, Regla regla, String detalle) {

    public static Validacion ok() {
        return new Validacion(ResultadoValidacion.AUTOMATICO, Regla.OK, null);
    }
}
