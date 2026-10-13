package com.renaser.crm.renaser_crm.pagos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import tools.jackson.databind.json.JsonMapper;

/** {@code POST /webhooks/hotmart} sin levantar la aplicación: token, cuerpo y lectura del aviso. */
class HotmartWebhookControllerTest {

    private static final String HOTTOK = "hottok-de-prueba";

    /** Un aviso real de Hotmart 2.0.0, recortado: lo que el CRM no usa (documento, dirección) queda afuera. */
    static final String APROBADO = """
            {"id":"aviso-1","creation_date":1791900000000,"event":"PURCHASE_APPROVED","version":"2.0.0",
             "data":{"product":{"id":4512345,"ucode":"abc","name":"Sistema de Alto Rendimiento"},
               "buyer":{"email":"ana@example.com","name":"Ana Quispe","checkout_phone":"999888777",
                 "checkout_phone_code":"51","document":"12345678"},
               "purchase":{"transaction":"HP1700000001","status":"APPROVED","approved_date":1791900000000,
                 "price":{"value":150.0,"currency_value":"PEN"},"offer":{"code":"gen1"},
                 "origin":{"src":"alto-rendimiento","sck":"landing_facebook_oct"}}}}""";

    private PagoHotmartService pagos;
    private MockMvc mvc;

    @BeforeEach
    void preparar() {
        pagos = mock(PagoHotmartService.class);
        when(pagos.procesar(any())).thenReturn(PagoHotmartService.Resultado.PROCESADO);
        mvc = MockMvcBuilders.standaloneSetup(
                new HotmartWebhookController(new HotmartProperties(HOTTOK), pagos, JsonMapper.builder().build())).build();
    }

    @Test
    @DisplayName("con el token correcto procesa el aviso y lee lo que el CRM usa")
    void procesaElAviso() throws Exception {
        mvc.perform(post("/webhooks/hotmart").header("X-HOTMART-HOTTOK", HOTTOK)
                        .contentType(MediaType.APPLICATION_JSON).content(APROBADO))
                .andExpect(status().isOk())
                .andExpect(content().string("PROCESADO"));
        ArgumentCaptor<AvisoHotmart> leido = ArgumentCaptor.forClass(AvisoHotmart.class);
        verify(pagos).procesar(leido.capture());
        AvisoHotmart a = leido.getValue();
        assertThat(a.id()).isEqualTo("aviso-1");
        assertThat(a.aviso()).isEqualTo("PURCHASE_APPROVED");
        assertThat(a.creadoEn()).isEqualTo(Instant.ofEpochMilli(1791900000000L));
        assertThat(a.transaccion()).isEqualTo("HP1700000001");
        assertThat(a.productoId()).isEqualTo("4512345");
        assertThat(a.oferta()).isEqualTo("gen1");
        assertThat(a.monto()).isEqualByComparingTo(new BigDecimal("150"));
        assertThat(a.moneda()).isEqualTo("PEN");
        assertThat(a.nombre()).isEqualTo("Ana Quispe");
        assertThat(a.email()).isEqualTo("ana@example.com");
        assertThat(a.telefono()).isEqualTo("999888777");
        assertThat(a.codigoPais()).isEqualTo("51");
        assertThat(a.src()).isEqualTo("alto-rendimiento");
        assertThat(a.sck()).isEqualTo("landing_facebook_oct");
    }

    @Test
    @DisplayName("sin token, o con otro, es 401 y no procesa nada")
    void tokenIncorrecto() throws Exception {
        mvc.perform(post("/webhooks/hotmart").contentType(MediaType.APPLICATION_JSON).content(APROBADO))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/webhooks/hotmart").header("X-HOTMART-HOTTOK", "otro")
                        .contentType(MediaType.APPLICATION_JSON).content(APROBADO))
                .andExpect(status().isUnauthorized());
        verify(pagos, never()).procesar(any());
    }

    @Test
    @DisplayName("sin HOTMART_HOTTOK queda apagado: 503 aunque llegue un token")
    void apagadoSinToken() throws Exception {
        MockMvc apagado = MockMvcBuilders.standaloneSetup(
                new HotmartWebhookController(new HotmartProperties(""), pagos, JsonMapper.builder().build())).build();
        apagado.perform(post("/webhooks/hotmart").header("X-HOTMART-HOTTOK", "")
                        .contentType(MediaType.APPLICATION_JSON).content(APROBADO))
                .andExpect(status().isServiceUnavailable());
        verify(pagos, never()).procesar(any());
    }

    @Test
    @DisplayName("cuerpo vacío o ilegible es 400; más de 64 KB es 413")
    void cuerpoInvalido() throws Exception {
        mvc.perform(post("/webhooks/hotmart").header("X-HOTMART-HOTTOK", HOTTOK)
                        .contentType(MediaType.APPLICATION_JSON).content(""))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/webhooks/hotmart").header("X-HOTMART-HOTTOK", HOTTOK)
                        .contentType(MediaType.APPLICATION_JSON).content("{no es json"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/webhooks/hotmart").header("X-HOTMART-HOTTOK", HOTTOK)
                        .contentType(MediaType.APPLICATION_JSON).content("[1,2]"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/webhooks/hotmart").header("X-HOTMART-HOTTOK", HOTTOK)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"x\":\"" + "a".repeat(70_000) + "\"}"))
                .andExpect(status().isPayloadTooLarge());
        verify(pagos, never()).procesar(any());
    }

    @Test
    @DisplayName("los estados de Hotmart que dan y quitan la entrada")
    void estadosDeAviso() {
        assertThat(EstadoCompra.deAviso("PURCHASE_APPROVED")).contains(EstadoCompra.APROBADA);
        assertThat(EstadoCompra.deAviso("PURCHASE_COMPLETE")).contains(EstadoCompra.APROBADA);
        assertThat(EstadoCompra.deAviso("PURCHASE_REFUNDED")).contains(EstadoCompra.REEMBOLSADA);
        assertThat(EstadoCompra.deAviso("PURCHASE_OUT_OF_SHOPPING_CART")).isEmpty();
        assertThat(EstadoCompra.REEMBOLSADA.anulaLaEntrada()).isTrue();
        assertThat(EstadoCompra.EN_DISPUTA.anulaLaEntrada()).isFalse();
    }
}
