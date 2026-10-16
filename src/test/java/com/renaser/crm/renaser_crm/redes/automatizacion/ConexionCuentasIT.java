package com.renaser.crm.renaser_crm.redes.automatizacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.CifradoRedes;
import com.renaser.crm.renaser_crm.redes.automatizacion.infraestructura.FalsoConexionMeta;
import com.renaser.crm.renaser_crm.shared.Uuid7;

import tools.jackson.databind.JsonNode;

/**
 * Conectar, gobernar y desconectar cuentas (specs/014, T030): se pega el token de System User, se elige la
 * cuenta y se guarda cifrado el token de la Página, que no vuelve a salir en claro; la cuenta arranca al 80 % del tope de Meta y sin «modo prueba»; el interruptor por cuenta
 * apaga y enciende; y todo queda en la auditoría.
 */
class ConexionCuentasIT extends PruebaRedes {

    private static final String PAGINA_TOKEN = "pagina-1-xxxxxxxxxxxxxxxx";

    @Autowired
    CifradoRedes cifrado;

    @Autowired
    FalsoConexionMeta meta;

    @Test
    @DisplayName("paso 1: el token pegado lista las cuentas de IG que ve (sin devolver ningún token); Facebook, las Páginas")
    void opcionesPorRed() throws Exception {
        JsonNode ig = opciones("INSTAGRAM", TOKEN);
        assertThat(ig.path("aviso").asString("")).isEmpty();
        assertThat(ig.path("usaTokenDelServidor").asBoolean()).isFalse();
        assertThat(ig.path("cuentas")).hasSize(1);
        assertThat(ig.path("cuentas").get(0).path("idExterno").asString()).isEqualTo(IG);
        assertThat(ig.path("cuentas").get(0).path("usuario").asString()).isEqualTo("renaser_ig");
        assertThat(ig.path("cuentas").get(0).path("pagina").asString()).isEqualTo("Renaser Consulting");
        assertThat(ig.toString()).doesNotContain(TOKEN).doesNotContain(PAGINA_TOKEN);

        JsonNode fb = opciones("FACEBOOK", TOKEN);
        assertThat(fb.path("cuentas")).hasSize(2);
        assertThat(fb.path("cuentas").get(1).path("usuario").asString()).isEqualTo("Escuela Renaser");
        assertThat(fb.toString()).doesNotContain(PAGINA_TOKEN);
        assertThat(jdbc.sql("select count(*) from crm.red_cuenta").query(Long.class).single()).isZero();
    }

    @Test
    @DisplayName("paso 2: 201 sin credencial en la respuesta; en la base, el token de la PÁGINA cifrado y el id de la Página; al 80 %")
    void conectarGuardaElTokenDeLaPagina() throws Exception {
        JsonNode c = conectarInstagram();

        // Nace apagada: el equipo la enciende en la consola.
        assertThat(c.path("estado").asString()).isEqualTo("PAUSADA");
        assertThat(c.path("activa").asBoolean()).isFalse();
        assertThat(c.path("idExterno").asString()).isEqualTo(IG);
        assertThat(c.path("usuario").asString()).isEqualTo("renaser_ig"); // sale de la lista, no se escribe a mano
        assertThat(c.path("limites").path("privada_h").asInt()).isEqualTo(600);
        assertThat(c.path("limites").path("dm_h").asInt()).isEqualTo(3000);
        assertThat(c.path("limites").path("publica_h").asInt()).isEqualTo(300);
        assertThat(c.toString()).doesNotContain(TOKEN).doesNotContain(PAGINA_TOKEN).doesNotContain("credencial");
        assertThat(meta.suscritas()).containsExactly(PAGINA_1); // se suscribe la PÁGINA, no el usuario de IG
        assertThat(c.path("webhookSuscrito").asBoolean()).isTrue();

        String guardada = jdbc.sql("select credencial_cifrada from crm.red_cuenta").query(String.class).single();
        assertThat(guardada).startsWith("v1:").doesNotContain(TOKEN).doesNotContain(PAGINA_TOKEN);
        assertThat(cifrado.leer(guardada, "INSTAGRAM", IG)).isEqualTo(PAGINA_TOKEN).isNotEqualTo(TOKEN);
        assertThat(jdbc.sql("select id_pagina from crm.red_cuenta").query(String.class).single()).isEqualTo(PAGINA_1);
        assertThat(jdbc.sql("select activa from crm.red_cuenta").query(Boolean.class).single()).isFalse();
        String detalle = jdbc.sql("select detalle from crm.auditoria where accion = 'RED_CUENTA_CONECTADA'")
                .query(String.class).single();
        assertThat(detalle).doesNotContain(TOKEN).doesNotContain(PAGINA_TOKEN);
    }

