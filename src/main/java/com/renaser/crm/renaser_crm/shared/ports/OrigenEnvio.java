package com.renaser.crm.renaser_crm.shared.ports;

/** Quién pide el envío. Queda en auditoría y en {@code whatsapp_outbox.origen}. */
public enum OrigenEnvio {
    /** Worker de {@code envio_programado}. */
    AGENDA,
    /** Respuesta redactada por el agente (LangGraph). */
    AGENTE,
    /** Respuesta fija cuando el agente no contesta o pide handoff. */
    FALLBACK,
    /** Acción de un humano desde la consola de P3. */
    CONSOLA,
    /**
     * Algo que la propia persona pidió —su entrada otra vez— y sale por la agenda. Responde a
     * ella, no es iniciativa nuestra: el gate lo trata como una respuesta y no gasta el tope.
     */
    A_PEDIDO,
    /**
     * La conversación para sacar la entrada por WhatsApp. Es lo único que el gate deja responder
     * a un número que todavía no es asistente: nos acaba de escribir y está pidiendo inscribirse.
     */
    INSCRIPCION
}
