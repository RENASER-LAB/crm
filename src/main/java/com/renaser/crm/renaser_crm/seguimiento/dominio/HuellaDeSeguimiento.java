package com.renaser.crm.renaser_crm.seguimiento.dominio;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

/** Las huellas SHA-256 del Seguimiento: de las señales, de lo que leyó la IA y de lo que aprobó una persona. */
public final class HuellaDeSeguimiento {

    private HuellaDeSeguimiento() {
    }

    public static String sha256(String texto) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(texto.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no está disponible en esta JVM", e);
        }
    }

    /** La aprobación queda ligada al texto final y al destinatario y evento exactos (FR-011). */
    public static String deAprobacion(String texto, String telefono, UUID eventoId) {
        return sha256(texto + "\n" + telefono + "\n" + eventoId);
    }
}