    @Test
    @DisplayName("el token de la Página viaja al portero cifrado con la clave de tránsito, con los ids de IG y de la Página")
    void viajaCifrada() throws Exception {
        JsonNode c = conectarInstagram();

        JsonNode cuenta = leer(catalogo(0).andExpect(status().isOk())).path("cuentas").get(0);
        String viaje = cuenta.path("credencial_cifrada").asString();
        assertThat(viaje).doesNotStartWith("v1:").doesNotContain(PAGINA_TOKEN); // base64(nonce+cifrado), el formato que lee el portero
        assertThat(cifrado.delTransito(viaje)).isEqualTo(PAGINA_TOKEN);
        assertThat(cuenta.path("source_id").asString()).isEqualTo("cuenta:instagram:" + IG);
        assertThat(cuenta.path("id_pagina").asString()).isEqualTo(PAGINA_1);
        assertThat(cuenta.path("vence_en").isNull()).isTrue(); // el token de Página de un System User no vence
        assertThat(c.path("id").asString()).isNotBlank();
    }

    @Test
    @DisplayName("un token que no sirve (rechazado, corto, sin cuentas o sin permisos de mensajería) da un aviso en llano y nada se guarda")
    void tokenQueNoSirve() throws Exception {
        for (String malo : new String[] {"invalido-token-de-prueba-001", "corto", "sin-cuentas-token-de-prueba-01",
                "lectura-token-de-prueba-0001"}) {
            JsonNode r = opciones("INSTAGRAM", malo);
            assertThat(r.path("cuentas")).as(malo).isEmpty();
            assertThat(r.path("aviso").asString()).as(malo).isNotBlank().doesNotContain(malo);
        }
        assertThat(opciones("INSTAGRAM", "lectura-token-de-prueba-0001").path("aviso").asString())
                .contains("instagram_manage_messages");
        // Si Meta no dice los permisos, no se afirma nada: la lista sale.
        assertThat(opciones("INSTAGRAM", "mudo-token-de-prueba-000001").path("cuentas")).hasSize(1);
        mvc.perform(post(BASE + "/cuentas").header("Idempotency-Key", Uuid7.nuevo().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"red\":\"INSTAGRAM\",\"idExterno\":\"999\",\"credencial\":\"" + TOKEN + "\"}"))
                .andExpect(status().isUnprocessableContent());
        mvc.perform(post(BASE + "/cuentas").header("Idempotency-Key", Uuid7.nuevo().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"red\":\"INSTAGRAM\",\"idExterno\":\"" + IG + "\",\"credencial\":\"invalido-token-de-prueba-001\"}"))
                .andExpect(status().isServiceUnavailable());
        assertThat(jdbc.sql("select count(*) from crm.red_cuenta").query(Long.class).single()).isZero();
    }

    @Test
    @DisplayName("sin token pegado y sin token en el servidor: el paso 1 lo dice en llano y el paso 2 es 422")
    void sinNingunToken() throws Exception {
        JsonNode r = opciones("INSTAGRAM", null);
        assertThat(r.path("tokenDelServidor").asBoolean()).isFalse();
        assertThat(r.path("aviso").asString()).contains("Pega el token");
        assertThat(r.path("usaTokenDelServidor").asBoolean()).isFalse();
        assertThat(r.path("cuentas")).isEmpty();
        mvc.perform(post(BASE + "/cuentas").header("Idempotency-Key", Uuid7.nuevo().toString())
                .contentType(MediaType.APPLICATION_JSON).content("{\"red\":\"INSTAGRAM\",\"idExterno\":\"" + IG + "\"}"))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    @DisplayName("la misma solicitud devuelve la misma cuenta; la misma cuenta con otra solicitud es 409; ya conectada sale marcada")
    void idempotencia() throws Exception {
        String clave = Uuid7.nuevo().toString();
        String cuerpo = "{\"red\":\"FACEBOOK\",\"idExterno\":\"" + PAGINA_1 + "\",\"credencial\":\"" + TOKEN + "\"}";
        JsonNode a = leer(mvc.perform(post(BASE + "/cuentas").header("Idempotency-Key", clave)
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo)).andExpect(status().isCreated()));
        JsonNode b = leer(mvc.perform(post(BASE + "/cuentas").header("Idempotency-Key", clave)
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo)).andExpect(status().isCreated()));
        assertThat(b.path("id").asString()).isEqualTo(a.path("id").asString());

