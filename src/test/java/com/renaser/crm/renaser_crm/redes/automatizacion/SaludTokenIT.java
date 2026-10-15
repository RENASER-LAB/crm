package com.renaser.crm.renaser_crm.redes.automatizacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.CifradoRedes;
import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.SaludDeTokens;
import com.renaser.crm.renaser_crm.redes.automatizacion.infraestructura.FalsoOAuthMeta;
import com.renaser.crm.renaser_crm.redes.automatizacion.infraestructura.PorteroFalso;

import tools.jackson.databind.JsonNode;

/**
 * La verificación horaria del token por cuenta (specs/014, T031) y el panel de salud (fase 3): una clave que
 * Meta rechaza deja la cuenta en {@code REQUIERE_RECONEXION} con aviso y el portero la suelta; una a 10 días de
 * vencer se renueva sola; un fallo de red no cambia nada; y el panel sigue con lo último del CRM si el portero
 * cae.
 */
class SaludTokenIT extends PruebaRedes {

    @Autowired
    SaludDeTokens salud;

    @Autowired
    FalsoOAuthMeta meta;

    @Autowired
    PorteroFalso portero;

    @Autowired
    CifradoRedes cifrado;

    @Test
    @DisplayName("una clave que Meta rechaza: REQUIERE_RECONEXION con motivo, aviso en la auditoría y sin credencial al portero")
    void requiereReconexion() throws Exception {
        String id = conectar("INSTAGRAM", "9001", "cuenta.uno", "IGAAclave-que-despues-muere-01").path("id").asString();
        long antes = leer(catalogo(0)).path("revision").asLong();
        meta.invalidar("IGAAclave-que-despues-muere-01");

        salud.verificarTodas();

        JsonNode c = leer(mvc.perform(get(BASE + "/cuentas")).andExpect(status().isOk())).get(0);
        assertThat(c.path("estado").asString()).isEqualTo("REQUIERE_RECONEXION");
        assertThat(c.path("motivoEstado").asString()).isNotBlank();
        JsonNode enCatalogo = leer(catalogo(antes)).path("cuentas").get(0);
        assertThat(enCatalogo.path("estado").asString()).isEqualTo("REQUIERE_RECONEXION");
        assertThat(enCatalogo.path("credencial_cifrada").isNull()).isTrue();
        assertThat(jdbc.sql("select actor from crm.auditoria where accion = 'RED_CUENTA_RECONEXION'").query(String.class).single())
                .isEqualTo("sistema");
        mvc.perform(post(BASE + "/cuentas/" + id + "/reanudar")).andExpect(status().isConflict());
        assertThat(leer(mvc.perform(get(BASE + "/cuentas/" + id + "/salud")).andExpect(status().isOk())).path("tokenValido").asBoolean())
                .isFalse();
    }

    @Test
    @DisplayName("a 10 días o menos de vencer la clave se renueva sola y el portero recibe la nueva")
    void renueva() throws Exception {
        conectar("INSTAGRAM", "9002", "cuenta.dos", "corta-clave-a-punto-de-vencer-001");
        long antes = leer(catalogo(0)).path("revision").asLong();

        salud.verificarTodas();

        JsonNode c = leer(catalogo(antes)).path("cuentas").get(0);
        String claro = cifrado.delTransito(c.path("credencial_cifrada").asString(), c.path("source_id").asString());
        assertThat(claro).startsWith("ampliada-");
        assertThat(c.path("estado").asString()).isEqualTo("PAUSADA");
        assertThat(jdbc.sql("select salud_verificada_en from crm.red_cuenta").query(java.sql.Timestamp.class).single()).isNotNull();
    }

    @Test
    @DisplayName("una clave sana solo anota la verificación: no sube la revisión del catálogo")
    void sana() throws Exception {
        conectarInstagram();
        long antes = leer(catalogo(0)).path("revision").asLong();

        salud.verificarTodas();

        assertThat(leer(catalogo(0)).path("revision").asLong()).isEqualTo(antes);
        assertThat(jdbc.sql("select count(*) from crm.red_cuenta where salud_verificada_en is not null").query(Long.class).single()).isEqualTo(1);
    }

    @Test
    @DisplayName("panel de salud: del portero cuando responde; con lo último del CRM cuando cae")
    void panel() throws Exception {
        UUID id = UUID.fromString(conectarInstagram().path("id").asString());
        salud.verificar(id);

        JsonNode sano = leer(mvc.perform(get(BASE + "/cuentas/" + id + "/salud")).andExpect(status().isOk()));
        assertThat(sano.path("fuente").asString()).isEqualTo("PORTERO");
        assertThat(sano.path("estado").asString()).isEqualTo("PAUSADA");
        assertThat(sano.path("tokenValido").asBoolean()).isTrue();
        assertThat(sano.path("cupo").path("privada_h").asInt()).isEqualTo(600);

        portero.caido(true);
        try {
            JsonNode caido = leer(mvc.perform(get(BASE + "/cuentas/" + id + "/salud")).andExpect(status().isOk()));
            assertThat(caido.path("fuente").asString()).isEqualTo("CRM");
            assertThat(caido.path("tokenValido").asBoolean()).isTrue();
        } finally {
            portero.caido(false);
        }
    }
}
