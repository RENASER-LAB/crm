package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.agente.aplicacion.GestionAgente;
import com.renaser.crm.renaser_crm.agente.aplicacion.GestionDocumentos;
import com.renaser.crm.renaser_crm.agente.dominio.DocumentoDelCerebro.Tipo;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/** Spec 041, C-04: las instrucciones y los documentos llegan al bot por el feed; sin agente la publicación no cambia. */
class AgenteEnElFeedIT extends BaseConversacionUS4 {

    static final UUID MARCA = UUID.fromString("0192a000-0000-7000-8000-000000000001");

    @Autowired GestionAgente agente;
    @Autowired GestionDocumentos documentos;

    @BeforeEach
    void limpio() {
        jdbc.sql("delete from crm.conversacion_publicacion").update();
        jdbc.sql("delete from crm.cuenta_marca where cuenta_id = ?").param(CUENTA).update();
        jdbc.sql("insert into crm.cuenta_marca (cuenta_id, marca_id, asignada_en) values (?, ?, current_timestamp)").params(CUENTA, MARCA).update();
    }

    /** La última revisión de una entidad del feed, o null. */
    JsonNode ultima(String entidad) throws Exception {
        JsonNode pagina = json.readTree(mvc.perform(get(BASE + "/publicaciones").header("Authorization", "Bearer " + TOKEN)
                .param("account_id", CUENTA.toString()).param("limit", "100")).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString());
        JsonNode ultimo = null;
        for (JsonNode item : pagina.path("items")) if (item.path("external_entity").asString().equals(entidad)) ultimo = item;
        return ultimo;
    }

    UUID doc(String titulo, boolean siempre) {
        return documentos.crear(MARCA, new GestionDocumentos.Datos(Tipo.CEREBRO, titulo, "Texto de " + titulo, List.of("taller"), siempre, true),
                "PRUEBA").id();
    }

    @Test
    @DisplayName("sin agente: ni facts.agente ni documentos, y la publicación de la marca es la de antes aunque haya documentos cargados")
    void sinAgente() throws Exception {
        JsonNode antes = ultima("marca:" + MARCA);
        doc("Sin agente", false);
        JsonNode despues = ultima("marca:" + MARCA);
        assertThat(despues.path("revision").asLong()).isEqualTo(antes.path("revision").asLong());
        assertThat(despues.path("content_hash").asString("")).isEqualTo(antes.path("content_hash").asString(""));
        assertThat(despues.path("content").path("facts").has("agente")).isFalse();
        assertThat(ultima("doc:" + jdbc.sql("select id from crm.conocimiento_doc").query(UUID.class).single())).isNull();
    }

    @Test
    @DisplayName("con una versión: facts.agente trae versión, instrucciones y los cinco textos; un cambio sube la revisión; volver atrás publica la copia")
    void conAgente() throws Exception {
        agente.guardar(MARCA, null, "Instrucciones uno", Map.of("pase_humano", "Te paso con alguien"), "PRUEBA");
        JsonNode uno = ultima("marca:" + MARCA);
        JsonNode a = uno.path("content").path("facts").path("agente");
        assertThat(a.path("version").asInt()).isEqualTo(1);
        assertThat(a.path("instrucciones").asString()).isEqualTo("Instrucciones uno");
        assertThat(a.path("textos").propertyNames()).containsExactlyInAnyOrder("es_asistente", "pase_humano", "sin_dato", "captura_recibida", "respaldo");
        assertThat(a.path("textos").path("pase_humano").asString()).isEqualTo("Te paso con alguien");
        agente.guardar(MARCA, 1, "Instrucciones dos", Map.of(), "PRUEBA");
        assertThat(ultima("marca:" + MARCA).path("revision").asLong()).isEqualTo(uno.path("revision").asLong() + 1);
        agente.restaurar(MARCA, 1, "PRUEBA");
        JsonNode tres = ultima("marca:" + MARCA);
        assertThat(tres.path("content").path("facts").path("agente").path("version").asInt()).isEqualTo(3);
        assertThat(tres.path("content").path("facts").path("agente").path("instrucciones").asString()).isEqualTo("Instrucciones uno");
    }

