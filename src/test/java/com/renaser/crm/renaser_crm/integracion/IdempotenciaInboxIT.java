package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.renaser.crm.renaser_crm.shared.dto.TipoMensaje;
import com.renaser.crm.renaser_crm.whatsapp.application.InboxEscritor;
import com.renaser.crm.renaser_crm.whatsapp.domain.EntradaWebhook;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.WhatsAppInboxRepository;

/**
 * La garantía de «el mismo entrante dos veces = un efecto». La hace cumplir la restricción
 * {@code whatsapp_inbox.provider_message_id UNIQUE}, no una comprobación en Java: por eso esta
 * prueba necesita PostgreSQL.
 */
class IdempotenciaInboxIT extends BaseIntegracion {

    @Autowired
    private InboxEscritor escritor;

    @Autowired
    private WhatsAppInboxRepository inbox;

    private String clave;

    @BeforeEach
    void preparar() {
        clave = "wamid.TEST." + UUID.randomUUID();
    }

    /**
     * Las filas de esta prueba llevan {@code "{}"} de payload: aquí sólo se comprueba la
     * restricción {@code UNIQUE}, no el procesamiento, y ese cuerpo vacío no representa ningún
     * mensaje real.
     *
     * <p>Sin esta limpieza se quedan en {@code RECIBIDO} y se las lleva la siguiente prueba que
     * bombee el inbox, que las procesa y falla. Los fallos aparecían en el log de
     * {@code WebhookExtremoAExtremoIT} sin que esa prueba tuviera nada que ver.
     */
    @AfterEach
    void limpiar() {
        inbox.deleteAll();
    }

    @Test
    @DisplayName("el mismo provider_message_id dos veces deja una sola fila")
    void mismoMensajeDosVecesUnaSolaFila() {
        EntradaWebhook entrada = mensaje(clave);

        assertThat(escritor.guardarSiEsNueva(entrada, "{}")).isTrue();
        assertThat(escritor.guardarSiEsNueva(entrada, "{}")).isFalse();

        assertThat(inbox.findAll().stream()
                .filter(f -> f.getProviderMessageId().equals(clave))
                .count()).isEqualTo(1);
    }

    @Test
    @DisplayName("el fallo de una entrada duplicada no arrastra a las demas del mismo lote")
    void elDuplicadoNoContaminaElLote() {
        String otra = "wamid.OTRA." + UUID.randomUUID();

        escritor.guardarSiEsNueva(mensaje(clave), "{}");

        assertThat(escritor.guardarSiEsNueva(mensaje(clave), "{}")).isFalse();
        assertThat(escritor.guardarSiEsNueva(mensaje(otra), "{}")).isTrue();

        assertThat(inbox.existsByProviderMessageId(otra)).isTrue();
    }

    /**
     * Un mismo mensaje saliente genera sent, delivered y read. Si la clave fuera sólo el
     * wamid, la UNIQUE se comería dos de las tres.
     */
    @Test
    @DisplayName("los tres estados de un mismo mensaje conviven: la clave incluye el estado")
    void losEstadosDelMismoMensajeConviven() {
        String wamid = "wamid.SALIENTE." + UUID.randomUUID();

        for (com.renaser.crm.renaser_crm.shared.events.EstadoEntrega estado
                : com.renaser.crm.renaser_crm.shared.events.EstadoEntrega.values()) {
            EntradaWebhook.Estado entrada = new EntradaWebhook.Estado(
                    wamid, estado, "+51987654321", Instant.now(), null);
            assertThat(escritor.guardarSiEsNueva(entrada, "{}")).isTrue();
        }

        assertThat(inbox.existsByProviderMessageId(wamid + ":SENT")).isTrue();
        assertThat(inbox.existsByProviderMessageId(wamid + ":DELIVERED")).isTrue();
        assertThat(inbox.existsByProviderMessageId(wamid + ":READ")).isTrue();
        assertThat(inbox.existsByProviderMessageId(wamid + ":FAILED")).isTrue();
    }

    private static EntradaWebhook.Mensaje mensaje(String clave) {
        return new EntradaWebhook.Mensaje(clave, "+51987654321", Instant.now(),
                TipoMensaje.TEXTO, "hola", null, null, null);
    }
}
