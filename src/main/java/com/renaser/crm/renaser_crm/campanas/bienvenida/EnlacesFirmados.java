package com.renaser.crm.renaser_crm.campanas.bienvenida;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.shared.ports.EnlacesDeArchivos;
import com.renaser.crm.renaser_crm.shared.ports.EnlacesDelChat;

/**
 * Enlaces {@code <api-base>/archivos/bienvenida?clave&mime&exp&firma}: la firma (HMAC-SHA256) cubre la clave, el
 * tipo y el vencimiento, así que nadie puede pedir otro archivo, cambiarle el tipo ni alargarle la vida.
 */
@Service
public class EnlacesFirmados implements EnlacesDeArchivos, EnlacesDelChat {

    private static final Logger log = LoggerFactory.getLogger(EnlacesFirmados.class);
    static final String RUTA = "/archivos/bienvenida";
    private static final String RUTA_CHAT = "/archivos/chat/";
    /** Ocupa el lugar de la clave en la firma: una de la bienvenida nunca abre un archivo del chat, ni al revés. */
    private static final String DEL_CHAT = "archivo-del-chat:v1";

    private final byte[] secreto;
    private final String base;
    private final Clock reloj;

    public EnlacesFirmados(@Value("${renaser.archivos.secreto:}") String secreto,
                           @Value("${renaser.campanas.api-base:http://localhost:8080}") String base, Clock reloj) {
        if (secreto == null || secreto.isBlank()) {
            byte[] azar = new byte[32];
            new SecureRandom().nextBytes(azar);
            this.secreto = azar;
            log.warn("archivos.secreto vacío: enlaces firmados con una clave al azar de este proceso");
        } else {
            this.secreto = secreto.getBytes(StandardCharsets.UTF_8);
        }
        this.base = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
        this.reloj = reloj;
    }

    /** Vence a {@code vigencia} de ahora: para la vista previa de la consola. */
    public String enlace(String clave, String mime, Duration vigencia) {
        return enlace(clave, mime, reloj.instant().plus(vigencia));
    }

    @Override
    public String enlace(String clave, String mime, Instant vence) {
        long exp = vence.getEpochSecond();
        return base + RUTA + "?clave=" + url(clave) + "&mime=" + url(mime) + "&exp=" + exp + "&firma="
                + firma(clave, mime, exp);
    }

    @Override
    public String enlace(UUID archivo, Instant vence) {
        long exp = vence.getEpochSecond();
        return base + RUTA_CHAT + archivo + "?exp=" + exp + "&firma=" + firma(DEL_CHAT, archivo.toString(), exp);
    }

    @Override
    public boolean valido(UUID archivo, long exp, String firma) {
        return valido(DEL_CHAT, archivo.toString(), exp, firma);
    }

    /** Vale si la firma coincide (en tiempo constante) y todavía no venció. */
    public boolean valido(String clave, String mime, long exp, String firma) {
        // Los segundos se comparan como número: una fecha enorme no cabe en un Instant.
        if (clave == null || mime == null || firma == null || exp <= reloj.instant().getEpochSecond()) {
            return false;
        }
        return MessageDigest.isEqual(firma(clave, mime, exp).getBytes(StandardCharsets.US_ASCII),
                firma.getBytes(StandardCharsets.US_ASCII));
    }

    private String firma(String clave, String mime, long exp) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secreto, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal((clave + "\n" + mime + "\n" + exp).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("HMAC-SHA256 no disponible", e);
        }
    }

    private static String url(String texto) {
        return URLEncoder.encode(texto, StandardCharsets.UTF_8);
    }
}
