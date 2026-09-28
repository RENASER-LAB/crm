package com.renaser.crm.renaser_crm.shared.ports;

/**
 * El interruptor general del bot, que el equipo pulsa en {@code /bot}: por ejemplo, cuando sale una
 * campaña que el CRM todavía no sabe atender y la gente la atiende una persona por otro número.
 *
 * <p>En pausa no sale <b>ninguna respuesta automática</b>. Sí sigue todo lo que no es el bot
 * contestando: los mensajes se guardan y se ven en {@code /conversaciones}, la baja se respeta,
 * los botones de las plantillas cambian el estado y la agenda manda lo programado.
 *
 * <p>Implementa <b>P2</b> ({@code attendee}). Consumen <b>P1</b> ({@code agentclient}) y la
 * inscripción por chat ({@code intake}).
 */
public interface PausaDelBot {

    boolean enPausa();
}
