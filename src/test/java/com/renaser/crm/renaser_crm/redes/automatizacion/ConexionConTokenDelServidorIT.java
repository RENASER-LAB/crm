package com.renaser.crm.renaser_crm.redes.automatizacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.CifradoRedes;
import com.renaser.crm.renaser_crm.redes.automatizacion.infraestructura.FalsoConexionMeta;
import com.renaser.crm.renaser_crm.shared.Uuid7;

import tools.jackson.databind.JsonNode;

/**
 * «Directo con la clave» (specs/014): si el servidor ya tiene un token de Meta ({@code RENASER_REDES_META_TOKEN}),
 * «Conectar» lo usa por defecto: lista las Páginas y las cuentas de IG sin pegar nada, y el token nunca viaja a la
 * consola. Pegar otro token queda como opción («Usar otra clave»). Si el del servidor no sirve o no tiene permisos
 * de mensajería, el aviso va en llano y la consola ofrece pegar uno.
 */
@TestPropertySource(properties = "renaser.redes.meta.token=" + ConexionConTokenDelServidorIT.DEL_SERVIDOR)
class ConexionConTokenDelServidorIT extends PruebaRedes {

    static final String DEL_SERVIDOR = "servidor-system-user-token-0001";

    @Autowired
    CifradoRedes cifrado;

    @Autowired
    FalsoConexionMeta meta;

    @Test
    @DisplayName("sin pegar nada: lista las cuentas con el token del servidor, que no aparece en ninguna respuesta")
    void listaConElTokenDelServidor() throws Exception {
        JsonNode r = opciones("INSTAGRAM", null);

        assertThat(r.path("tokenDelServidor").asBoolean()).isTrue();
        assertThat(r.path("usaTokenDelServidor").asBoolean()).isTrue();
        assertThat(r.path("aviso").asString("")).isEmpty();
        assertThat(r.path("cuentas").get(0).path("idExterno").asString()).isEqualTo(IG);
        assertThat(r.toString()).doesNotContain(DEL_SERVIDOR);
        assertThat(opciones("FACEBOOK", null).path("cuentas")).hasSize(2);
    }

    @Test
    @DisplayName("elegir y conectar sin pegar nada: guarda el token de la Página, suscribe la Página y nada del servidor se filtra")
    void conectaSinPegar() throws Exception {
        String respuesta = mvc.perform(post(BASE + "/cuentas").header("Idempotency-Key", Uuid7.nuevo().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"red\":\"INSTAGRAM\",\"idExterno\":\"" + IG + "\"}")).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        assertThat(respuesta).doesNotContain(DEL_SERVIDOR).doesNotContain("pagina-1-xxxxxxxxxxxxxxxx");
        String guardada = jdbc.sql("select credencial_cifrada from crm.red_cuenta").query(String.class).single();
        assertThat(cifrado.leer(guardada, "INSTAGRAM", IG)).isEqualTo("pagina-1-xxxxxxxxxxxxxxxx");
        assertThat(meta.suscritas()).contains(PAGINA_1);
        assertThat(jdbc.sql("select id_pagina from crm.red_cuenta").query(String.class).single()).isEqualTo(PAGINA_1);
    }

    @Test
    @DisplayName("«Usar otra clave»: un token pegado manda sobre el del servidor")
    void otraClave() throws Exception {
        JsonNode r = opciones("INSTAGRAM", TOKEN);

        assertThat(r.path("tokenDelServidor").asBoolean()).isTrue();
        assertThat(r.path("usaTokenDelServidor").asBoolean()).isFalse();
        assertThat(r.path("cuentas")).hasSize(1);
        JsonNode mala = opciones("INSTAGRAM", "invalido-pegado-de-prueba-0001"); // el pegado malo no cae al del servidor en silencio
        assertThat(mala.path("cuentas")).isEmpty();
        assertThat(mala.path("usaTokenDelServidor").asBoolean()).isFalse();
        assertThat(mala.path("aviso").asString()).startsWith("Ese token no sirve");
    }

    @Test
    @DisplayName("si Meta rechaza el token del servidor: aviso en llano, lista vacía y se ofrece pegar uno")
    void tokenDelServidorMuerto() throws Exception {
        meta.invalidar(DEL_SERVIDOR);

        JsonNode r = opciones("INSTAGRAM", null);

        assertThat(r.path("tokenDelServidor").asBoolean()).isTrue();
        assertThat(r.path("cuentas")).isEmpty();
        assertThat(r.path("aviso").asString()).startsWith("El token que tiene el servidor no sirve").contains("Pega");
        assertThat(r.toString()).doesNotContain(DEL_SERVIDOR);
        mvc.perform(post(BASE + "/cuentas").header("Idempotency-Key", Uuid7.nuevo().toString())
                .contentType(MediaType.APPLICATION_JSON).content("{\"red\":\"INSTAGRAM\",\"idExterno\":\"" + IG + "\"}"))
                .andExpect(status().isServiceUnavailable());
        assertThat(jdbc.sql("select count(*) from crm.red_cuenta").query(Long.class).single()).isZero();
    }
}
