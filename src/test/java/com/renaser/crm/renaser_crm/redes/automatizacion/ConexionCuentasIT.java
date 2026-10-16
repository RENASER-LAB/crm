package com.renaser.crm.renaser_crm.redes.automatizacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.CifradoRedes;
import com.renaser.crm.renaser_crm.redes.automatizacion.infraestructura.FalsoOAuthMeta;
import com.renaser.crm.renaser_crm.shared.Uuid7;

import tools.jackson.databind.JsonNode;

/**
 * Conectar, gobernar y desconectar cuentas (specs/014, T030): la credencial se guarda cifrada y no vuelve a
 * salir en claro; la cuenta arranca al 80 % del tope de Meta y sin «modo prueba»; el interruptor por cuenta
 * apaga y enciende; y todo queda en la auditoría.
 */
class ConexionCuentasIT extends PruebaRedes {

    private static final String CLAVE = "IGAAclave-larga-de-prueba-0001";

    @Autowired
    CifradoRedes cifrado;

    @Autowired
    FalsoOAuthMeta meta;

    @Test
    @DisplayName("conectar con la clave existente: 201, sin credencial en la respuesta, cifrada en la base y al 80 %")
    void conectarConClave() throws Exception {
        JsonNode c = conectarInstagram();

        // Nace apagada: el equipo la enciende en la consola.
        assertThat(c.path("estado").asString()).isEqualTo("PAUSADA");
        assertThat(c.path("activa").asBoolean()).isFalse();
        assertThat(c.path("limites").path("privada_h").asInt()).isEqualTo(600);
        assertThat(c.path("limites").path("dm_h").asInt()).isEqualTo(3000);
        assertThat(c.path("limites").path("publica_h").asInt()).isEqualTo(300);
        assertThat(c.toString()).doesNotContain(CLAVE).doesNotContain("credencial");
        assertThat(meta.suscritas()).contains("INSTAGRAM:17841400000000001");

        String guardada = jdbc.sql("select credencial_cifrada from crm.red_cuenta").query(String.class).single();
        assertThat(guardada).startsWith("v1:").doesNotContain(CLAVE);
        assertThat(jdbc.sql("select activa from crm.red_cuenta").query(Boolean.class).single()).isFalse();
        String detalle = jdbc.sql("select detalle from crm.auditoria where accion = 'RED_CUENTA_CONECTADA'")
                .query(String.class).single();
        assertThat(detalle).doesNotContain(CLAVE);
    }

    @Test
    @DisplayName("la credencial viaja al portero cifrada con la clave de tránsito y solo así se recupera")
    void viajaCifrada() throws Exception {
        JsonNode c = conectarInstagram();

        JsonNode cuenta = leer(catalogo(0).andExpect(status().isOk())).path("cuentas").get(0);
        String viaje = cuenta.path("credencial_cifrada").asString();
        assertThat(viaje).doesNotStartWith("v1:").doesNotContain(CLAVE); // base64(nonce+cifrado), el formato que lee el portero
        assertThat(cifrado.delTransito(viaje)).isEqualTo(CLAVE);
        assertThat(cuenta.path("source_id").asString()).isEqualTo("cuenta:instagram:17841400000000001");
        assertThat(c.path("id").asString()).isNotBlank();
    }

    @Test
    @DisplayName("una clave que Meta rechaza es 422 y no se guarda nada")
    void claveInvalida() throws Exception {
        mvc.perform(post(BASE + "/cuentas").header("Idempotency-Key", Uuid7.nuevo().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"red\":\"INSTAGRAM\",\"idExterno\":\"1\",\"usuario\":\"x\",\"credencial\":\"invalida-clave-de-prueba-01\"}"))
                .andExpect(status().isUnprocessableContent());
        assertThat(jdbc.sql("select count(*) from crm.red_cuenta").query(Long.class).single()).isZero();
    }

    @Test
    @DisplayName("la misma solicitud devuelve la misma cuenta; la misma cuenta con otra solicitud es 409")
    void idempotencia() throws Exception {
        String clave = Uuid7.nuevo().toString();
        String cuerpo = "{\"red\":\"FACEBOOK\",\"idExterno\":\"1088\",\"usuario\":\"Renaser\",\"credencial\":\"EAAclave-de-pagina-de-prueba-1\"}";
        JsonNode a = leer(mvc.perform(post(BASE + "/cuentas").header("Idempotency-Key", clave)
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo)).andExpect(status().isCreated()));
        JsonNode b = leer(mvc.perform(post(BASE + "/cuentas").header("Idempotency-Key", clave)
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo)).andExpect(status().isCreated()));
        assertThat(b.path("id").asString()).isEqualTo(a.path("id").asString());

        mvc.perform(post(BASE + "/cuentas").header("Idempotency-Key", Uuid7.nuevo().toString())
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo)).andExpect(status().isConflict());
        assertThat(jdbc.sql("select count(*) from crm.red_cuenta").query(Long.class).single()).isEqualTo(1);
    }

    @Test
    @DisplayName("Messenger: una Página de Facebook se conecta y viaja al portero como «messenger»")
    void pagina() throws Exception {
        conectar("FACEBOOK", "1088", "Renaser", "EAAclave-de-pagina-de-prueba-1");

        assertThat(leer(catalogo(0)).path("cuentas").get(0).path("red").asString()).isEqualTo("messenger");
    }

    @Test
    @DisplayName("OAuth: el inicio da la dirección de Meta, la vuelta conecta y el state no sirve dos veces")
    void oauth() throws Exception {
        String url = leer(mvc.perform(post(BASE + "/cuentas/INSTAGRAM/oauth/inicio")).andExpect(status().isOk())).path("url").asString();
        String state = url.substring(url.indexOf("state=") + 6);

        mvc.perform(get(BASE + "/oauth/vuelta").param("code", "abc123").param("state", state))
                .andExpect(status().isFound()).andExpect(header().string("Location", org.hamcrest.Matchers.containsString("conexion=ok")));
        assertThat(jdbc.sql("select count(*) from crm.red_cuenta").query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("select credencial_cifrada from crm.red_cuenta").query(String.class).single()).startsWith("v1:");

        mvc.perform(get(BASE + "/oauth/vuelta").param("code", "abc123").param("state", state))
                .andExpect(status().isFound()).andExpect(header().string("Location", org.hamcrest.Matchers.containsString("conexion=error")));
        assertThat(jdbc.sql("select count(*) from crm.red_cuenta").query(Long.class).single()).isEqualTo(1);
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
