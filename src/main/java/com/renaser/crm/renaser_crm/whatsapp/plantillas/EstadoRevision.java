package com.renaser.crm.renaser_crm.whatsapp.plantillas;

import com.renaser.crm.renaser_crm.shared.ports.EstadoPlantilla;

/** El estado de una plantilla en la revisión de Meta, en palabras de la consola. */
public enum EstadoRevision {
    EN_REVISION,
    APROBADA,
    RECHAZADA,
    PAUSADA,
    DESACTIVADA;

    /**
     * {@code status} de Graph API o {@code event} del webhook. Lo que no se reconoce queda
     * {@code EN_REVISION}: nunca se da por aprobada una plantilla por no entender la respuesta.
     */
    public static EstadoRevision deMeta(String valor) {
        if (valor == null) {
            return EN_REVISION;
        }
        return switch (valor.trim().toUpperCase()) {
            case "APPROVED" -> APROBADA;
            case "REJECTED", "DELETED", "PENDING_DELETION", "LIMIT_EXCEEDED" -> RECHAZADA;
            case "PAUSED", "FLAGGED" -> PAUSADA;
            case "DISABLED" -> DESACTIVADA;
            default -> EN_REVISION; // PENDING, IN_APPEAL, REINSTATED…
        };
    }

    /** Lo que lee el gate antes de cada envío (tabla {@code plantilla}, V1). */
    EstadoPlantilla paraElGate() {
        return switch (this) {
            case APROBADA -> EstadoPlantilla.APROBADA;
            case EN_REVISION -> EstadoPlantilla.PENDIENTE;
            default -> EstadoPlantilla.RECHAZADA;
        };
    }
}
