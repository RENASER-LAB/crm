package com.renaser.crm.renaser_crm.agentes.dominio;

import java.util.Set;

/**
 * Estado de una tarea de agente y sus transiciones permitidas. La cola es de una tarea a la vez:
 * {@code PENDIENTE → EN_CURSO → LISTA | FALLIDA | PAUSADA_POR_TOPE}; de ahí solo se vuelve a {@code PENDIENTE}
 * (reintentar, regenerar o cuando se levanta el tope).
 */
public enum EstadoTarea {
    PENDIENTE,
    EN_CURSO,
    LISTA,
    FALLIDA,
    PAUSADA_POR_TOPE;

    private Set<EstadoTarea> destinos() {
        return switch (this) {
            case PENDIENTE -> Set.of(EN_CURSO, PAUSADA_POR_TOPE);
            // De EN_CURSO a PENDIENTE no se vuelve: una tarea interrumpida queda FALLIDA y se reintenta a mano.
            case EN_CURSO -> Set.of(LISTA, FALLIDA, PAUSADA_POR_TOPE);
            case LISTA, FALLIDA, PAUSADA_POR_TOPE -> Set.of(PENDIENTE);
        };
    }

    public boolean puedePasarA(EstadoTarea nuevo) {
        return destinos().contains(nuevo);
    }

    /** @throws IllegalStateException si la transición no está permitida */
    public EstadoTarea pasarA(EstadoTarea nuevo) {
        if (!puedePasarA(nuevo)) {
            throw new IllegalStateException("Una tarea " + this + " no puede pasar a " + nuevo);
        }
        return nuevo;
    }

    /** Se puede pedir de nuevo (botón «Reintentar»): ya terminó mal o quedó en pausa. */
    public boolean sePuedeReintentar() {
        return this == FALLIDA || this == PAUSADA_POR_TOPE;
    }

    /** Sigue en la cola o corriendo: la pantalla se refresca hasta que cambie. */
    public boolean enProceso() {
        return this == PENDIENTE || this == EN_CURSO;
    }
}
