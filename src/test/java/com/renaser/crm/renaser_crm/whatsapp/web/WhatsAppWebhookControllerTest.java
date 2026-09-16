package com.renaser.crm.renaser_crm.whatsapp.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.renaser.crm.renaser_crm.observabilidad.CanalMetricas;
import com.renaser.crm.renaser_crm.whatsapp.application.WebhookIngesta;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.MetaProperties;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.MetaSignatureVerifier;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

class WhatsAppWebhookControllerTest {

    private static final String APP_SECRET = "app-secret-de-prueba";
    private static final String VERIFY_TOKEN = "verify-token-de-prueba";
    private static final String CUERPO = """
            {"object":"whatsapp_business_account","entry":[]}""";

    private final MetaSignatureVerifier verificador = new MetaSignatureVerifier();
    private WebhookIngesta ingesta;
    private MockMvc mockMvc;

    @BeforeEach
    void preparar() {
        ingesta = mock(WebhookIngesta.class);
        MetaProperties propiedades = new MetaProperties(
                "app-id", APP_SECRET, "token", "pnid", "waba", VERIFY_TOKEN,
                "v23.0", "https://graph.facebook.com", 3000, 10000, 1024, "es", 3, 900000);

        mockMvc = MockMvcBuilders.standaloneSetup(new WhatsAppWebhookController(
                propiedades, verificador, ingesta, new CanalMetricas(new SimpleMeterRegistry()))).build();
    }

    // ------------------------------------------------------------------ GET (handshake)

    @Test
    @DisplayName("handshake correcto devuelve el challenge tal cual")
    void handshakeDevuelveChallenge() throws Exception {
        mockMvc.perform(get("/webhooks/whatsapp")
                        .param("hub.mode", "subscribe")
                        .param("hub.verify_token", VERIFY_TOKEN)
                        .param("hub.challenge", "1234567890"))
                .andExpect(status().isOk())
                .andExpect(content().string("1234567890"));
    }

    @Test
    @DisplayName("verify_token incorrecto: 403 y sin challenge")
    void tokenIncorrectoNoDevuelveChallenge() throws Exception {
        mockMvc.perform(get("/webhooks/whatsapp")
                        .param("hub.mode", "subscribe")
                        .param("hub.verify_token", "token-equivocado")
                        .param("hub.challenge", "1234567890"))
                .andExpect(status().isForbidden())
                .andExpect(content().string(""));
    }

    @Test
    void modoDistintoDeSubscribeSeRechaza() throws Exception {
        mockMvc.perform(get("/webhooks/whatsapp")
                        .param("hub.mode", "unsubscribe")
                        .param("hub.verify_token", VERIFY_TOKEN)
                        .param("hub.challenge", "1234567890"))
                .andExpect(status().isForbidden());
    }

    @Test
    void sinChallengeNoHayHandshake() throws Exception {
        mockMvc.perform(get("/webhooks/whatsapp")
                        .param("hub.mode", "subscribe")
                        .param("hub.verify_token", VERIFY_TOKEN))
                .andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------ POST (firma)

    @Test
    @DisplayName("firma valida: 200 y la recepcion se persiste")
    void firmaValidaPersiste() throws Exception {
        byte[] cuerpo = CUERPO.getBytes(StandardCharsets.UTF_8);
        given(ingesta.recibir(any())).willReturn(1);

        mockMvc.perform(post("/webhooks/whatsapp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Hub-Signature-256", verificador.cabeceraPara(cuerpo, APP_SECRET))
                        .content(cuerpo))
                .andExpect(status().isOk());

        verify(ingesta).recibir(any());
    }

    @Test
    @DisplayName("firma invalida: 401 y NO se procesa nada")
    void firmaInvalidaNoProcesa() throws Exception {
        mockMvc.perform(post("/webhooks/whatsapp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Hub-Signature-256", "sha256=0000000000000000000000000000000000000000000000000000000000000000")
                        .content(CUERPO))
                .andExpect(status().isUnauthorized());

        verify(ingesta, never()).recibir(any());
    }

    @Test
    void sinCabeceraDeFirmaNoSeProcesa() throws Exception {
        mockMvc.perform(post("/webhooks/whatsapp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO))
                .andExpect(status().isUnauthorized());

        verify(ingesta, never()).recibir(any());
    }

    @Test
    @DisplayName("cuerpo mas grande que el tope: 413 antes de tocar la firma")
    void payloadExcesivoSeCorta() throws Exception {
        byte[] enorme = new byte[2048];
        java.util.Arrays.fill(enorme, (byte) 'x');

        mockMvc.perform(post("/webhooks/whatsapp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Hub-Signature-256", verificador.cabeceraPara(enorme, APP_SECRET))
                        .content(enorme))
                .andExpect(status().isPayloadTooLarge());

        verify(ingesta, never()).recibir(any());
    }

    @Test
    void cuerpoVacioEsPeticionInvalida() throws Exception {
        mockMvc.perform(post("/webhooks/whatsapp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(new byte[0]))
                .andExpect(status().isBadRequest());
    }

    /**
     * El ACK no puede depender del procesamiento: si la base falla, Meta reintentaría el lote
     * entero y duplicaría lo que sí se guardó. Se responde 200 y el error queda en el log.
     */
    @Test
    @DisplayName("el ACK 200 no depende de que el procesamiento funcione")
    void ackNoDependeDelProcesamiento() throws Exception {
        byte[] cuerpo = CUERPO.getBytes(StandardCharsets.UTF_8);
        willThrow(new IllegalStateException("base caida")).given(ingesta).recibir(any());

        mockMvc.perform(post("/webhooks/whatsapp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Hub-Signature-256", verificador.cabeceraPara(cuerpo, APP_SECRET))
                        .content(cuerpo))
                .andExpect(status().isOk());
    }
}
