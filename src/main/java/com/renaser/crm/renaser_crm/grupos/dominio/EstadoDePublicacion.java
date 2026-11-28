package com.renaser.crm.renaser_crm.grupos.dominio;

import java.util.EnumSet;
import java.util.Set;

/**
 * El estado de una publicación del calendario (spec 044, G1). Una máquina pura: dice qué transiciones son válidas y qué puede hacer el
 * equipo en cada una. {@code PROGRAMADA → ENTREGADA → PUBLICADA}; {@code SIN_ADMIN} es «el grupo no tiene administradora» y vuelve a
 * {@code PROGRAMADA} al cargarla; {@code CANCELADA}, {@code PUBLICADA} y {@code FALLIDA} son finales.
 */
public enum EstadoDePublicacion {
    PROGRAMADA, ENTREGADA, PUBLICADA, CANCELADA, SIN_ADMIN, FALLIDA;

    public boolean puedePasarA(EstadoDePublicacion otro) {
        return siguientes().contains(otro);
    }

    private Set<EstadoDePublicacion> siguientes() {
        return switch (this) {
            case PROGRAMADA -> EnumSet.of(ENTREGADA, CANCELADA, SIN_ADMIN, FALLIDA);
            case SIN_ADMIN -> EnumSet.of(PROGRAMADA, CANCELADA);
            case ENTREGADA -> EnumSet.of(PUBLICADA, FALLIDA);
            case PUBLICADA, CANCELADA, FALLIDA -> EnumSet.noneOf(EstadoDePublicacion.class);
        };
    }

    /** Se puede editar, mover o cancelar solo lo que todavía no salió hacia la administradora. */
    public boolean editable() {
        return this == PROGRAMADA || this == SIN_ADMIN;
    }

    /** Lo que el bot tiene que atender: entregar lo programado y recordar o avisar de lo entregado sin marcar. */
    public boolean loAtiendeElPublicador() {
        return this == PROGRAMADA || this == ENTREGADA;
    }
}
