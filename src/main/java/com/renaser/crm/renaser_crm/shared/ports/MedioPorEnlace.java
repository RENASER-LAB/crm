package com.renaser.crm.renaser_crm.shared.ports;

import java.util.Objects;

/**
 * Una imagen, un video o un documento que WhatsApp descarga de un enlace (specs/019). A diferencia de
 * {@link MediaAdjunto}, los bytes no viajan: un video de 16 MB no cabe en el cuerpo de una petición. El enlace es
 * firmado y vence ({@link EnlacesDeArchivos}).
 *
 * @param nombreArchivo el que ve la persona en un documento; en imagen y video no se usa
 */
public record MedioPorEnlace(Tipo tipo, String enlace, String mime, String nombreArchivo) {

    public enum Tipo {
        IMAGEN("image"), VIDEO("video"), DOCUMENTO("document"),
        /** Spec 040: una nota de voz o un audio por enlace; WhatsApp no admite pie ni nombre de archivo en un audio. */
        AUDIO("audio");

        private final String deWhatsApp;

        Tipo(String deWhatsApp) {
            this.deWhatsApp = deWhatsApp;
        }

        /** El nombre del tipo en la API de WhatsApp ({@code image}, {@code video}, {@code document}, {@code audio}). */
        public String deWhatsApp() {
            return deWhatsApp;
        }
    }

    public MedioPorEnlace {
        Objects.requireNonNull(tipo, "tipo");
        if (enlace == null || !enlace.startsWith("https://") && !enlace.startsWith("http://")) {
            throw new IllegalArgumentException("El medio necesita un enlace http(s)");
        }
    }
}
