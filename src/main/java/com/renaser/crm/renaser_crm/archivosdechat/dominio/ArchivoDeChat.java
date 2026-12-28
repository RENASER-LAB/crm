package com.renaser.crm.renaser_crm.archivosdechat.dominio;

import java.time.Instant;
import java.util.UUID;

/** Una fila de {@code crm.chat_archivo}: un archivo de un solo chat. {@code stickerId}, si es la copia de uno del equipo (spec 055). */
public record ArchivoDeChat(UUID id, UUID conversacionId, String clave, String clase, boolean notaDeVoz, String nombre, String mime, long bytes,
                            Integer ancho, Integer alto, Integer segundos, String estado, String envioClave, Instant enlaceVence,
                            Instant enviadoEn, Instant creadoEn, UUID stickerId) {

    public static final String SUBIENDO = "SUBIENDO";
    public static final String LISTO = "LISTO";
    public static final String BORRANDO = "BORRANDO";

    public boolean listo() {
        return LISTO.equals(estado);
    }

    /** El {@code Content-Type} con que se sirve. WhatsApp no acepta «audio/ogg» a secas: pide el códec. */
    public String tipoParaServir() {
        return "audio/ogg".equals(mime) ? "audio/ogg; codecs=opus" : "text/plain".equals(mime) ? "text/plain; charset=utf-8" : mime;
    }
}
