package com.renaser.crm.renaser_crm.shared.ports;

import java.util.List;

/**
 * Salida hacia WhatsApp Cloud API.
 *
 * <p>Implementa <b>P1</b> ({@code whatsapp/}: {@code FakeWhatsAppGateway} en perfil {@code dev},
 * {@code CloudApiWhatsAppGateway} en real). Consumen <b>P1</b> {@code scheduling/} y
 * {@code agentclient/}.
 *
 * <p><b>P2 no usa este puerto.</b> P2 nunca envía WhatsApp: publica un evento de dominio
 * ({@code TicketEmitido}, {@code AsistenteConfirmado}, ...) y P1 decide el envío. Se declara aquí
 * porque {@code shared/ports} es el lugar único de los contratos entre módulos.
 *
 * <p>Todo envío debe haber pasado antes por {@link PolicyGate}.
 *
 * @return cada método devuelve el {@code providerMessageId} que asigna Meta.
 */
public interface WhatsAppGateway {

    String sendTemplate(String to, String plantilla, List<String> params);

    String sendImage(String to, byte[] png, String caption);

    String sendLocation(String to, double lat, double lng, String nombre);

    String sendText(String to, String texto);
}
