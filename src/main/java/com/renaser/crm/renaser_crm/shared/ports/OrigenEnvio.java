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
    CONSOLA
}
