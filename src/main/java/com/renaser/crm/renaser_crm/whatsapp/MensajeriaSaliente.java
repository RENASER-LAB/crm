package com.renaser.crm.renaser_crm.whatsapp;

/**
 * <b>El único camino de salida del sistema.</b> API pública del módulo {@code whatsapp}.
 *
 * <p>Lo usan {@code scheduling} y {@code agentclient}. Nadie —ni el worker, ni el agente, ni
 * el fallback— llama a {@code WhatsAppGateway} por su cuenta: aquí dentro está la llamada
 * obligatoria a {@code PolicyGate} y el registro en outbox.
 *
 * <p>Si hubiera un segundo camino, uno de los dos se olvidaría de verificar. Por eso hay uno.
 */
public interface MensajeriaSaliente {

    ResultadoEnvio enviar(PeticionEnvio peticion);
}
