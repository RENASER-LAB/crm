package com.renaser.crm.renaser_crm.redes.analisis.aplicacion;

/**
 * Cómo terminó una lectura. {@code COMPLETA}: se leyeron todas las cuentas que tocaban. {@code PARCIAL}: alguna falló o
 * Meta limitó el uso y quedaron cuentas sin leer. {@code FALLIDA}: ninguna.
 */
public enum EstadoLectura {
    EN_CURSO, COMPLETA, PARCIAL, FALLIDA
}
