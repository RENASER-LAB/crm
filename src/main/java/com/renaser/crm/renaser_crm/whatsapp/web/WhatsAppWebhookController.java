package com.renaser.crm.renaser_crm.whatsapp.web;

import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.renaser.crm.renaser_crm.observabilidad.CanalMetricas;
import com.renaser.crm.renaser_crm.whatsapp.application.WebhookIngesta;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.MetaProperties;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.MetaSignatureVerifier;

/**
 * Webhook de WhatsApp. Dos verbos, dos responsabilidades.
 *
 * <p><b>GET</b>: handshake de Meta. Devuelve {@code hub.challenge} sólo si
 * {@code hub.verify_token} coincide. El token nunca se loguea, ni siquiera cuando falla.
 *
 * <p><b>POST</b>: verifica la firma sobre el <b>cuerpo crudo</b>, persiste y responde 200.
 * Nada de negocio antes del ACK: ni agente, ni respuestas, ni cambios de estado. Ese es el
 * error que hace que Meta reintente y acabe marcando el endpoint como caído.
 */
@RestController
@RequestMapping("/webhooks/whatsapp")
public class WhatsAppWebhookController {

    private static final Logger log = LoggerFactory.getLogger(WhatsAppWebhookController.class);
    private static final String MODO_SUSCRIPCION = "subscribe";

    private final MetaProperties propiedades;
    private final MetaSignatureVerifier verificador;
    private final WebhookIngesta ingesta;
    private final CanalMetricas metricas;

    public WhatsAppWebhookController(MetaProperties propiedades,
                                     MetaSignatureVerifier verificador,
                                     WebhookIngesta ingesta,
                                     CanalMetricas metricas) {
        this.propiedades = propiedades;
        this.verificador = verificador;
        this.ingesta = ingesta;
        this.metricas = metricas;
    }

    @GetMapping(produces = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<String> verificar(
            @RequestParam(name = "hub.mode", required = false) String modo,
            @RequestParam(name = "hub.verify_token", required = false) String token,
            @RequestParam(name = "hub.challenge", required = false) String challenge) {

        boolean modoCorrecto = MODO_SUSCRIPCION.equals(modo);
        boolean sinTokenConfigurado = propiedades.verifyToken() == null
                || propiedades.verifyToken().isBlank();
        boolean tokenCorrecto = coincide(token, propiedades.verifyToken());

        if (!modoCorrecto || !tokenCorrecto || challenge == null) {
            // Un 403 por token distinto y un 403 por token sin configurar son el mismo 403 desde
            // fuera, y se depuran de forma opuesta: uno se arregla en Meta y el otro en el
            // servidor. Distinguirlos aquí ahorra dar vueltas a la consola equivocada.
            if (sinTokenConfigurado) {
                log.error("""
                        whatsapp.webhook.sin_verify_token - el servidor NO tiene \
                        WEBHOOK_VERIFY_TOKEN configurado, asi que ningun handshake de Meta podra \
                        pasar. No es que el token no coincida: es que no hay ninguno.""");
            }
            log.warn("whatsapp.webhook.verificacion_rechazada modo_ok={} token_ok={} hay_challenge={}",
                    modoCorrecto, tokenCorrecto, challenge != null);
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        log.info("whatsapp.webhook.verificacion_ok");
        return ResponseEntity.ok(challenge);
    }

    @PostMapping
    public ResponseEntity<Void> recibir(
            @RequestBody(required = false) byte[] cuerpoCrudo,
            @RequestHeader(name = "X-Hub-Signature-256", required = false) String firma) {

        if (cuerpoCrudo == null || cuerpoCrudo.length == 0) {
            return ResponseEntity.badRequest().build();
        }
        if (cuerpoCrudo.length > propiedades.maxPayloadBytes()) {
            log.warn("whatsapp.webhook.payload_excesivo bytes={}", cuerpoCrudo.length);
            return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).build();
        }
        if (!verificador.esValida(cuerpoCrudo, firma, propiedades.appSecret())) {
            metricas.firmaInvalida();
            // Sin detalle: qué parte falló es información útil para quien está probando firmas.
            log.warn("whatsapp.webhook.firma_invalida bytes={}", cuerpoCrudo.length);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        try {
            ingesta.recibir(cuerpoCrudo);
        } catch (RuntimeException e) {
            // Un fallo guardando no puede convertirse en un 500 hacia Meta: reintentaría el
            // lote entero y el resto de entradas ya guardadas se duplicaría. Se registra y
            // se ACKea; lo que sí quedó persistido lo recoge el procesador.
            log.error("whatsapp.webhook.ingesta_fallida tipo={}", e.getClass().getSimpleName(), e);
        }
        return ResponseEntity.ok().build();
    }

    /** Comparación en tiempo constante: el verify token es un secreto. */
    private static boolean coincide(String recibido, String esperado) {
        if (recibido == null || esperado == null || esperado.isBlank()) {
            return false;
        }
        return MessageDigest.isEqual(
                recibido.getBytes(StandardCharsets.UTF_8),
                esperado.getBytes(StandardCharsets.UTF_8));
    }
}
