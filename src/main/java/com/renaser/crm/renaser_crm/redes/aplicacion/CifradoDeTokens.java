package com.renaser.crm.renaser_crm.redes.aplicacion;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Cifra y descifra los permisos de la cuenta de TikTok antes de guardarlos (specs/007, research R4;
 * FR-003). AES-256-GCM del JDK, sin dependencias nuevas:
 * <ul>
 *   <li>un IV aleatorio de 12 bytes por valor y la etiqueta de 128 bits;</li>
 *   <li>como dato adicional (AAD) va el {@code open_id} de la cuenta, para que un valor cifrado no se pueda
 *       pegar en otra fila;</li>
 *   <li>se guarda como texto {@code v1:<base64(iv‖cifrado)>}: texto y no {@code bytea} porque las pruebas
 *       corren la migración sobre H2. El {@code v1} deja cambiar el formato sin romper lo guardado.</li>
 * </ul>
 *
 * <p>La clave es {@code RENASER_REDES_TIKTOK_CLAVE_CIFRADO}: 32 bytes en base64 que el dueño genera en la
 * propia instancia. Ninguna excepción de esta clase lleva la clave, el valor ni el cifrado en su mensaje.
 * Si un valor no se puede descifrar (se cambió la clave, o alguien lo tocó), {@link Indescifrable}: la
 * conexión pasa a «Reconectar TikTok».
 *
 * <p>Sin estado más allá de la clave: segura entre hilos (cada operación crea su {@link Cipher}).
 */
public class CifradoDeTokens {

    static final String PREFIJO = "v1:";
    static final int BYTES_CLAVE = 32;
    static final int BYTES_IV = 12;
    static final int BITS_ETIQUETA = 128;
    private static final String ALGORITMO = "AES/GCM/NoPadding";

    private final SecretKeySpec clave;
    private final SecureRandom azar;

    /**
     * @param claveBase64 32 bytes en base64 (la de {@code openssl rand -base64 32})
     * @throws ClaveInvalida si está vacía, no es base64 o no son 32 bytes
     */
    public CifradoDeTokens(String claveBase64) {
        this(claveBase64, new SecureRandom());
    }

    CifradoDeTokens(String claveBase64, SecureRandom azar) {
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(claveBase64 == null ? "" : claveBase64.strip());
        } catch (IllegalArgumentException e) {
            throw new ClaveInvalida();
        }
        if (bytes.length != BYTES_CLAVE) throw new ClaveInvalida();
        this.clave = new SecretKeySpec(bytes, "AES");
        this.azar = azar;
    }

    /**
     * Una clave aleatoria que solo vive en memoria, para el modo {@code fake} sin clave configurada: lo
     * cifrado con ella no sobrevive a un reinicio, y entonces la conexión ficticia pide reconectar.
     */
    public static CifradoDeTokens temporal() {
        byte[] bytes = new byte[BYTES_CLAVE];
        SecureRandom azar = new SecureRandom();
        azar.nextBytes(bytes);
        return new CifradoDeTokens(Base64.getEncoder().encodeToString(bytes), azar);
    }

    /**
     * @param valor  el permiso, en claro
     * @param openId la cuenta a la que pertenece; va como AAD
     * @return {@code v1:<base64(iv‖cifrado)>}
     */
    public String cifrar(String valor, String openId) {
        if (valor == null || openId == null) throw new IllegalArgumentException("Falta el valor o la cuenta que cifrar.");
        byte[] iv = new byte[BYTES_IV];
        azar.nextBytes(iv);
        try {
            Cipher aes = Cipher.getInstance(ALGORITMO);
            aes.init(Cipher.ENCRYPT_MODE, clave, new GCMParameterSpec(BITS_ETIQUETA, iv));
            aes.updateAAD(openId.getBytes(StandardCharsets.UTF_8));
            byte[] cifrado = aes.doFinal(valor.getBytes(StandardCharsets.UTF_8));
            byte[] todo = ByteBuffer.allocate(iv.length + cifrado.length).put(iv).put(cifrado).array();
            return PREFIJO + Base64.getEncoder().encodeToString(todo);
        } catch (GeneralSecurityException e) {
            // No pasa con AES-GCM en un JDK normal; aun así, sin el mensaje del proveedor.
            throw new IllegalStateException("No se pudo cifrar el permiso de TikTok.");
        }
    }

    /**
     * @param cifrado lo que devolvió {@link #cifrar}
     * @param openId  la misma cuenta con que se cifró
     * @throws Indescifrable si no tiene el formato, se cifró con otra clave, para otra cuenta, o se tocó
     */
    public String descifrar(String cifrado, String openId) {
        if (cifrado == null || openId == null || !cifrado.startsWith(PREFIJO)) throw new Indescifrable();
        byte[] todo;
        try {
            todo = Base64.getDecoder().decode(cifrado.substring(PREFIJO.length()));
        } catch (IllegalArgumentException e) {
            throw new Indescifrable();
        }
        if (todo.length <= BYTES_IV) throw new Indescifrable();
        try {
            Cipher aes = Cipher.getInstance(ALGORITMO);
            aes.init(Cipher.DECRYPT_MODE, clave, new GCMParameterSpec(BITS_ETIQUETA, todo, 0, BYTES_IV));
            aes.updateAAD(openId.getBytes(StandardCharsets.UTF_8));
            return new String(aes.doFinal(todo, BYTES_IV, todo.length - BYTES_IV), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException e) {
            throw new Indescifrable();
        }
    }

    /** Ni la clave ni su longitud. */
    @Override
    public String toString() {
        return "CifradoDeTokens[AES-256-GCM, " + PREFIJO + "]";
    }

    /** La clave de cifrado configurada no sirve. Un error de configuración: el mensaje no la enseña. */
    public static final class ClaveInvalida extends IllegalArgumentException {

        public ClaveInvalida() {
            super("RENASER_REDES_TIKTOK_CLAVE_CIFRADO tiene que ser de 32 bytes en base64.");
        }
    }

    /** Un permiso guardado que no se puede descifrar. El mensaje no lleva el valor ni el cifrado. */
    public static final class Indescifrable extends RuntimeException {

        public Indescifrable() {
            super("No se pudo descifrar el permiso guardado de TikTok: hay que reconectar la cuenta.");
        }
    }
}
