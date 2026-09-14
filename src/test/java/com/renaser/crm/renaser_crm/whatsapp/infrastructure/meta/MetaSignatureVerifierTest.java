package com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.ObjectMapper;

class MetaSignatureVerifierTest {

    private static final String APP_SECRET = "secreto-de-prueba-no-real";

    private final MetaSignatureVerifier verificador = new MetaSignatureVerifier();

    @Test
    void firmaCorrectaSobreLosBytesRecibidos() {
        byte[] cuerpo = "{\"object\":\"whatsapp_business_account\"}".getBytes(StandardCharsets.UTF_8);
        String cabecera = verificador.cabeceraPara(cuerpo, APP_SECRET);

        assertThat(verificador.esValida(cuerpo, cabecera, APP_SECRET)).isTrue();
    }

    @Test
    void firmaDeOtroSecretoSeRechaza() {
        byte[] cuerpo = "{\"a\":1}".getBytes(StandardCharsets.UTF_8);
        String cabecera = verificador.cabeceraPara(cuerpo, "otro-secreto");

        assertThat(verificador.esValida(cuerpo, cabecera, APP_SECRET)).isFalse();
    }

    @Test
    void cuerpoAlteradoInvalidaLaFirma() {
        byte[] original = "{\"monto\":10}".getBytes(StandardCharsets.UTF_8);
        String cabecera = verificador.cabeceraPara(original, APP_SECRET);
        byte[] alterado = "{\"monto\":99}".getBytes(StandardCharsets.UTF_8);

        assertThat(verificador.esValida(alterado, cabecera, APP_SECRET)).isFalse();
    }

    /**
     * La prueba que justifica todo el diseño: mismo JSON <i>semánticamente</i>, bytes
     * distintos. Si se firmara el objeto reserializado en vez del cuerpo crudo, Meta y
     * nosotros calcularíamos HMAC sobre bytes diferentes y ninguna firma legítima pasaría.
     */
    @Test
    @DisplayName("el JSON reserializado NO valida: por eso se firma sobre el cuerpo crudo")
    void reserializarRompeLaFirma() throws Exception {
        String recibidoDeMeta = "{\"object\" : \"whatsapp_business_account\",  \"entry\" : [ ]}";
        byte[] crudo = recibidoDeMeta.getBytes(StandardCharsets.UTF_8);
        String cabecera = verificador.cabeceraPara(crudo, APP_SECRET);

        ObjectMapper mapper = new ObjectMapper();
        byte[] reserializado = mapper.writeValueAsBytes(mapper.readTree(recibidoDeMeta));

        assertThat(new String(reserializado, StandardCharsets.UTF_8)).isNotEqualTo(recibidoDeMeta);
        assertThat(verificador.esValida(crudo, cabecera, APP_SECRET)).isTrue();
        assertThat(verificador.esValida(reserializado, cabecera, APP_SECRET)).isFalse();
    }

    @Test
    void cabeceraSinPrefijoOMalFormadaSeRechaza() {
        byte[] cuerpo = "{}".getBytes(StandardCharsets.UTF_8);

        assertThat(verificador.esValida(cuerpo, "abc123", APP_SECRET)).isFalse();
        assertThat(verificador.esValida(cuerpo, "sha256=no-es-hex", APP_SECRET)).isFalse();
        assertThat(verificador.esValida(cuerpo, null, APP_SECRET)).isFalse();
    }

    @Test
    @DisplayName("sin app secret configurado nada valida: no se abre el webhook por omision")
    void sinSecretoNoValidaNada() {
        byte[] cuerpo = "{}".getBytes(StandardCharsets.UTF_8);

        assertThat(verificador.esValida(cuerpo, "sha256=00", "")).isFalse();
        assertThat(verificador.esValida(cuerpo, "sha256=00", null)).isFalse();
    }
}
