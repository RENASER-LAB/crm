package com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * DTO del payload de Meta. <b>Sólo vive en esta capa</b>: el resto del sistema trabaja con
 * {@code EntradaWebhook}.
 *
 * <p>{@code ignoreUnknown = true} a propósito: Meta añade campos sin avisar y un webhook que
 * revienta por un campo nuevo es un webhook caído en producción.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record MetaWebhookPayload(String object, List<Entry> entry) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Entry(String id, List<Change> changes) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Change(String field, Value value) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Value(
            @JsonProperty("messaging_product") String messagingProduct,
            Metadata metadata,
            List<Contact> contacts,
            List<Message> messages,
            List<Status> statuses,
            /*
             * Campo message_template_status_update: Meta avisa de la revisión de una plantilla.
             * event = APPROVED, REJECTED, PAUSED, DISABLED…; reason = el motivo de un rechazo.
             */
            String event,
            @JsonProperty("message_template_id") String messageTemplateId,
            @JsonProperty("message_template_name") String messageTemplateName,
            @JsonProperty("message_template_language") String messageTemplateLanguage,
            String reason) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Metadata(
            @JsonProperty("display_phone_number") String displayPhoneNumber,
            @JsonProperty("phone_number_id") String phoneNumberId) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Contact(@JsonProperty("wa_id") String waId, Profile profile) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Profile(String name) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Message(
            String from,
            String id,
            String timestamp,
            String type,
            Text text,
            Interactive interactive,
            /**
             * Las respuestas rápidas de una PLANTILLA llegan como {@code type=button} con
             * {@code button.payload}, no como {@code interactive.button_reply}. Se soportan
             * las dos formas porque {@code confirmacion_registro} es una plantilla.
             */
            Button button,
            /**
             * Presente cuando la persona responde a un mensaje concreto (un botón de una plantilla
             * siempre lo trae): {@code context.id} es el wamid del mensaje original.
             */
            Context context) {
    }

    public record Context(String from, String id) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Text(String body) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Button(String payload, String text) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Interactive(
            String type,
            @JsonProperty("button_reply") Reply buttonReply,
            @JsonProperty("list_reply") Reply listReply,
            @JsonProperty("nfm_reply") NfmReply nfmReply) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Reply(String id, String title) {
    }

    /** Respuesta de un WhatsApp Flow. {@code responseJson} es un JSON serializado como texto. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record NfmReply(
            String name,
            String body,
            @JsonProperty("response_json") String responseJson) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Status(
            String id,
            String status,
            String timestamp,
            @JsonProperty("recipient_id") String recipientId,
            List<Error> errors) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Error(Integer code, String title, String message) {
    }
}
