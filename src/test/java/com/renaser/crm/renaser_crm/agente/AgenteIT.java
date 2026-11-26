package com.renaser.crm.renaser_crm.agente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Spec 041, C-02: instrucciones y textos del agente por marca, con versiones, de punta a punta en H2. */
class AgenteIT extends PruebaDeIntegracion {

    static final UUID MARCA = UUID.fromString("0192a000-0000-7000-8000-000000000001");
    static final String BASE = "/api/admin/marcas/" + MARCA + "/agente";

    @Autowired ObjectMapper json;

    private JsonNode guardar(String cuerpo, int estado) throws Exception {
        return json.readTree(mvc.perform(put(BASE).contentType(MediaType.APPLICATION_JSON).content(cuerpo)).andExpect(status().is(estado))
                .andReturn().getResponse().getContentAsString());
    }

    private JsonNode ver() throws Exception {
        return json.readTree(mvc.perform(get(BASE)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    @Test
    @DisplayName("una marca nueva no tiene agente: versión nula, instrucciones vacías, siete textos vacíos (spec 042 suma captura_rechazada y acceso_vip) y ninguna versión")
    void nace_sin_agente() throws Exception {
        JsonNode v = ver();
        assertThat(v.get("version").isNull()).isTrue();
        assertThat(v.get("instrucciones").asText()).isEmpty();
        assertThat(v.get("textos")).hasSize(7);
        v.get("textos").forEach(t -> assertThat(t.asText()).isEmpty());
        assertThat(v.get("versiones")).isEmpty();
    }

    @Test
    @DisplayName("guardar crea la versión 1, 2, 3; las versiones se listan de la más nueva a la más vieja y la auditoría no lleva el texto")
    void versiona() throws Exception {
        JsonNode uno = guardar("{\"instrucciones\":\"Primera\",\"textos\":{\"pase_humano\":\"Te paso con {nombre}\"}}", 200);
        assertThat(uno.get("version").asInt()).isEqualTo(1);
        assertThat(uno.get("textos").get("pase_humano").asText()).isEqualTo("Te paso con {nombre}");
        assertThat(uno.get("textos").get("sin_dato").asText()).isEmpty();
        JsonNode dos = guardar("{\"versionBase\":1,\"instrucciones\":\"Segunda\"}", 200);
        assertThat(dos.get("version").asInt()).isEqualTo(2);
        assertThat(dos.get("instrucciones").asText()).isEqualTo("Segunda");
        assertThat(dos.get("versiones")).hasSize(2);
        assertThat(dos.get("versiones").get(0).get("version").asInt()).isEqualTo(2);
        assertThat(jdbc.sql("select agente_version from crm.marca where id = ?").param(MARCA).query(Integer.class).single()).isEqualTo(2);
        var detalles = jdbc.sql("select detalle from crm.auditoria where accion = 'AGENTE_VERSION_CREADA'").query(String.class).list();
        assertThat(detalles).hasSize(2);
        detalles.forEach(d -> assertThat(d).doesNotContain("Primera").doesNotContain("Segunda"));
    }

    @Test
    @DisplayName("409 version_desactualizada si versionBase no es la vigente, y también al guardar la primera dos veces sin base")
    void noSePisan() throws Exception {
        guardar("{\"instrucciones\":\"Uno\"}", 200);
        guardar("{\"versionBase\":1,\"instrucciones\":\"Dos\"}", 200);
        JsonNode e = guardar("{\"versionBase\":1,\"instrucciones\":\"Tres\"}", 409);
        assertThat(e.get("code").asText()).isEqualTo("version_desactualizada");
        guardar("{\"instrucciones\":\"Otra primera\"}", 409);
        assertThat(ver().get("version").asInt()).isEqualTo(2);
    }

    @Test
    @DisplayName("restaurar crea una versión nueva copia de la elegida y guarda de cuál viene")
    void restaura() throws Exception {
        guardar("{\"instrucciones\":\"Uno\",\"textos\":{\"respaldo\":\"Un momento\"}}", 200);
        guardar("{\"versionBase\":1,\"instrucciones\":\"Dos\"}", 200);
        JsonNode r = json.readTree(mvc.perform(post(BASE + "/versiones/1/restaurar")).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString());
        assertThat(r.get("version").asInt()).isEqualTo(3);
        assertThat(r.get("instrucciones").asText()).isEqualTo("Uno");
        assertThat(r.get("textos").get("respaldo").asText()).isEqualTo("Un momento");
        assertThat(r.get("versiones").get(0).get("restauradaDe").asInt()).isEqualTo(1);
        assertThat(r.get("versiones")).hasSize(3);
        mvc.perform(post(BASE + "/versiones/9/restaurar")).andExpect(status().isNotFound());
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'AGENTE_VERSION_RESTAURADA'").query(Long.class).single()).isEqualTo(1);
    }

    @Test
    @DisplayName("422 agente_invalido: más de 12 000 caracteres, variable desconocida, clave desconocida o un texto de más de 600")
    void validaciones() throws Exception {
        assertThat(guardar("{\"instrucciones\":\"" + "x".repeat(12001) + "\"}", 422).get("code").asText()).isEqualTo("agente_invalido");
        guardar("{\"instrucciones\":\"" + "x".repeat(12000) + "\"}", 200);
        assertThat(guardar("{\"versionBase\":1,\"instrucciones\":\"a\",\"textos\":{\"sin_dato\":\"Hola {apellido}\"}}", 422).get("code").asText())
                .isEqualTo("variable_desconocida");
        guardar("{\"versionBase\":1,\"instrucciones\":\"a\",\"textos\":{\"sin_dato\":\"Hola {nombre\"}}", 422);
        guardar("{\"versionBase\":1,\"instrucciones\":\"a\",\"textos\":{\"saludo\":\"Hola\"}}", 422);
        guardar("{\"versionBase\":1,\"instrucciones\":\"a\",\"textos\":{\"sin_dato\":\"" + "y".repeat(601) + "\"}}", 422);
        guardar("{\"versionBase\":1,\"instrucciones\":\"a\",\"textos\":{\"sin_dato\":\"Hola {nombre}, soy {asistente} de {marca}\"}}", 200);
        assertThat(ver().get("version").asInt()).isEqualTo(2);
    }

    @Test
    @DisplayName("marca archivada: 409 marca_archivada al guardar y al restaurar; marca inexistente: 404")
    void archivada() throws Exception {
        guardar("{\"instrucciones\":\"Uno\"}", 200);
        jdbc.sql("update crm.marca set archivada_en = current_timestamp where id = ?").param(MARCA).update();
        assertThat(guardar("{\"versionBase\":1,\"instrucciones\":\"Dos\"}", 409).get("code").asText()).isEqualTo("marca_archivada");
        mvc.perform(post(BASE + "/versiones/1/restaurar")).andExpect(status().isConflict());
        mvc.perform(get("/api/admin/marcas/" + UUID.randomUUID() + "/agente")).andExpect(status().isNotFound());
    }
}
