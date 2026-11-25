package com.renaser.crm.renaser_crm.agente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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

/** Spec 041, C-03: documentos del segundo cerebro, de punta a punta en H2. */
class DocumentosIT extends PruebaDeIntegracion {

    static final UUID MARCA = UUID.fromString("0192a000-0000-7000-8000-000000000001");
    static final UUID OTRA = UUID.fromString("0192a000-0000-7000-8000-000000000002");
    static final String BASE = "/api/admin/marcas/" + MARCA + "/documentos";

    @Autowired ObjectMapper json;

    private JsonNode enviar(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder m, String cuerpo, int estado) throws Exception {
        if (cuerpo != null) m.contentType(MediaType.APPLICATION_JSON).content(cuerpo);
        return json.readTree(mvc.perform(m).andExpect(status().is(estado)).andReturn().getResponse().getContentAsString());
    }

    private JsonNode alta(String titulo, int estado) throws Exception {
        return enviar(post(BASE), "{\"tipo\":\"CEREBRO\",\"titulo\":\"" + titulo + "\",\"texto\":\"Texto de prueba\",\"palabras\":[\"taller\",\"Taller \"]}", estado);
    }

    @Test
    @DisplayName("alta: nace activo, sin «siempre», en la revisión 1 y con las palabras limpias; edición sube la revisión; auditoría")
    void altaYEdicion() throws Exception {
        JsonNode d = alta("Qué es el taller", 201);
        assertThat(d.get("revision").asInt()).isEqualTo(1);
        assertThat(d.get("activo").asBoolean()).isTrue();
        assertThat(d.get("siempre").asBoolean()).isFalse();
        assertThat(d.get("palabras")).hasSize(1);
        String url = BASE + "/" + d.get("id").asText();
        JsonNode e = enviar(put(url), "{\"tipo\":\"OBJECION\",\"titulo\":\"Está caro\",\"texto\":\"Nuevo\",\"siempre\":true}", 200);
        assertThat(e.get("revision").asInt()).isEqualTo(2);
        assertThat(e.get("siempre").asBoolean()).isTrue();
        assertThat(e.get("tipo").asText()).isEqualTo("OBJECION");
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion in ('AGENTE_DOCUMENTO_CREADO','AGENTE_DOCUMENTO_ACTUALIZADO')")
                .query(Long.class).single()).isEqualTo(2);
    }

    @Test
    @DisplayName("el PUT con la revisión que se veía: si ya no es la vigente, 409 revision_obsoleta; el POST acepta Idempotency-Key")
    void revisionObsoleta() throws Exception {
        JsonNode d = json.readTree(mvc.perform(post(BASE).header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"tipo\":\"CEREBRO\",\"titulo\":\"Uno\",\"texto\":\"T\"}")).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        String url = BASE + "/" + d.get("id").asText();
        enviar(put(url), "{\"tipo\":\"CEREBRO\",\"titulo\":\"Uno\",\"texto\":\"T2\",\"revision\":1}", 200);
        assertThat(enviar(put(url), "{\"tipo\":\"CEREBRO\",\"titulo\":\"Uno\",\"texto\":\"T3\",\"revision\":1}", 409).get("code").asText())
                .isEqualTo("revision_obsoleta");
        enviar(put(url), "{\"tipo\":\"CEREBRO\",\"titulo\":\"Uno\",\"texto\":\"T3\",\"revision\":2}", 200);
    }

    @Test
    @DisplayName("desactivar no borra: sube la revisión, sale de la lista de activos y vuelve con PUT activo true; la lista filtra por tipo, estado y texto")
    void desactivar() throws Exception {
        JsonNode d = alta("Uno", 201);
        alta("Dos", 201);
        String url = BASE + "/" + d.get("id").asText();
        JsonNode off = enviar(delete(url), null, 200);
        assertThat(off.get("activo").asBoolean()).isFalse();
        assertThat(off.get("revision").asInt()).isEqualTo(2);
        assertThat(enviar(get(BASE + "?estado=ACTIVO"), null, 200).get("total").asInt()).isEqualTo(1);
        assertThat(enviar(get(BASE + "?estado=INACTIVO"), null, 200).get("total").asInt()).isEqualTo(1);
        assertThat(enviar(get(BASE + "?q=DOS"), null, 200).get("total").asInt()).isEqualTo(1);
        assertThat(enviar(get(BASE + "?tipo=OBJECION"), null, 200).get("total").asInt()).isZero();
        JsonNode on = enviar(put(url), "{\"tipo\":\"CEREBRO\",\"titulo\":\"Uno\",\"texto\":\"T\",\"activo\":true}", 200);
        assertThat(on.get("activo").asBoolean()).isTrue();
        assertThat(on.get("revision").asInt()).isEqualTo(3);
        assertThat(jdbc.sql("select count(*) from crm.conocimiento_doc").query(Long.class).single()).isEqualTo(2);
    }

    @Test
    @DisplayName("422: texto de más de 4000, más de 20 palabras, título vacío o tipo desconocido; el documento 201 de la marca pasa del tope de 200 activos")
    void validaciones() throws Exception {
        enviar(post(BASE), "{\"tipo\":\"CEREBRO\",\"titulo\":\"A\",\"texto\":\"" + "x".repeat(4001) + "\"}", 422);
        enviar(post(BASE), "{\"tipo\":\"CEREBRO\",\"titulo\":\"A\",\"texto\":\"x\",\"palabras\":["
                + String.join(",", java.util.stream.IntStream.range(0, 21).mapToObj(i -> "\"palabra" + i + "\"").toList()) + "]}", 422);
        enviar(post(BASE), "{\"tipo\":\"CEREBRO\",\"titulo\":\" \",\"texto\":\"x\"}", 422);
        enviar(post(BASE), "{\"tipo\":\"OTRO\",\"titulo\":\"A\",\"texto\":\"x\"}", 422);
        enviar(post(BASE), "{\"tipo\":\"CEREBRO\",\"titulo\":\"A\",\"texto\":\"x\",\"palabras\":[\"a\"]}", 422);
        java.sql.Timestamp t = java.sql.Timestamp.from(java.time.Instant.now());
        for (int i = 0; i < 200; i++) {
            jdbc.sql("insert into crm.conocimiento_doc (id, marca_id, tipo, titulo, texto, palabras, creada_en, actualizada_en)"
                    + " values (?, ?, 'CEREBRO', ?, 'x', ?, ?, ?)").params(UUID.randomUUID(), MARCA, "Doc " + i, new String[0], t, t).update();
        }
        assertThat(alta("Uno más", 422).get("code").asText()).isEqualTo("documentos_tope");
        enviar(post(BASE), "{\"tipo\":\"CEREBRO\",\"titulo\":\"Inactivo\",\"texto\":\"x\",\"activo\":false}", 201);
    }

    @Test
    @DisplayName("un documento de otra marca es 404, y una marca archivada da 409")
    void aislamiento() throws Exception {
        JsonNode d = alta("Mío", 201);
        String ajena = "/api/admin/marcas/" + OTRA + "/documentos/" + d.get("id").asText();
        enviar(put(ajena), "{\"tipo\":\"CEREBRO\",\"titulo\":\"X\",\"texto\":\"x\"}", 404);
        enviar(delete(ajena), null, 404);
        jdbc.sql("update crm.marca set archivada_en = current_timestamp where id = ?").param(MARCA).update();
        assertThat(alta("Otro", 409).get("code").asText()).isEqualTo("marca_archivada");
        enviar(get("/api/admin/marcas/" + UUID.randomUUID() + "/documentos"), null, 404);
    }
}
