package com.renaser.crm.renaser_crm.citas.aplicacion;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Cifra el permiso duradero del responsable (Google) antes de guardarlo: AES-256-GCM del JDK, un IV por valor y el id de la agenda como dato
 * adicional (un valor no se puede pegar en otra fila). La clave es {@code RENASER_GOOGLE_CLAVE_CIFRADO}: 32 bytes en base64 que genera el dueño.
 * Ninguna excepción lleva la clave ni el valor.
 */
public final class CifradoDeGoogle {

    private final SecretKeySpec clave;
    private final SecureRandom azar = new SecureRandom();

    public CifradoDeGoogle(String claveBase64) {
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(claveBase64 == null ? "" : claveBase64.strip());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("RENASER_GOOGLE_CLAVE_CIFRADO no es base64.");
        }
        if (bytes.length != 32) throw new IllegalStateException("RENASER_GOOGLE_CLAVE_CIFRADO debe ser de 32 bytes en base64.");
        this.clave = new SecretKeySpec(bytes, "AES");
    }

    public String cifrar(String valor, String agendaId) {
        try {
            byte[] iv = new byte[12];
            azar.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, clave, new GCMParameterSpec(128, iv));
            c.updateAAD(agendaId.getBytes(StandardCharsets.UTF_8));
            byte[] cifrado = c.doFinal(valor.getBytes(StandardCharsets.UTF_8));
            return "v1:" + Base64.getEncoder().encodeToString(ByteBuffer.allocate(iv.length + cifrado.length).put(iv).put(cifrado).array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("No se pudo cifrar el permiso.");
        }
    }

    public String descifrar(String guardado, String agendaId) {
        try {
            byte[] todo = Base64.getDecoder().decode(guardado.substring(3));
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, clave, new GCMParameterSpec(128, todo, 0, 12));
            c.updateAAD(agendaId.getBytes(StandardCharsets.UTF_8));
            return new String(c.doFinal(todo, 12, todo.length - 12), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | RuntimeException e) {
            throw new IllegalStateException("No se pudo descifrar el permiso: hay que reconectar el calendario.");
        }
    }

    /** Firma el {@code state} de la devolución de Google para que nadie conecte un calendario a la agenda de otro. */
    public String firmar(String texto) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(clave);
            return java.util.HexFormat.of().formatHex(mac.doFinal(texto.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