    @Test
    @DisplayName("los documentos activos entran como doc:<id> con su revisión; editar uno cambia solo el suyo; desactivarlo lo retira; sin secretos")
    void documentosEnElFeed() throws Exception {
        agente.guardar(MARCA, null, "Instrucciones", Map.of(), "PRUEBA");
        UUID a = doc("Uno", true);
        UUID b = doc("Dos", false);
        JsonNode marcaAntes = ultima("marca:" + MARCA);
        JsonNode da = ultima("doc:" + a);
        assertThat(da.path("content").path("type").asString()).isEqualTo("DOCUMENTO");
        assertThat(da.path("content").path("respuesta").asString()).isEqualTo("Texto de Uno");
        assertThat(da.path("content").path("palabras")).hasSize(1);
        JsonNode f = da.path("content").path("facts");
        assertThat(f.path("doc_revision").asInt()).isEqualTo(1);
        assertThat(f.path("siempre").asBoolean()).isTrue();
        assertThat(f.path("marca_id").asString()).isEqualTo(MARCA.toString());
        assertThat(da.toString()).doesNotContain("+51").doesNotContain("http");
        long revisionB = ultima("doc:" + b).path("revision").asLong();

        documentos.editar(MARCA, a, new GestionDocumentos.Datos(Tipo.OBJECION, "Uno", "Texto nuevo", List.of("taller"), null, null), "PRUEBA");
        assertThat(ultima("doc:" + a).path("content").path("facts").path("doc_revision").asInt()).isEqualTo(2);
        assertThat(ultima("doc:" + a).path("revision").asLong()).isEqualTo(2);
        assertThat(ultima("doc:" + b).path("revision").asLong()).isEqualTo(revisionB);
        assertThat(ultima("marca:" + MARCA).path("revision").asLong()).isEqualTo(marcaAntes.path("revision").asLong());

        documentos.desactivar(MARCA, b, "PRUEBA");
        assertThat(ultima("doc:" + b).path("retired").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("agenda_solo_tras_evento: se edita por la consola y se publica en facts.agendas solo cuando es false; el valor por defecto no cambia la publicación")
    void agendaSoloTrasEvento() throws Exception {
        UUID agenda = UUID.randomUUID();
        java.sql.Timestamp t = java.sql.Timestamp.from(java.time.Instant.now());
        jdbc.sql("insert into crm.agenda (id, marca_id, nombre, responsable, duracion_min, cuenta_id, zona, anticipacion_horas, dias_adelante,"
                + " aviso_largo_min, aviso_corto_min, frases, plantillas, textos, activa, creada_en, actualizada_en)"
                + " values (?, ?, 'Asesoría', 'Kelin', 30, ?, 'America/Lima', 0, 14, 1440, 60, ?, '{}', '{}', true, ?, ?)")
                .params(agenda, MARCA, CUENTA, new String[0], t, t).update();
        JsonNode antes = ultima("marca:" + MARCA);
        assertThat(antes.path("content").path("facts").path("agendas").get(0).has("agente_solo_tras_evento")).isFalse();
        String base = "{\"nombre\":\"Asesoría\",\"responsable\":\"Kelin\",\"duracionMin\":30,\"cuentaId\":\"" + CUENTA + "\"";
        // Editar sin el campo no cambia nada, ni la publicación.
        JsonNode igual = json.readTree(mvc.perform(put("/api/admin/agendas/" + agenda, base + "}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(igual.get("agenteSoloTrasEvento").asBoolean()).isTrue();
        assertThat(ultima("marca:" + MARCA).path("revision").asLong()).isEqualTo(antes.path("revision").asLong());
        JsonNode libre = json.readTree(mvc.perform(put("/api/admin/agendas/" + agenda, base + ",\"agenteSoloTrasEvento\":false}")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(libre.get("agenteSoloTrasEvento").asBoolean()).isFalse();
        JsonNode con = ultima("marca:" + MARCA);
        assertThat(con.path("revision").asLong()).isEqualTo(antes.path("revision").asLong() + 1);
        assertThat(con.path("content").path("facts").path("agendas").get(0).path("agente_solo_tras_evento").asBoolean(true)).isFalse();
        mvc.perform(put("/api/admin/agendas/" + agenda, base + "}")).andExpect(status().isOk());
        assertThat(jdbc.sql("select agente_solo_tras_evento from crm.agenda where id = ?").param(agenda).query(Boolean.class).single()).isFalse();
        mvc.perform(put("/api/admin/agendas/" + agenda, base + ",\"agenteSoloTrasEvento\":true}")).andExpect(status().isOk());
        assertThat(ultima("marca:" + MARCA).path("content").path("facts").path("agendas").get(0).has("agente_solo_tras_evento")).isFalse();
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder put(String url, String cuerpo) {
        return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(url)
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(cuerpo);
    }
}
