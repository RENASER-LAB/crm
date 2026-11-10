package com.renaser.crm.renaser_crm.seguimiento.dominio;

import java.util.Set;

/**
 * En qué va la atención de un interesado. {@code ENVIADO} y {@code BLOQUEADO} son finales: un caso bloqueado nunca se
 * envía (principio II) y uno enviado no se vuelve a enviar (nunca dos ofrecimientos del mismo evento).
 */
public enum EstadoCaso {
    SIN_ANALISIS,
    BORRADOR,
    ENVIADO,
    DESCARTADO,
    BLOQUEADO;

    private Set<EstadoCaso> destinos() {
        return switch (this) {
            case SIN_ANALISIS -> Set.of(BORRADOR, BLOQUEADO, DESCARTADO, SIN_ANALISIS);
            case BORRADOR -> Set.of(BORRADOR, SIN_ANALISIS, ENVIADO, DESCARTADO, BLOQUEADO);
            case DESCARTADO -> Set.of(BORRADOR, SIN_ANALISIS, BLOQUEADO);
            case ENVIADO, BLOQUEADO -> Set.of();
        };
    }

    public boolean puedePasarA(EstadoCaso nuevo) {
        return destinos().contains(nuevo);
    }

    /** @throws IllegalStateException si la transición no está permitida */
    public EstadoCaso pasarA(EstadoCaso nuevo) {
        if (!puedePasarA(nuevo)) {
            throw new IllegalStateException("Un caso " + this + " no puede pasar a " + nuevo);
        }
        return nuevo;
    }

    /** ¿Se le puede enviar algo? Solo con un borrador pendiente de decisión. */
    public boolean admiteEnvio() {
        return this == BORRADOR;
    }
}
