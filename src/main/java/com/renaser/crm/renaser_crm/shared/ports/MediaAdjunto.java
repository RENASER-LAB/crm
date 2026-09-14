package com.renaser.crm.renaser_crm.shared.ports;

/** Media a subir al proveedor. P1 la transporta; no la genera ni la interpreta. */
public record MediaAdjunto(byte[] contenido, String mimeType, String nombreArchivo) {

    public static MediaAdjunto png(byte[] contenido, String nombreArchivo) {
        return new MediaAdjunto(contenido, "image/png", nombreArchivo);
    }
}
