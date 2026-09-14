package com.renaser.crm.renaser_crm.shared.ports;

import java.util.Optional;
import java.util.UUID;

/**
 * Configuración del evento leída del vault. Implementa <b>P2</b> · consumen P1
 * {@code scheduling} y P2.
 *
 * <p>{@link #porDiaEvento(UUID)} es una EXTENSIÓN P1 sobre el contrato §2.4: los eventos
 * {@code AsistenteConfirmado} y {@code TicketEmitido} traen ids de día, no el slug, y P1 no
 * puede leer la tabla {@code dia_evento} de P2 para traducirlos.
 */
public interface EventConfigSource {

    Optional<EventConfig> load(String slug);

    /** EXTENSIÓN P1: resuelve el evento a partir de uno de sus días. */
    Optional<EventConfig> porDiaEvento(UUID diaEventoId);
}
