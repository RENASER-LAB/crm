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

    /**
     * Plantilla con cabecera IMAGE — la que necesita {@code qr_acceso} segun
     * {@code contracts/templates.md}. El gateway sube la media al proveedor y referencia el id
     * resultante; quien llama no sabe como se genero el PNG.
     *
     * <p>Anadido por P1 el 15/09/2026: sin este metodo no hay forma de mandar el QR, porque Meta
     * exige subir la media antes y referenciarla en el componente de cabecera.
     */
    String sendTemplateConImagen(String to, String plantilla, List<String> params, MediaAdjunto imagen);

    String sendImage(String to, byte[] png, String caption);

    String sendLocation(String to, double lat, double lng, String nombre);

    String sendText(String to, String texto);

    /**
     * Botones o lista ({@code type: interactive}). Solo dentro de la ventana de 24 h: es una
     * respuesta, nunca un mensaje en frío.
     */
    default String sendInteractive(String to, MensajeInteractivo mensaje) {
        throw new UnsupportedOperationException("Este canal no manda mensajes interactivos");
    }

    /**
     * Imagen, video o documento por enlace, con pie opcional (specs/019). Solo dentro de la ventana de 24 h.
     * WhatsApp descarga el archivo del enlace: los bytes no pasan por aquí.
     */
    default String sendMedio(String to, MedioPorEnlace medio, String pie) {
        throw new UnsupportedOperationException("Este canal no manda archivos por enlace");
    }

    /** Plantilla aprobada con encabezado de imagen, video o documento por enlace (specs/019). */
    default String sendTemplateConMedio(String to, String plantilla, List<String> params, MedioPorEnlace medio) {
        throw new UnsupportedOperationException("Este canal no manda plantillas con archivo por enlace");
    }
}
