package com.renaser.crm.renaser_crm.conversationclient.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** El registro integrado de Meta (spec 025): qué se muestra según lo que esté configurado y el perfil. */
class NumerosWhatsAppControllerTest {

    private JsonNode registro(String appId, String configId, String... perfiles) {
        var entorno = new MockEnvironment();
        entorno.setActiveProfiles(perfiles);
        var controlador = new NumerosWhatsAppController(null, null, null, JsonMapper.builder().build(), entorno, appId, configId, "v23.0");
        return controlador.registroIntegrado().getBody();
    }

    @Test
    @DisplayName("con la app y la configuración está habilitado y trae solo datos públicos")
    void habilitado() {
        JsonNode r = registro("123", "456");
        assertThat(r.path("habilitado").asBoolean()).isTrue();
        assertThat(r.path("appId").asString()).isEqualTo("123");
        assertThat(r.path("configId").asString()).isEqualTo("456");
        assertThat(r.path("graphVersion").asString()).isEqualTo("v23.0");
        assertThat(r.has("falso")).isFalse();
    }

    @Test
    @DisplayName("si falta la app o la configuración no está habilitado, y la consola ve cuál falta")
    void faltaAlgo() {
        JsonNode sinConfig = registro("123", "");
        assertThat(sinConfig.path("habilitado").asBoolean()).isFalse();
        assertThat(sinConfig.has("appId")).isTrue();
        assertThat(sinConfig.has("configId")).isFalse();
        JsonNode nada = registro("", "");
        assertThat(nada.path("habilitado").asBoolean()).isFalse();
        assertThat(nada.has("appId")).isFalse();
    }

    @Test
    @DisplayName("en dev es falso: la consola no carga el SDK de Facebook aunque no haya nada configurado")
    void enDev() {
        JsonNode r = registro("", "", "dev");
        assertThat(r.path("habilitado").asBoolean()).isTrue();
        assertThat(r.path("falso").asBoolean()).isTrue();
    }
}
