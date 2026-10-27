package com.renaser.crm.renaser_crm.shared.ports;

/** Quién pide el envío. Queda en auditoría y en {@code whatsapp_outbox.origen}. */
public enum OrigenEnvio {
    /** Worker de {@code envio_programado}. */
    AGENDA,
    /** Respuesta redactada por el agente (LangGraph). */
    AGENTE,
    /** Respuesta fija cuando el agente no contesta o pide handoff. */
    FALLBACK,
    /**
     * Acción de un humano desde la consola de P3. Con texto libre es alguien del equipo contestando
     * en {@code /conversaciones}, y el gate lo trata como una respuesta (como {@link #MENU}); con
     * plantilla es escribir en frío y sigue las reglas de los envíos nuestros.
     */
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
    INSCRIPCION,
    /**
     * Respuesta del menú o de una respuesta configurada: lo que el bot contesta sin pasar por el
     * modelo a un «hola», a un botón que la persona tocó o a una pregunta que el equipo dejó
     * resuelta. Siempre responde a un mensaje recién llegado, así que el gate lo cuenta como
     * respuesta y, como a la inscripción, le deja contestar con texto o botones a un número que
     * todavía no es asistente (nunca con plantilla).
     */
    MENU,
    /**
     * La entrada que la persona compró, enviada cuando se confirma su pago aunque haya elegido «sin recibir
     * mensajes» (specs/021, D4). No es un mensaje nuestro sino la entrega de lo que pagó: el gate solo deja pasar
     * con este origen la plantilla de la entrada de un día que no ha pasado, y solo con el pago confirmado.
     * Ningún otro mensaje (recordatorio, ubicación, encuesta, bienvenida, la entrada con «¿vienes?») lo usa.
     */
    ENTREGA_PAGADA
}