        mvc.perform(post(BASE + "/cuentas").header("Idempotency-Key", Uuid7.nuevo().toString())
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo)).andExpect(status().isConflict());
        assertThat(jdbc.sql("select count(*) from crm.red_cuenta").query(Long.class).single()).isEqualTo(1);
        JsonNode lista = opciones("FACEBOOK", TOKEN).path("cuentas");
        assertThat(lista.get(0).path("conectada").asBoolean()).isTrue();
        assertThat(lista.get(1).path("conectada").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("Facebook usa el mismo flujo: se guarda el token de la Página, se suscribe y viaja al portero como «messenger»")
    void pagina() throws Exception {
        JsonNode c = conectar("FACEBOOK", PAGINA_2, TOKEN);

        assertThat(c.path("usuario").asString()).isEqualTo("Escuela Renaser");
        assertThat(meta.suscritas()).containsExactly(PAGINA_2);
        String guardada = jdbc.sql("select credencial_cifrada from crm.red_cuenta").query(String.class).single();
        assertThat(cifrado.leer(guardada, "FACEBOOK", PAGINA_2)).isEqualTo("pagina-2-xxxxxxxxxxxxxxxx");
        JsonNode viaja = leer(catalogo(0)).path("cuentas").get(0);
        assertThat(viaja.path("red").asString()).isEqualTo("messenger");
        assertThat(viaja.path("id_pagina").asString()).isEqualTo(PAGINA_2);
    }

    @Test
    @DisplayName("ya no hay OAuth: ni el inicio ni la vuelta existen")
    void sinOauth() throws Exception {
        mvc.perform(post(BASE + "/cuentas/INSTAGRAM/oauth/inicio")).andExpect(status().is4xxClientError());
        mvc.perform(get(BASE + "/oauth/vuelta").param("code", "x").param("state", "y")).andExpect(status().is4xxClientError());
    }

    @Test
    @DisplayName("pausar apaga la cuenta, reanudar la enciende y desconectar borra la credencial y la deja como tombstone")
    void interruptor() throws Exception {
        String id = conectarInstagram().path("id").asString();
        long antes = leer(catalogo(0)).path("revision").asLong();

        assertThat(leer(catalogo(0)).path("cuentas").get(0).path("activa").asBoolean()).isFalse();
        JsonNode encendida = leer(mvc.perform(post(BASE + "/cuentas/" + id + "/reanudar")).andExpect(status().isOk()));
        assertThat(encendida.path("estado").asString()).isEqualTo("ACTIVA");
        assertThat(encendida.path("activa").asBoolean()).isTrue();
        JsonNode viaja = leer(catalogo(antes)).path("cuentas").get(0);
        assertThat(viaja.path("activa").asBoolean()).isTrue();
        assertThat(viaja.path("revision").asLong()).isGreaterThan(antes);

        JsonNode apagada = leer(mvc.perform(post(BASE + "/cuentas/" + id + "/pausar")).andExpect(status().isOk()));
        assertThat(apagada.path("estado").asString()).isEqualTo("PAUSADA");
        assertThat(apagada.path("activa").asBoolean()).isFalse();
        assertThat(leer(catalogo(0)).path("cuentas").get(0).path("activa").asBoolean()).isFalse();
        mvc.perform(post(BASE + "/cuentas/" + id + "/reanudar")).andExpect(status().isOk());

        mvc.perform(post(BASE + "/cuentas/" + id + "/desconectar")).andExpect(status().isNoContent());
        assertThat(jdbc.sql("select count(*) from crm.red_cuenta where credencial_cifrada is not null").query(Long.class).single()).isZero();
        JsonNode muerta = leer(catalogo(0)).path("cuentas").get(0);
        assertThat(muerta.path("tombstone").asBoolean()).isTrue();
        assertThat(muerta.path("credencial_cifrada").isNull()).isTrue();
        assertThat(leer(mvc.perform(get(BASE + "/cuentas")).andExpect(status().isOk()))).isEmpty();

        List<String> acciones = jdbc.sql("select accion from crm.auditoria where accion like 'RED_CUENTA_%' order by ocurrido_en")
                .query(String.class).list();
        assertThat(acciones).contains("RED_CUENTA_CONECTADA", "RED_CUENTA_PAUSADA", "RED_CUENTA_REANUDADA", "RED_CUENTA_DESCONECTADA");
    }

    @Test
    @DisplayName("los límites por hora se editan por cuenta, nunca por encima del techo de Meta, y suben la revisión del catálogo")
    void limitesPorCuenta() throws Exception {
        String id = conectarInstagram().path("id").asString();
        long antes = leer(catalogo(0)).path("revision").asLong();

        JsonNode c = leer(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .put(BASE + "/cuentas/" + id + "/limites").contentType(MediaType.APPLICATION_JSON)
                .content("{\"privadaH\":300,\"dmH\":1000}")).andExpect(status().isOk()));
        assertThat(c.path("limites").path("privada_h").asInt()).isEqualTo(300);
        assertThat(c.path("limites").path("dm_h").asInt()).isEqualTo(1000);
        assertThat(c.path("limites").path("publica_h").asInt()).isEqualTo(300); // el que no se mandó, igual
        JsonNode enCatalogo = leer(catalogo(antes)).path("cuentas").get(0);
        assertThat(enCatalogo.path("limites").path("privada_h").asInt()).isEqualTo(300);
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'RED_CUENTA_LIMITES'").query(Long.class).single())
                .isEqualTo(1);

        // Techos de Meta: 750 privadas, 3 750 DM y 375 públicas por hora.
        for (String exceso : List.of("{\"privadaH\":751}", "{\"dmH\":3751}", "{\"publicaH\":376}", "{\"dmH\":-1}")) {
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .put(BASE + "/cuentas/" + id + "/limites").contentType(MediaType.APPLICATION_JSON).content(exceso))
                    .andExpect(status().isUnprocessableContent());
        }
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .put(BASE + "/cuentas/" + Uuid7.nuevo() + "/limites").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotFound());
    }
}
