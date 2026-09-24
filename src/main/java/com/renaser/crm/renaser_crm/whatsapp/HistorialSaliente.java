package com.renaser.crm.renaser_crm.whatsapp;

import java.time.Instant;
import java.util.Optional;

import com.renaser.crm.renaser_crm.whatsapp.domain.TipoMensajeCanal;

/**
 * Qué fue lo último que le mandamos a un número. API pública del módulo {@code whatsapp}, de solo
 * lectura: el historial sigue siendo suyo y nadie más escribe en él.
 *
 * <p>Existe para que el bot no se repita: a un número desconocido que escribe tres veces seguidas
 * se le manda el menú una vez, no tres. Sin esto {@code agentclient} tendría que llevar su propia
 * memoria de envíos, que se pierde al reiniciar y no cuadra con lo que ve la consola.
 */
public interface HistorialSaliente {

    /** @param telefono E.164, como llega en {@code MensajeEntranteRecibido} */
    Optional<SalienteReciente> ultimo(String telefono);

    /**
     * @param texto lo que quedó escrito en la conversación (para un menú, cuerpo y opciones)
     * @param salio {@code false} si lo cortó el gate o lo rechazó Meta
     */
    record SalienteReciente(TipoMensajeCanal tipo, String texto, boolean salio, Instant en) {
    }
}
