package com.renaser.crm.renaser_crm.redes.automatizacion;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import tools.jackson.databind.JsonNode;

/**
 * El token que el servidor ya tenía (spec 008, lectura de métricas) puede no tener permisos de mensajería. «Conectar»
 * no lo usa a ciegas: dice en llano qué falta y ofrece pegar el token de System User.
 */
@TestPropertySource(properties = "renaser.redes.meta.token=lectura-del-servidor-token-001")
class TokenDelServidorSinMensajeriaIT extends PruebaRedes {

    @Test
    @DisplayName("el token del servidor sin permisos de mensajería: aviso con el permiso que falta, lista vacía, y se puede pegar otro")
    void avisaYOfrecePegar() throws Exception {
        for (String red : new String[] {"INSTAGRAM", "FACEBOOK"}) {
            JsonNode r = opciones(red, null);
            assertThat(r.path("tokenDelServidor").asBoolean()).isTrue();
            assertThat(r.path("cuentas")).isEmpty();
            assertThat(r.path("aviso").asString()).startsWith("El token que tiene el servidor no tiene permiso para contestar mensajes")
                    .contains("INSTAGRAM".equals(red) ? "instagram_manage_messages" : "pages_messaging").contains("Pega");
            assertThat(r.toString()).doesNotContain("lectura-del-servidor-token-001");
        }

        JsonNode conOtra = opciones("INSTAGRAM", TOKEN);
        assertThat(conOtra.path("aviso").asString("")).isEmpty();
        assertThat(conOtra.path("usaTokenDelServidor").asBoolean()).isFalse();
        assertThat(conOtra.path("cuentas")).hasSize(1);
        assertThat(conectarInstagram().path("estado").asString()).isEqualTo("PAUSADA");
    }
}
