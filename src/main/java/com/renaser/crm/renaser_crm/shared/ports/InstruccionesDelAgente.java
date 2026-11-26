package com.renaser.crm.renaser_crm.shared.ports;

import java.util.Optional;
import java.util.UUID;

/**
 * Las instrucciones del agente de una marca con sus versiones, vistas desde el coach (spec 043, C-06). Lo implementa {@code agente} sobre
 * {@code GestionAgente}: aplicar y revertir un cambio usan el mismo versionado de la 041 (guardar y restaurar), sin otro.
 */
public interface InstruccionesDelAgente {

    Optional<Integer> versionVigente(UUID marcaId);

    /** El texto de las instrucciones vigentes; vacío si la marca no tiene agente. */
    Optional<String> instrucciones(UUID marcaId);

    /**
     * Guarda las instrucciones como versión nueva (los textos fijos se conservan).
     *
     * @param versionBase la versión con que se generó el cambio; si ya no es la vigente, 409 {@code version_desactualizada} y no se aplica nada
     * @return la versión que nació
     */
    int guardar(UUID marcaId, Integer versionBase, String instrucciones, String actor);

    /** Vuelve a la versión {@code n}: crea una versión nueva copia de la n. @return la versión que nació */
    int restaurar(UUID marcaId, int n, String actor);
}
