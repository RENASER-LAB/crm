package com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Component;

/**
 * Verificación de {@code X-Hub-Signature-256}.
 *
 * <p><b>Se firma sobre los BYTES ORIGINALES del cuerpo.</b> Parsear el JSON y volver a
 * serializarlo produce otros bytes —cambia el orden de claves, los espacios, el escapado de
 * Unicode— y la firma deja de coincidir. Es el error que cuesta una tarde entera.
 *
 * <p>La comparación es en tiempo constante: comparar con {@code equals} filtra información
 * por el tiempo de respuesta.
 */
@Component
public class MetaSignatureVerifier {

    private static final String ALGORITMO = "HmacSHA256";
    private static final String PREFIJO = "sha256=";

    /**
     * @param cuerpoCrudo bytes exactos recibidos, sin parsear
     * @param cabecera    valor de {@code X-Hub-Signature-256}, con el prefijo {@code sha256=}
     * @param appSecret   {@code META_APP_SECRET}
     */
    public boolean esValida(byte[] cuerpoCrudo, String cabecera, String appSecret) {
        if (cuerpoCrudo == null || cabecera == null || appSecret == null || appSecret.isBlank()) {
            return false;
        }
        if (!cabecera.startsWith(PREFIJO)) {
            return false;
        }
        byte[] recibida;
        try {
            recibida = HexFormat.of().parseHex(cabecera.substring(PREFIJO.length()).trim());
        } catch (IllegalArgumentException e) {
            return false;
        }
        byte[] esperada = firmar(cuerpoCrudo, appSecret);
        return MessageDigest.isEqual(esperada, recibida);
    }

    /** Expuesto para los tests: permite construir una firma válida sin duplicar el algoritmo. */
    public String cabeceraPara(byte[] cuerpoCrudo, String appSecret) {
        return PREFIJO + HexFormat.of().formatHex(firmar(cuerpoCrudo, appSecret));
    }

    private static byte[] firmar(byte[] cuerpoCrudo, String appSecret) {
        try {
            Mac mac = Mac.getInstance(ALGORITMO);
            mac.init(new SecretKeySpec(appSecret.getBytes(StandardCharsets.UTF_8), ALGORITMO));
            return mac.doFinal(cuerpoCrudo);
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 no disponible en esta JVM", e);
        }
    }
}
