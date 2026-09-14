package com.renaser.crm.renaser_crm.whatsapp.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import com.renaser.crm.renaser_crm.observabilidad.CanalMetricas;
import com.renaser.crm.renaser_crm.whatsapp.domain.EntradaWebhook;
import com.renaser.crm.renaser_crm.whatsapp.domain.Telefono;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.MetaWebhookParser;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.MetaWebhookPayload;

/**
 * Lo único que ocurre antes del ACK 200: parsear y persistir.
 *
 * <p><b>Aquí no hay negocio.</b> No se publica ningún evento de dominio, no se llama al
 * agente, no se manda ninguna respuesta. Meta espera un 200 rápido; todo lo demás lo hace
 * {@code InboxProcesador} leyendo de la tabla. Si el proceso muere justo después del 200,
 * la entrada sigue en {@code whatsapp_inbox} y se procesa al arrancar.
 */
@Service
public class WebhookIngesta {

    private static final Logger log = LoggerFactory.getLogger(WebhookIngesta.class);

    private final ObjectMapper objectMapper;
    private final MetaWebhookParser parser;
    private final InboxEscritor escritor;
    private final CanalMetricas metricas;

    public WebhookIngesta(ObjectMapper objectMapper, MetaWebhookParser parser,
                          InboxEscritor escritor, CanalMetricas metricas) {
        this.objectMapper = objectMapper;
        this.parser = parser;
        this.escritor = escritor;
        this.metricas = metricas;
    }

    /**
     * @param cuerpoCrudo bytes ya verificados contra la firma
     * @return cuántas entradas nuevas se guardaron (0 = todo duplicado o nada reconocible)
     */
    public int recibir(byte[] cuerpoCrudo) {
        MetaWebhookPayload payload;
        try {
            payload = objectMapper.readValue(cuerpoCrudo, MetaWebhookPayload.class);
        } catch (JacksonException e) {
            // Firma válida pero JSON ilegible: se registra y se ACKea igual. Reintentar no
            // lo va a arreglar y dejar a Meta reenviando es peor.
            log.warn("whatsapp.inbound.payload_invalido motivo={}", e.getOriginalMessage());
            return 0;
        }

        EntradaWebhook.Lote lote = parser.parsear(payload);
        if (lote.estaVacio()) {
            log.debug("whatsapp.inbound.sin_entradas");
            return 0;
        }

        int nuevas = 0;
        for (EntradaWebhook entrada : lote.entradas()) {
            String json = serializarSeguro(entrada);
            if (escritor.guardarSiEsNueva(entrada, json)) {
                nuevas++;
                metricas.recibido();
                log.info("whatsapp.inbound.received clave={} from={}",
                        entrada.claveIdempotencia(), Telefono.enmascarar(entrada.telefono()));
            } else {
                metricas.duplicado();
                log.info("whatsapp.inbound.duplicate clave={}", entrada.claveIdempotencia());
            }
        }
        return nuevas;
    }

    /**
     * Se guarda la entrada <b>ya normalizada</b>, no el webhook crudo completo: contiene menos
     * PII (nada de perfiles ni metadatos del número emisor) y es lo que el procesador necesita.
     * Retención y acceso, en {@code docs/P1-implementacion.md}.
     */
    private String serializarSeguro(EntradaWebhook entrada) {
        try {
            return objectMapper.writeValueAsString(entrada);
        } catch (JacksonException e) {
            log.warn("whatsapp.inbound.serializacion_fallida clave={}", entrada.claveIdempotencia());
            return "{\"error\":\"no serializable\"}";
        }
    }
}
