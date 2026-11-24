package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;

/**
 * La marca y su cerebro llegan al bot por el feed de publicaciones (spec 038, C1, FR-04 y FR-26): {@code marca:<id>} con
 * su voz y los números que tiene asignados, y la pregunta de una marca con {@code facts.marca_id}.
 */
class PublicacionesMarcasIT extends BaseConversacionUS4 {

    static final UUID MARCA = UUID.fromString("0192a000-0000-7000-8000-000000000001");
    static final UUID NUMERO_A = UUID.fromString("0199aabc-0000-7000-8000-0000000000a1");
    static final UUID NUMERO_B = UUID.fromString("0199aabc-0000-7000-8000-0000000000b2");

    @BeforeEach
    void limpio() {
        jdbc.sql("delete from crm.conocimiento_faq").update();
        jdbc.sql("delete from crm.conversacion_publicacion").update();
    }

    /** Lo vigente del feed para una entidad: la última revisión de cada una, o nulo si nunca se publicó. */
    JsonNode ultima(String entidad) throws Exception {
        JsonNode ultimo = null;
        var peticion = get(BASE + "/publicaciones").header("Authorization", "Bearer " + TOKEN_LECTURA)
                .param("account_id", CUENTA.toString()).param("limit", "100");
        JsonNode pagina = json.readTree(mvc.perform(peticion).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString());
        for (JsonNode item : pagina.path("items")) {
            if (item.path("external_entity").asString().equals(entidad)) ultimo = item;
        }
        return ultimo;
    }

    long revisiones(String entidad) {
        return jdbc.sql("select count(*) from crm.conversacion_publicacion where entidad_externa = ?").param(entidad)
                .query(Long.class).single();
    }

    void asignar(UUID numero, UUID marca) {
        jdbc.sql("delete from crm.cuenta_marca where cuenta_id = ?").param(numero).update();
        if (marca != null) {
            jdbc.sql("insert into crm.cuenta_marca (cuenta_id, marca_id, asignada_en) values (?, ?, current_timestamp)")
                    .params(numero, marca).update();
        }
    }

    @Test
    @DisplayName("el feed trae marca:<id> con voz y números; reasignar o cambiar la voz sube la revisión; sin cambios no anota nada")
    void laMarcaSePublicaYSeRepublicaSola() throws Exception {
        jdbc.sql("update crm.marca set voz = 'Cercana y directa.' where id = ?").param(MARCA).update();
        asignar(NUMERO_A, MARCA);
        String entidad = "marca:" + MARCA;

        JsonNode m = ultima(entidad);
        assertThat(m).isNotNull();
        assertThat(m.path("retired").asBoolean()).isFalse();
        assertThat(m.path("revision").asLong()).isEqualTo(1);
        assertThat(m.path("content").path("type").asString()).isEqualTo("MARCA");
        assertThat(m.path("content").path("facts").path("voz").asString()).isEqualTo("Cercana y directa.");
        assertThat(m.path("content").path("facts").path("marca_id").asString()).isEqualTo(MARCA.toString());
        assertThat(m.path("content").path("facts").path("cuentas").valueStream().map(JsonNode::asString).toList())
                .containsExactly(NUMERO_A.toString());

        // Sin cambios, consultar otra vez no anota revisión nueva.
        ultima(entidad);
        assertThat(revisiones(entidad)).isEqualTo(1);

        // Asignar otro número sube la revisión y lo incluye.
        asignar(NUMERO_B, MARCA);
        m = ultima(entidad);
        assertThat(m.path("revision").asLong()).isEqualTo(2);
        assertThat(m.path("content").path("facts").path("cuentas")).hasSize(2);

        // Cambiar la voz también.
        jdbc.sql("update crm.marca set voz = 'Formal.' where id = ?").param(MARCA).update();
        assertThat(ultima(entidad).path("revision").asLong()).isEqualTo(3);

        // Quitar la voz la publica como nula.
        jdbc.sql("update crm.marca set voz = null where id = ?").param(MARCA).update();
        assertThat(ultima(entidad).path("content").path("facts").path("voz").isNull()).isTrue();
    }

    @Test
    @DisplayName("archivar la marca la retira del feed; restaurarla la vuelve a publicar")
    void archivarLaRetira() throws Exception {
        String entidad = "marca:" + MARCA;
        assertThat(ultima(entidad).path("retired").asBoolean()).isFalse();

        jdbc.sql("update crm.marca set archivada_en = current_timestamp where id = ?").param(MARCA).update();
        JsonNode retirada = ultima(entidad);
        assertThat(retirada.path("retired").asBoolean()).isTrue();
        assertThat(retirada.path("revision").asLong()).isEqualTo(2);

        jdbc.sql("update crm.marca set archivada_en = null where id = ?").param(MARCA).update();
        assertThat(ultima(entidad).path("retired").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("la pregunta de una marca lleva facts.marca_id y la general no")
    void laPreguntaDeMarcaDiceDeCual() throws Exception {
        String general = Uuid7.nuevo().toString();
        String deMarca = Uuid7.nuevo().toString();
        crear(general, """
                {"pregunta":"¿Dónde quedan?","palabras":["dónde"],"respuesta":"Estamos en el centro."}""");
        crear(deMarca, """
                {"pregunta":"¿Tiene costo?","palabras":["costo"],"respuesta":"Es gratuito.","marcaId":"%s"}""".formatted(MARCA));

        JsonNode g = ultima("faq:" + general);
        JsonNode d = ultima("faq:" + deMarca);
        assertThat(g.path("content").path("facts").has("marca_id")).isFalse();
        assertThat(d.path("content").path("facts").path("marca_id").asString()).isEqualTo(MARCA.toString());

        // Retirar la pregunta de marca la retira del feed.
        mvc.perform(delete("/api/admin/conocimiento/faq/" + deMarca)).andExpect(status().isNoContent());
        assertThat(ultima("faq:" + deMarca).path("retired").asBoolean()).isTrue();
        assertThat(revisiones("faq:" + general)).isEqualTo(1);
    }

    private void crear(String clave, String cuerpo) throws Exception {
        mvc.perform(post("/api/admin/conocimiento/faq").header("Idempotency-Key", clave)
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo)).andExpect(status().isCreated());
    }
}
