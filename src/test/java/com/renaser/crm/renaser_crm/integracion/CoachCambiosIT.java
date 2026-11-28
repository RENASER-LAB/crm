package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.agente.aplicacion.GestionAgente;
import com.renaser.crm.renaser_crm.agente.aplicacion.GestionDocumentos;
import com.renaser.crm.renaser_crm.agente.dominio.DocumentoDelCerebro.Tipo;
import com.renaser.crm.renaser_crm.shared.Sha256;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/**
 * Spec 043, C-06 y C-08 (FR-21, FR-25, FR-26, FR-37): aprobar aplica y crea una versión nueva; revertir restaura la previa como otra versión nueva y
 * el bot (el feed) vuelve a recibir lo de antes; repetir no hace nada; la versión base vencida da 409 sin efecto; la auditoría no lleva el texto.
 */
class CoachCambiosIT extends BaseConversacionUS4 {

    static final UUID MARCA = UUID.fromString("0192a000-0000-7000-8000-000000000001");
    @Autowired GestionAgente agente;
    @Autowired GestionDocumentos documentos;
    UUID informe;

    @BeforeEach
    void informeBase() {
        jdbc.sql("delete from crm.conversacion_publicacion").update();
        jdbc.sql("delete from crm.cuenta_marca where cuenta_id = ?").param(CUENTA).update();
        jdbc.sql("insert into crm.cuenta_marca (cuenta_id, marca_id, asignada_en) values (?, ?, current_timestamp)").params(CUENTA, MARCA).update();
        informe = UUID.randomUUID();
        Timestamp t = Timestamp.from(Instant.now());
        jdbc.sql("insert into crm.coach_informe (id, marca_id, desde, hasta, estado, contexto, huella, creado_en, actualizado_en)"
                + " values (?, ?, '2026-11-16', '2026-11-22', 'LISTO', '{}', ?, ?, ?)").params(informe, MARCA, Sha256.sha256("x" + informe), t, t).update();
    }

    int orden = 0;

    UUID cambio(String tipo, String objetivo, String antes, String despues, Integer base, String validacion) {
        UUID id = UUID.randomUUID();
        jdbc.sql("insert into crm.coach_cambio (id, informe_id, orden, tipo, objetivo, titulo, antes, despues, dato_cifra, dato_valor, resultado_esperado,"
                + " validacion, regla, estado, version_base) values (?, ?, ?, ?, ?, 'Título', ?, ?, 'leads', 5, 'Mejor', ?, 'OK', 'PENDIENTE', ?)")
                .params(id, informe, ++orden, tipo, objetivo, antes, despues, validacion, base).update();
        return id;
    }

    JsonNode accion(UUID cambio, String accion, int estado) throws Exception {
        return json.readTree(mvc.perform(post("/api/admin/coach/cambios/" + cambio + "/" + accion).header("X-Usuario", "Ana Paredes"))
                .andExpect(status().is(estado)).andReturn().getResponse().getContentAsString());
    }

