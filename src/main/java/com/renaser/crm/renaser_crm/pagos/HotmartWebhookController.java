package com.renaser.crm.renaser_crm.pagos;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * {@code POST /webhooks/hotmart}: los avisos de compra de Hotmart (webhook 2.0.0).
 *
 * <ul>
 *   <li>{@code 503} si no está configurado ({@code HOTMART_HOTTOK} vacío): queda apagado.</li>
 *   <li>{@code 401} si la cabecera {@code X-HOTMART-HOTTOK} no es el token de la cuenta (se compara en
 *       tiempo constante y nunca se registra).</li>
 *   <li>{@code 400} sin cuerpo o con un JSON ilegible; {@code 413} si pasa de 64 KB.</li>
 *   <li>{@code 200} si se procesó, se repitió o no es de compra. Un fallo al aplicarlo es {@code 500}:
 *       Hotmart reintenta, y como todo va en una transacción, el reintento lo aplica de cero.</li>
 * </ul>
 *
 * <p>Fuera de CORS ({@code /webhooks/**}) y del reenvío al front, como el webhook de WhatsApp.
 */
@RestController
@RequestMapping("/webhooks/hotmart")
public class HotmartWebhookController {

    private static final Logger log = LoggerFactory.getLogger(HotmartWebhookController.class);
    static final int MAX_BYTES = 64 * 1024;

    private final HotmartProperties propiedades;
    private final PagoHotmartService pagos;
    private final ObjectMapper json;

    public HotmartWebhookController(HotmartProperties propiedades, PagoHotmartService pagos, ObjectMapper json) {
        this.propiedades = propiedades;
        this.pagos = pagos;
        this.json = json;
    }

    @PostMapping
    public ResponseEntity<String> recibir(
            @RequestBody(required = false) byte[] cuerpo,
            @RequestHeader(name = "X-HOTMART-HOTTOK", required = false) String hottok) {
        if (!propiedades.habilitado()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
        if (!coincide(hottok, propiedades.hottok())) {
            log.warn("hotmart.webhook.token_invalido");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        if (cuerpo == null || cuerpo.length == 0) {
            return ResponseEntity.badRequest().build();
        }
        if (cuerpo.length > MAX_BYTES) {
            log.warn("hotmart.webhook.payload_excesivo bytes={}", cuerpo.length);
            return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).build();
        }
        JsonNode raiz;
        try {
            raiz = json.readTree(cuerpo);
        } catch (JacksonException e) {
            return ResponseEntity.badRequest().build();
        }
        if (raiz == null || !raiz.isObject()) {
            return ResponseEntity.badRequest().build();
        }
        PagoHotmartService.Resultado resultado = pagos.procesar(AvisoHotmart.desde(raiz));
        return ResponseEntity.ok(resultado.name());
    }

    /** Comparación en tiempo constante: el hottok es un secreto. */
    static boolean coincide(String recibido, String esperado) {
        if (recibido == null || esperado == null || esperado.isBlank()) {
            return false;
        }
        return MessageDigest.isEqual(recibido.getBytes(StandardCharsets.UTF_8), esperado.getBytes(StandardCharsets.UTF_8));
    }
}
