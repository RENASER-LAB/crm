package com.renaser.crm.renaser_crm.redes.automatizacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.RecepcionDelPortero;
import com.renaser.crm.renaser_crm.shared.Uuid7;

import tools.jackson.databind.JsonNode;

/**
 * Lo que entrega el portero (specs/014, T033): contactos de red con su campaña y etiqueta, vínculo SOLO por el
 * código de WhatsApp, 409 por teléfono ya vinculado, y todo idempotente. Del id de la red solo se guarda el hash.
 */
class RecepcionIT extends PruebaRedes {

    private static final String RED = "/api/integraciones/redes/v1";
    private static final String PERSONA = "17841499999999999";
    private static final String TEL = "+51987654321";

    private String cuenta;
    private String sourceCuenta;
    private UUID campana;

    @BeforeEach
    void preparar() throws Exception {
        cuenta = conectarInstagram().path("id").asString();
        sourceCuenta = "cuenta:instagram:17841400000000001";
        Evento e = crearEvento("evento-recepcion", 30, 5);
        campana = campana(e);
    }

    private ResultActions enviar(String ruta, String clave, String cuerpo, String token) throws Exception {
        return mvc.perform(post(RED + ruta).header("Authorization", "Bearer " + token).header("Idempotency-Key", clave)
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    private String sobreDeContacto(String persona, String etiqueta) {
        return "{\"contactos\":[{\"red\":\"instagram\",\"cuenta\":\"" + sourceCuenta + "\",\"id_externo\":\"" + persona
                + "\",\"usuario\":\"persona_x\",\"campana\":\"" + campana + "\",\"regla\":\"regla:" + Uuid7.nuevo()
                + "\",\"publicacion\":\"18000000000000001\",\"etiqueta\":\"" + etiqueta + "\",\"ocurrio_en\":\"2026-10-15T15:00:00Z\"}]}";
    }

    private String vinculo(String persona, String telefono, String metodo, String evidencia) {
        return "{\"id_externo\":\"" + persona + "\",\"cuenta\":\"" + sourceCuenta + "\",\"telefono\":\"" + telefono
                + "\",\"metodo\":\"" + metodo + "\",\"evidence_hash\":\"" + evidencia + "\",\"verificado_en\":\"2026-10-15T15:05:00Z\"}";
    }

    @Test
    @DisplayName("el contacto de red se guarda con el hash del id, la campaña y la etiqueta; repetir el sobre no duplica")
    void contactoIdempotente() throws Exception {
        String sobre = sobreDeContacto(PERSONA, "catalogo");
        for (int i = 0; i < 3; i++) enviar("/interacciones", "sobre-uno", sobre, SERVICIO).andExpect(status().isOk());

        assertThat(jdbc.sql("select count(*) from crm.contacto_red").query(Long.class).single()).isEqualTo(1);
        String hash = jdbc.sql("select id_externo_hash from crm.contacto_red").query(String.class).single();
        assertThat(hash).isEqualTo(RecepcionDelPortero.hash(PERSONA)).doesNotContain(PERSONA);
        assertThat(jdbc.sql("select campana_id from crm.contacto_red").query(UUID.class).single()).isEqualTo(campana);
        assertThat(jdbc.sql("select telefono_normalizado from crm.contacto_red").query(String.class).optional()).isEmpty();
    }

    @Test
    @DisplayName("agregados y resúmenes entran como valores absolutos y se pueden consultar; un sobre repetido no duplica")
    void agregadosYResumenes() throws Exception {
        String regla = "regla:" + Uuid7.nuevo();
        String sobre = "{\"agregados\":[{\"fecha\":\"2026-10-14\",\"cuenta\":\"" + sourceCuenta
                + "\",\"publicacion\":\"18000000000000001\",\"regla\":\"" + regla + "\",\"etapa\":\"COMENTARIO\",\"personas\":12},"
                + "{\"fecha\":\"2026-10-14\",\"cuenta\":\"" + sourceCuenta + "\",\"publicacion\":\"18000000000000001\",\"regla\":\""
                + regla + "\",\"etapa\":\"DM\",\"personas\":9}],\"resumenes\":[{\"cuenta\":\"" + sourceCuenta
                + "\",\"publicacion\":\"18000000000000001\",\"tipo\":\"COMENTARIO\",\"resultado\":\"COINCIDIO\","
                + "\"texto\":\"<b>quiero</b> el catálogo\",\"ocurrio_en\":\"2026-10-15T15:00:00Z\"}]}";
        enviar("/interacciones", "sobre-dos", sobre, SERVICIO).andExpect(status().isOk());
        enviar("/interacciones", "sobre-dos", sobre.replace("\"personas\":12", "\"personas\":14"), SERVICIO).andExpect(status().isOk());
        enviar("/interacciones", "sobre-dos", sobre, SERVICIO).andExpect(status().isOk());

        assertThat(jdbc.sql("select count(*) from crm.red_embudo_dia").query(Long.class).single()).isEqualTo(2);
        assertThat(jdbc.sql("select personas from crm.red_embudo_dia where etapa = 'COMENTARIO'").query(Integer.class).single()).isEqualTo(12);
        assertThat(jdbc.sql("select count(*) from crm.red_interaccion_resumen").query(Long.class).single()).isEqualTo(1);

        JsonNode registro = leer(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .get(BASE + "/interacciones").param("q", "catálogo")).andExpect(status().isOk()));
        assertThat(registro.get(0).path("resultado").asString()).isEqualTo("COINCIDIO");
        assertThat(registro.get(0).path("motivo").asString()).isNotBlank();
        assertThat(registro.get(0).path("texto").asString()).contains("<b>quiero</b>");
    }

    @Test
    @DisplayName("el vínculo solo vale con el código de WhatsApp: pasa la etiqueta y el interesado con la campaña")
    void vinculo() throws Exception {
        enviar("/interacciones", "s1", sobreDeContacto(PERSONA, "catalogo"), SERVICIO).andExpect(status().isOk());

        JsonNode v = leer(enviar("/vinculos", "v1", vinculo(PERSONA, TEL, "CODIGO_WHATSAPP", "abc123"), SERVICIO).andExpect(status().isOk()));
        assertThat(v.path("contacto_id").asString()).isNotBlank();
        assertThat(v.path("repetido").asBoolean()).isFalse();

        assertThat(jdbc.sql("select telefono_normalizado from crm.contacto_red").query(String.class).single()).isEqualTo(TEL);
        assertThat(jdbc.sql("select etiqueta from crm.contacto_etiqueta where telefono_normalizado = ?").param(TEL)
                .query(String.class).list()).containsExactly("catalogo");
        assertThat(jdbc.sql("select campana_id from crm.interesado where telefono_normalizado = ?").param(TEL)
                .query(UUID.class).single()).isEqualTo(campana);
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'RED_VINCULO_CREADO'").query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("select detalle from crm.auditoria where accion = 'RED_VINCULO_CREADO'").query(String.class).single())
                .doesNotContain("987654321");

        assertThat(leer(enviar("/vinculos", "v1", vinculo(PERSONA, TEL, "CODIGO_WHATSAPP", "abc123"), SERVICIO)
                .andExpect(status().isOk())).path("repetido").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("sin el código de WhatsApp no hay vínculo; con otro método, 422")
    void sinCodigoNoHayVinculo() throws Exception {
        enviar("/interacciones", "s1", sobreDeContacto(PERSONA, "catalogo"), SERVICIO).andExpect(status().isOk());

        enviar("/vinculos", "v2", vinculo(PERSONA, TEL, "TELEFONO_DECLARADO", "abc123"), SERVICIO).andExpect(status().isUnprocessableContent());
        enviar("/vinculos", "v3", vinculo(PERSONA, TEL, "CODIGO_WHATSAPP", ""), SERVICIO).andExpect(status().isUnprocessableContent());
        enviar("/vinculos", "v4", vinculo("nadie-conocido", TEL, "CODIGO_WHATSAPP", "abc123"), SERVICIO).andExpect(status().isNotFound());
        assertThat(jdbc.sql("select telefono_normalizado from crm.contacto_red").query(String.class).optional()).isEmpty();
    }

    @Test
    @DisplayName("409: un teléfono ya vinculado a otro contacto, y un contacto ya vinculado a otro teléfono")
    void conflictos() throws Exception {
        enviar("/interacciones", "s1", sobreDeContacto(PERSONA, "catalogo"), SERVICIO).andExpect(status().isOk());
        enviar("/interacciones", "s2", sobreDeContacto("otra-persona-22", "catalogo"), SERVICIO).andExpect(status().isOk());
        enviar("/vinculos", "v1", vinculo(PERSONA, TEL, "CODIGO_WHATSAPP", "abc"), SERVICIO).andExpect(status().isOk());

        enviar("/vinculos", "v2", vinculo("otra-persona-22", TEL, "CODIGO_WHATSAPP", "def"), SERVICIO).andExpect(status().isConflict());
        enviar("/vinculos", "v3", vinculo(PERSONA, "+51911111111", "CODIGO_WHATSAPP", "ghi"), SERVICIO).andExpect(status().isConflict());
    }

    @Test
    @DisplayName("revocar exige motivo, libera el teléfono y no borra el rastro")
    void revocar() throws Exception {
        enviar("/interacciones", "s1", sobreDeContacto(PERSONA, "catalogo"), SERVICIO).andExpect(status().isOk());
        UUID contacto = UUID.fromString(leer(enviar("/vinculos", "v1", vinculo(PERSONA, TEL, "CODIGO_WHATSAPP", "abc"), SERVICIO)
                .andExpect(status().isOk())).path("contacto_id").asString());

        mvc.perform(post(BASE + "/vinculos/" + contacto + "/revocar").contentType(MediaType.APPLICATION_JSON).content("{\"motivo\":\"\"}"))
                .andExpect(status().isUnprocessableContent());
        mvc.perform(post(BASE + "/vinculos/" + contacto + "/revocar").contentType(MediaType.APPLICATION_JSON)
                .content("{\"motivo\":\"La persona pidió que se quite\"}")).andExpect(status().isNoContent());

        assertThat(jdbc.sql("select count(*) from crm.contacto_red where telefono_normalizado is null and revocado_en is not null")
                .query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("select revocado_motivo from crm.contacto_red").query(String.class).single()).contains("pidió");
        enviar("/vinculos", "v5", vinculo("otra-persona-33", TEL, "CODIGO_WHATSAPP", "xyz"), SERVICIO).andExpect(status().isNotFound());
        assertThat(jdbc.sql("select accion from crm.auditoria where accion like 'RED_VINCULO_%'").query(String.class).list())
                .containsExactlyInAnyOrder("RED_VINCULO_CREADO", "RED_VINCULO_REVOCADO");
    }

    @Test
    @DisplayName("sin la credencial del portero: 401 sin cabecera y 403 con otra")
    void credencial() throws Exception {
        mvc.perform(post(RED + "/interacciones").header("Idempotency-Key", "k").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        enviar("/interacciones", "k", "{}", "otra").andExpect(status().isForbidden());
        enviar("/vinculos", "k", "{}", "otra").andExpect(status().isForbidden());
        assertThat(List.of(cuenta)).isNotEmpty();
    }
}
