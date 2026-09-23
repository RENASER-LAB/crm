package com.renaser.crm.renaser_crm.whatsapp.domain;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import com.renaser.crm.renaser_crm.shared.events.EstadoEntrega;
import com.renaser.crm.renaser_crm.shared.dto.TipoMensaje;

/**
 * Entrada de webhook ya traducida al lenguaje del sistema.
 *
 * <p>Frontera deliberada: los DTOs de Meta ({@code MetaWebhookPayload}) no cruzan de aquí
 * hacia dentro. Si mañana cambia la forma del payload de Graph API, cambia el parser y nada
 * más.
 */
public sealed interface EntradaWebhook {

    /**
     * Clave de idempotencia de la <i>entrada</i>, no del mensaje.
     *
     * <p>Para un mensaje es el {@code wamid}. Para un estado de entrega es
     * {@code wamid:ESTADO}: un mismo mensaje saliente genera {@code sent}, {@code delivered} y
     * {@code read}, que son tres entradas distintas y legítimas. Con sólo el {@code wamid},
     * la UNIQUE del inbox descartaría dos de las tres.
     */
    String claveIdempotencia();

    String telefono();

    record Mensaje(
            String providerMessageId,
            String telefono,
            Instant recibidoEn,
            TipoMensaje tipo,
            String texto,
            String botonId,
            String flowId,
            Map<String, Object> flowDatos,
            /**
             * wamid del mensaje nuestro al que responde, si responde a uno. Es lo que dice de qué
             * inscripción habla alguien apuntado a varios eventos: el botón «Confirmo» de la
             * confirmación del martes confirma el martes, no el último evento en que se apuntó.
             */
            String respondeA) implements EntradaWebhook {

        public Mensaje(String providerMessageId, String telefono, Instant recibidoEn, TipoMensaje tipo,
                       String texto, String botonId, String flowId, Map<String, Object> flowDatos) {
            this(providerMessageId, telefono, recibidoEn, tipo, texto, botonId, flowId, flowDatos, null);
        }

        @Override
        public String claveIdempotencia() {
            return providerMessageId;
        }
    }

    record Estado(
            String providerMessageId,
            EstadoEntrega estado,
            String telefono,
            Instant ocurridoEn,
            String errorResumen) implements EntradaWebhook {

        @Override
        public String claveIdempotencia() {
            return providerMessageId + ":" + estado.name();
        }
    }

    /** Resultado del parseo de un POST completo: un webhook trae varias entradas. */
    record Lote(List<EntradaWebhook> entradas) {

        public static Lote vacio() {
            return new Lote(List.of());
        }

        public boolean estaVacio() {
            return entradas.isEmpty();
        }
    }
}
