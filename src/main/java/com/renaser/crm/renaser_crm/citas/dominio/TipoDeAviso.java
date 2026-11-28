package com.renaser.crm.renaser_crm.citas.dominio;

/** Los cinco avisos de una cita; cada uno tiene su plantilla en la agenda (FR-29). */
public enum TipoDeAviso {
    CONFIRMACION, PREPARACION, RECORDATORIO_LARGO, RECORDATORIO_CORTO, REAGENDAR;

    /** La clave con que la agenda guarda el nombre de su plantilla y su texto: el nombre del tipo. */
    public String clave() {
        return name();
    }
}