    JsonNode feedAgente() throws Exception {
        JsonNode pagina = json.readTree(mvc.perform(get(BASE + "/publicaciones").header("Authorization", "Bearer " + TOKEN)
                .param("account_id", CUENTA.toString()).param("limit", "100")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        JsonNode ultimo = null;
        for (JsonNode item : pagina.path("items")) if (item.path("external_entity").asString().equals("marca:" + MARCA)) ultimo = item;
        return ultimo.path("content").path("facts").path("agente");
    }

    long versiones() {
        return jdbc.sql("select count(*) from crm.marca_agente_version where marca_id = ?").param(MARCA).query(Long.class).single();
    }

    @Test
    @DisplayName("instrucciones: aprobar crea la versión 2 con el nombre de quien aprueba; revertir crea la 3 copia de la 1 y el bot recibe lo de antes (R27); revertir otra vez no hace nada")
    void instruccionesYRevertir() throws Exception {
        agente.guardar(MARCA, null, "Eres amable.", Map.of(), "PRUEBA");
        JsonNode antes = feedAgente();
        UUID c = cambio("INSTRUCCIONES_DEL_AGENTE", null, "Eres amable.", "Eres amable y breve.", 1, "AUTOMATICO");

        JsonNode aplicado = accion(c, "aprobar", 200);
        assertThat(aplicado.path("estado").asString()).isEqualTo("APLICADO");
        assertThat(aplicado.path("aprobadoPor").asString()).isEqualTo("Ana Paredes");
        assertThat(aplicado.path("versionCreada").asInt()).isEqualTo(2);
        assertThat(feedAgente().path("instrucciones").asString()).isEqualTo("Eres amable y breve.");
        assertThat(accion(c, "aprobar", 200).path("versionCreada").asInt()).isEqualTo(2);   // repetir el clic no aplica dos veces
        assertThat(versiones()).isEqualTo(2);

        JsonNode revertido = accion(c, "revertir", 200);
        assertThat(revertido.path("estado").asString()).isEqualTo("REVERTIDO");
        assertThat(versiones()).isEqualTo(3);
        assertThat(jdbc.sql("select restaurada_de from crm.marca_agente_version where marca_id = ? and version = 3").param(MARCA).query(Integer.class).single()).isEqualTo(1);
        JsonNode despues = feedAgente();
        assertThat(despues.path("version").asInt()).isEqualTo(3);
        // R27 literal: el bot recibe exactamente las instrucciones de antes (misma huella)
        assertThat(despues.path("instrucciones").asString()).isEqualTo(antes.path("instrucciones").asString());
        assertThat(Sha256.sha256(despues.path("instrucciones").asString())).isEqualTo(Sha256.sha256(antes.path("instrucciones").asString()));
        assertThat(despues.path("textos")).isEqualTo(antes.path("textos"));

        accion(c, "revertir", 200);
        assertThat(versiones()).isEqualTo(3);
        // auditoría: quién y cuándo, nunca el texto
        var detalles = jdbc.sql("select actor || '|' || detalle from crm.auditoria where accion like 'COACH_CAMBIO_%'").query(String.class).list();
        assertThat(detalles).hasSize(2).allSatisfy(d -> assertThat(d).startsWith("Ana Paredes|").doesNotContain("breve"));
    }

    @Test
    @DisplayName("con la versión base vencida: 409 version_desactualizada, no se aplica nada y el cambio sigue pendiente")
    void versionBaseVencida() throws Exception {
        agente.guardar(MARCA, null, "Uno", Map.of(), "PRUEBA");
        UUID c = cambio("INSTRUCCIONES_DEL_AGENTE", null, "Uno", "Uno y más", 1, "AUTOMATICO");
        agente.guardar(MARCA, 1, "Dos", Map.of(), "OTRA PERSONA");
        JsonNode e = accion(c, "aprobar", 409);
        assertThat(e.path("code").asString()).isEqualTo("version_desactualizada");
        assertThat(versiones()).isEqualTo(2);
        assertThat(jdbc.sql("select estado from crm.coach_cambio where id = ?").param(c).query(String.class).single()).isEqualTo("PENDIENTE");
    }

    @Test
    @DisplayName("R27: si alguien editó después de aprobar, revertir da 409 version_desactualizada y no pisa la edición; el cambio sigue aplicado")
    void revertirConEdicionPosterior() throws Exception {
        agente.guardar(MARCA, null, "Eres amable.", Map.of(), "PRUEBA");
        UUID c = cambio("INSTRUCCIONES_DEL_AGENTE", null, "Eres amable.", "Eres amable y breve.", 1, "AUTOMATICO");
        accion(c, "aprobar", 200);
        agente.guardar(MARCA, 2, "Texto de otra persona", Map.of(), "OTRA PERSONA");
        assertThat(accion(c, "revertir", 409).path("code").asString()).isEqualTo("version_desactualizada");
        assertThat(versiones()).isEqualTo(3);
        assertThat(feedAgente().path("instrucciones").asString()).isEqualTo("Texto de otra persona");
        assertThat(jdbc.sql("select estado from crm.coach_cambio where id = ?").param(c).query(String.class).single()).isEqualTo("APLICADO");

        UUID doc = documentos.crear(MARCA, new GestionDocumentos.Datos(Tipo.CEREBRO, "Taller", "Texto original", List.of("taller"), null, null), "ana").id();
        UUID d = cambio("DOCUMENTO_DEL_CEREBRO", doc.toString(), "Texto original", "Texto mejorado", 1, "AUTOMATICO");
        accion(d, "aprobar", 200);
        documentos.editar(MARCA, doc, new GestionDocumentos.Datos(Tipo.CEREBRO, "Taller", "Edición de Beto", List.of("taller"), null, null), "beto");
        assertThat(accion(d, "revertir", 409).path("code").asString()).isEqualTo("version_desactualizada");
        assertThat(jdbc.sql("select texto from crm.conocimiento_doc where id = ?").param(doc).query(String.class).single()).isEqualTo("Edición de Beto");
    }

    @Test
    @DisplayName("documento: editar conserva el historial y revertir restaura el texto; crear uno nuevo y revertir lo desactiva sin borrarlo")
    void documento() throws Exception {
        UUID doc = documentos.crear(MARCA, new GestionDocumentos.Datos(Tipo.CEREBRO, "Taller", "Texto original", List.of("taller"), null, null), "ana").id();
        UUID editar = cambio("DOCUMENTO_DEL_CEREBRO", doc.toString(), "Texto original", "Texto mejorado", 1, "AUTOMATICO");
        accion(editar, "aprobar", 200);
        assertThat(jdbc.sql("select texto || '|' || revision from crm.conocimiento_doc where id = ?").param(doc).query(String.class).single()).isEqualTo("Texto mejorado|2");
        accion(editar, "revertir", 200);
        assertThat(jdbc.sql("select texto || '|' || revision from crm.conocimiento_doc where id = ?").param(doc).query(String.class).single()).isEqualTo("Texto original|3");
        accion(editar, "revertir", 200);
        assertThat(jdbc.sql("select revision from crm.conocimiento_doc where id = ?").param(doc).query(Integer.class).single()).isEqualTo(3);

        UUID crear = cambio("DOCUMENTO_DEL_CEREBRO", null, null, "Cómo responder la duda", null, "AUTOMATICO");
        JsonNode creado = accion(crear, "aprobar", 200);
        assertThat(creado.path("estado").asString()).isEqualTo("APLICADO");
        UUID nuevo = jdbc.sql("select id from crm.conocimiento_doc where texto = 'Cómo responder la duda'").query(UUID.class).single();
        assertThat(jdbc.sql("select activo from crm.conocimiento_doc where id = ?").param(nuevo).query(Boolean.class).single()).isTrue();
        accion(crear, "revertir", 200);
        assertThat(jdbc.sql("select activo from crm.conocimiento_doc where id = ?").param(nuevo).query(Boolean.class).single()).isFalse();
    }

    @Test
    @DisplayName("un documento que cambió después de generar el informe: 409 revision_obsoleta y no se aplica")
    void documentoObsoleto() throws Exception {
        UUID doc = documentos.crear(MARCA, new GestionDocumentos.Datos(Tipo.CEREBRO, "Taller", "Texto original", List.of("taller"), null, null), "ana").id();
        UUID c = cambio("DOCUMENTO_DEL_CEREBRO", doc.toString(), "Texto original", "Texto mejorado", 1, "AUTOMATICO");
        documentos.editar(MARCA, doc, new GestionDocumentos.Datos(Tipo.CEREBRO, "Taller", "Otro texto", List.of("taller"), null, null), "beto");
        assertThat(accion(c, "aprobar", 409).path("code").asString()).isEqualTo("revision_obsoleta");
    }

    @Test
    @DisplayName("un cambio BLOQUEADO no se aprueba (422) pero sí se descarta; descartar dos veces no hace nada y un cambio aplicado no se descarta")
    void bloqueadoYDescartar() throws Exception {
        agente.guardar(MARCA, null, "Uno", Map.of(), "PRUEBA");
        UUID bloqueado = cambio("TIPO_INVENTADO", null, null, "algo", null, "BLOQUEADO");
        assertThat(accion(bloqueado, "aprobar", 422).path("code").asString()).isEqualTo("cambio_bloqueado");
        assertThat(accion(bloqueado, "descartar", 200).path("estado").asString()).isEqualTo("DESCARTADO");
        accion(bloqueado, "descartar", 200);
        accion(bloqueado, "aprobar", 409);
        UUID bueno = cambio("INSTRUCCIONES_DEL_AGENTE", null, "Uno", "Uno bis", 1, "AUTOMATICO");
        accion(bueno, "aprobar", 200);
        accion(bueno, "descartar", 409);
        accion(cambio("INSTRUCCIONES_DEL_AGENTE", null, "Uno", "Uno ter", 1, "AUTOMATICO"), "revertir", 409);   // nunca se aplicó
        assertThat(versiones()).isEqualTo(2);
    }

    JsonNode factsDeLaMarca() throws Exception {
        JsonNode pagina = json.readTree(mvc.perform(get(BASE + "/publicaciones").header("Authorization", "Bearer " + TOKEN)
                .param("account_id", CUENTA.toString()).param("limit", "100")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        JsonNode ultimo = null;
        for (JsonNode item : pagina.path("items")) if (item.path("external_entity").asString().equals("marca:" + MARCA)) ultimo = item;
        return ultimo.path("content").path("facts");
    }

    @Test
    @DisplayName("facts.coach.califica se publica en marca:<id> solo cuando la marca tiene interruptores guardados; sin fila la publicación es la de antes")
    void publicaCalifica() throws Exception {
        assertThat(factsDeLaMarca().has("coach")).isFalse();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/admin/marcas/" + MARCA + "/coach")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{\"califica\":true,\"informe\":false}")).andExpect(status().isOk());
        assertThat(factsDeLaMarca().path("coach").path("califica").asBoolean()).isTrue();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/admin/marcas/" + MARCA + "/coach")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{\"califica\":false,\"informe\":false}")).andExpect(status().isOk());
        assertThat(factsDeLaMarca().path("coach").path("califica").asBoolean(true)).isFalse();
    }
}
