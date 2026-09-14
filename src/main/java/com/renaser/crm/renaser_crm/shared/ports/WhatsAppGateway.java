package com.renaser.crm.renaser_crm.shared.ports;

import java.util.List;

/**
 * Salida hacia el proveedor de WhatsApp. Implementa P1 · consumen P1 {@code scheduling},
 * P1 {@code agentclient} y P2 {@code api}.
 *
 * <p><b>Nadie llama a este puerto directamente.</b> Todo envío pasa antes por
 * {@link PolicyGate}; el único camino de salida es
 * {@code whatsapp.MensajeriaSaliente}.
 *
 * <p>Los parámetros de plantilla van en {@link List} y no en {@code Map} <b>a propósito</b>:
 * {@code contracts/templates.md} fija el <i>orden</i> de {@code {{1}}…{{n}}} y una lista lo
 * hace imposible de romper por accidente.
 */
public interface WhatsAppGateway {

    /**
     * @param to       destinatario en E.164 sin '+' ni separadores, como lo exige Graph API
     * @param plantilla nombre exacto de {@code contracts/templates.md}
     * @param params   valores de {@code {{1}}…{{n}}} <b>en orden</b>
     * @return id del mensaje en el proveedor
     */
    String sendTemplate(String to, String plantilla, List<String> params);

    /**
     * Plantilla con cabecera IMAGE — la que necesita {@code qr_acceso}.
     * El gateway sube la media al proveedor y referencia el id resultante; quien llama
     * no sabe cómo se generó el PNG.
     */
    String sendTemplateConImagen(String to, String plantilla, List<String> params, MediaAdjunto imagen);

    String sendText(String to, String texto);

    String sendImage(String to, byte[] png, String caption);

    String sendLocation(String to, double lat, double lng, String nombre);
}
