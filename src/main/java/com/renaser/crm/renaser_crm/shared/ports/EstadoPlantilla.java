package com.renaser.crm.renaser_crm.shared.ports;

/**
 * Estado de una plantilla en Meta. Lo resuelve {@link ChannelPolicy#estadoDe(String)} (P1).
 * Lo consume el paso 5 del {@link PolicyGate} (P2).
 */
public enum EstadoPlantilla {
    APROBADA,
    PENDIENTE,
    RECHAZADA,
    DESCONOCIDA
}
