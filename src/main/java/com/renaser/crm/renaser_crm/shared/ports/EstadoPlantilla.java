package com.renaser.crm.renaser_crm.shared.ports;

/** Estado de aprobación de una plantilla en Meta ({@code docs/09-arquitectura-corregida.md} §6.3). */
public enum EstadoPlantilla {
    BORRADOR,
    EN_REVISION,
    APROBADA,
    RECHAZADA,
    /** La plantilla no está registrada en la base de canal. Nunca se asume aprobada. */
    DESCONOCIDA
}
