package com.renaser.crm.renaser_crm.shared.dto;

import java.util.EnumSet;
import java.util.Set;

/**
 * Estado del asistente. Los siete valores del {@code Estado} de
 * {@code contracts/openapi-crm.yaml}, ni uno más.
 *
 * <p>La máquina vive aquí para que las transiciones válidas sean un dato y no una cadena de
 * {@code if}. Nadie fija el estado a mano: {@code attendee/AsistenteService} solo expone métodos
 * de transición y cada una escribe en {@code auditoria}.
 *
 * <p><b>{@link #BAJA} es terminal</b>: no tiene transiciones de salida, ni siquiera hacia un
 * registro nuevo.
 */
public enum Estado {

    REGISTRADO,
    CONFIRMADO,
    ASISTIO,
    RESPONDIO,
    CANCELADO,
    NO_SHOW,
    BAJA;

    private static final Set<Estado> NINGUNA = EnumSet.noneOf(Estado.class);

    /** Estados a los que se puede pasar desde éste. */
    public Set<Estado> siguientes() {
        return switch (this) {
            // ASISTIO directo: check-in manual de alguien que nunca confirmó.
            case REGISTRADO -> EnumSet.of(CONFIRMADO, CANCELADO, ASISTIO, BAJA);
            case CONFIRMADO -> EnumSet.of(ASISTIO, NO_SHOW, CANCELADO, BAJA);
            case ASISTIO -> EnumSet.of(RESPONDIO, BAJA);
            case RESPONDIO -> EnumSet.of(BAJA);
            // Cambió de idea: puede volver a confirmar.
            case CANCELADO -> EnumSet.of(CONFIRMADO, BAJA);
            // Escaneó tarde, después de que el job lo marcara.
            case NO_SHOW -> EnumSet.of(ASISTIO, BAJA);
            case BAJA -> NINGUNA;
        };
    }

    public boolean puedeIrA(Estado destino) {
        return siguientes().contains(destino);
    }

    public boolean esTerminal() {
        return this == BAJA;
    }
}
