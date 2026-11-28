package com.renaser.crm.renaser_crm.agente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.agente.aplicacion.GestionDocumentos;
import com.renaser.crm.renaser_crm.agente.aplicacion.GestionDocumentos.Datos;
import com.renaser.crm.renaser_crm.agente.dominio.DocumentoDelCerebro;
import com.renaser.crm.renaser_crm.agente.dominio.DocumentoDelCerebro.Tipo;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Spec 043, C-04 (FR-24): cada guardado de un documento conserva su versión, y volver a una versión crea otra copia sin borrar nada. */
class DocumentosHistorialIT extends PruebaDeIntegracion {

    static final UUID MARCA = UUID.fromString("0192a000-0000-7000-8000-000000000001");
    @Autowired GestionDocumentos documentos;
    @Autowired ObjectMapper json;

    private Datos datos(String titulo, String texto) {
        return new Datos(Tipo.CEREBRO, titulo, texto, List.of("taller"), null, null);
    }

    private List<String> versiones(UUID doc) {
        return jdbc.sql("select version || ':' || texto || ':' || creada_por || ':' || coalesce(cast(restaurada_de as varchar), '-')"
                + " from crm.conocimiento_doc_version where doc_id = ? order by version").param(doc).query(String.class).list();
    }

    @Test
    @DisplayName("crear guarda la versión 1 y cada edición la siguiente, con quién la hizo")
    void cadaGuardadoConserva() {
        UUID id = documentos.crear(MARCA, datos("Taller", "Uno"), "ana").id();
        documentos.editar(MARCA, id, datos("Taller", "Dos"), "beto");
        documentos.desactivar(MARCA, id, "carla");
        assertThat(versiones(id)).containsExactly("1:Uno:ana:-", "2:Dos:beto:-", "3:Dos:carla:-");
    }

    @Test
    @DisplayName("un documento de antes de la V74 (sin historial) conserva su versión anterior en la primera edición")
    void documentoViejo() {
        UUID id = UUID.randomUUID();
        Timestamp t = Timestamp.from(Instant.parse("2026-10-01T10:00:00Z"));
        jdbc.sql("insert into crm.conocimiento_doc (id, marca_id, tipo, titulo, texto, palabras, siempre, activo, revision, creada_en, actualizada_en)"
                + " values (?, ?, 'CEREBRO', 'Viejo', 'Texto de antes', ARRAY['taller'], false, true, 3, ?, ?)").params(id, MARCA, t, t).update();
        documentos.editar(MARCA, id, datos("Viejo", "Texto nuevo"), "ana");
        assertThat(versiones(id)).containsExactly("3:Texto de antes:SISTEMA:-", "4:Texto nuevo:ana:-");
    }

    @Test
    @DisplayName("restaurar la versión n crea una revisión nueva copia de la n (restaurada_de) y no borra ninguna")
    void restaura() {
        UUID id = documentos.crear(MARCA, datos("Taller", "Uno"), "ana").id();
        documentos.editar(MARCA, id, datos("Taller", "Dos"), "beto");
        DocumentoDelCerebro r = documentos.restaurar(MARCA, id, 1, "carla");
        assertThat(r.texto()).isEqualTo("Uno");
        assertThat(r.revision()).isEqualTo(3);
        assertThat(versiones(id)).containsExactly("1:Uno:ana:-", "2:Dos:beto:-", "3:Uno:carla:1");
    }

    @Test
    @DisplayName("por la ruta: lista las versiones de la más nueva a la más vieja y restaura una; una que no existe es 404")
    void rutas() throws Exception {
        UUID id = documentos.crear(MARCA, datos("Taller", "Uno"), "ana").id();
        documentos.editar(MARCA, id, datos("Taller", "Dos"), "beto");
        String base = "/api/admin/marcas/" + MARCA + "/documentos/" + id + "/versiones";
        JsonNode lista = json.readTree(mvc.perform(get(base)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(lista.path("items").get(0).path("version").asInt()).isEqualTo(2);
        assertThat(lista.path("items").get(1).path("creadaPor").asString()).isEqualTo("ana");
        JsonNode r = json.readTree(mvc.perform(post(base + "/1/restaurar")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(r.path("texto").asString()).isEqualTo("Uno");
        assertThat(r.path("revision").asInt()).isEqualTo(3);
        mvc.perform(post(base + "/9/restaurar")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("lo que ya existía no cambia: la revisión sigue subiendo de uno en uno y una edición con revisión vencida sigue dando 409")
    void compatibilidad() {
        UUID id = documentos.crear(MARCA, datos("Taller", "Uno"), "ana").id();
        assertThat(documentos.editar(MARCA, id, datos("Taller", "Dos"), "ana").revision()).isEqualTo(2);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> documentos.editar(MARCA, id, datos("Taller", "Tres"), 1, "ana"))
                .hasMessageContaining("Otra persona");
    }
}
