package com.renaser.crm.renaser_crm.interesados.dominio;

/** Hasta dónde llegó la persona en un evento. REGISTRADO no existe aquí: es tener un asistente ({@code INSCRITO}). */
public enum Etapa {
    DATOS, DIA;

    /** La más avanzada: la etapa nunca baja. */
    public Etapa max(Etapa otra) {
        return compareTo(otra) >= 0 ? this : otra;
    }
}
