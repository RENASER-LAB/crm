package com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * El formato en que la credencial de una cuenta viaja del CRM al portero (specs/014, contrato del catálogo) y
 * que el portero (Python, {@code portero/cifrado.py}) descifra. Los dos lados tienen que ser IDÉNTICOS:
 * <ul>
 *   <li>AES-GCM, nonce aleatorio de <b>12 bytes</b>, etiqueta de 128 bits, <b>sin datos asociados (AAD)</b>;</li>
 *   <li>el valor es {@code base64(nonce ‖ texto cifrado ‖ etiqueta)}, sin prefijo;</li>
 *   <li>la clave es {@code REDES_CLAVE_TRANSITO}: 16, 24 o 32 bytes en base64 (se recomienda 32).</li>
 * </ul>
 * No es el formato en reposo ({@link com.renaser.crm.renaser_crm.redes.aplicacion.CifradoDeTokens}, con AAD y
 * prefijo {@code v1:}): el portero no conoce la clave de reposo. {@code CifradoTransitoTest} fija el formato con
 * un vector que la prueba del portero repite, y una credencial nunca sale en un mensaje de error.
 */
public class CifradoTransito {

    static final int BYTES_NONCE = 12;
    static final int BITS_ETIQUETA = 128;

    private final SecretKeySpec clave;
    private final SecureRandom azar = new SecureRandom();

    public CifradoTransito(String claveBase64) {
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(claveBase64 == null ? "" : claveBase64.strip());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("REDES_CLAVE_TRANSITO tiene que ser base64.");
        }
        if (bytes.length != 16 && bytes.length != 24 && bytes.length != 32) {
            throw new IllegalArgumentException("REDES_CLAVE_TRANSITO tiene que ser de 16, 24 o 32 bytes en base64.");
        }
        this.clave = new SecretKeySpec(bytes, "AES");
    }

    public String cifrar(String claro) {
        byte[] nonce = new byte[BYTES_NONCE];
        azar.nextBytes(nonce);
        return cifrar(claro, nonce);
    }

    /** Con el nonce dado: solo para fijar el formato en las pruebas. */
    public String cifrar(String claro, byte[] nonce) {
        try {
            Cipher aes = Cipher.getInstance("AES/GCM/NoPadding");
            aes.init(Cipher.ENCRYPT_MODE, clave, new GCMParameterSpec(BITS_ETIQUETA, nonce));
            byte[] cifrado = aes.doFinal(claro.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(ByteBuffer.allocate(nonce.length + cifrado.length).put(nonce).put(cifrado).array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("No se pudo cifrar la credencial para el portero.");
        }
    }

    /** Lo que haría el portero; en el CRM solo sirve para probar el contrato. */
    public String descifrar(String cifrada) {
        byte[] todo = Base64.getDecoder().decode(cifrada);
        if (todo.length <= BYTES_NONCE + 16) throw new IllegalArgumentException("Credencial cifrada demasiado corta.");
        try {
            Cipher aes = Cipher.getInstance("AES/GCM/NoPadding");
            aes.init(Cipher.DECRYPT_MODE, clave, new GCMParameterSpec(BITS_ETIQUETA, todo, 0, BYTES_NONCE));
            return new String(aes.doFinal(todo, BYTES_NONCE, todo.length - BYTES_NONCE), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException e) {
            throw new IllegalArgumentException("Credencial no descifrable con la clave de tránsito.");
        }
    }

    /** Ni la clave ni su longitud. */
    @Override
    public String toString() {
        return "CifradoTransito[AES-GCM]";
    }
}
