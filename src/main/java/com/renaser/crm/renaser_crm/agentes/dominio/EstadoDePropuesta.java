package com.renaser.crm.renaser_crm.agentes.dominio;

import java.util.Set;

/**
 * Estado de una propuesta de mejora (spec 032): {@code PENDIENTE → APROBADA → HECHA}, o {@code PENDIENTE → DESCARTADA}.
 * Aprobar la deja como tarea del equipo (no se ejecuta sola); la medición arranca al marcarla {@code HECHA}.
 */
public enum EstadoDePropuesta {
    PENDIENTE,
    APROBADA,
    HECHA,
    DESCARTADA;

    private Set<EstadoDePropuesta> destinos() {
        return switch (this) {
            case PENDIENTE -> Set.of(APROBADA, DESCARTADA);
            case APROBADA -> Set.of(HECHA);
            case HECHA, DESCARTADA -> Set.of();
        };
    }

    public boolean puedePasarA(EstadoDePropuesta nuevo) {
        return destinos().contains(nuevo);
    }

    /** @throws IllegalStateException si la transición no está permitida */
    public EstadoDePropuesta pasarA(EstadoDePropuesta nuevo) {
        if (!puedePasarA(nuevo)) {
            throw new IllegalStateException("Una propuesta " + this + " no puede pasar a " + nuevo);
        }
        return nuevo;
    }
}
