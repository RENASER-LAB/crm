package com.renaser.crm.renaser_crm.redes.analisis.aplicacion;

/** El camino de una explicación: pedida, en manos de la IA, y por fin lista, fallida o bloqueada por el Validador. */
public enum EstadoExplicacion {
    PENDIENTE, EN_CURSO, LISTA, FALLIDA, BLOQUEADA;

    /** Si todavía puede cambiar: pedir otra vez con las mismas cifras devuelve esta y no abre otra. */
    public boolean enMarcha() {
        return this == PENDIENTE || this == EN_CURSO;
    }
}
