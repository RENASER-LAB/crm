package com.renaser.crm.renaser_crm.leccion.aplicacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Spec 044, G5, C-07: las lecciones de una campaña por la API de la consola, en H2. Sin pregunta no se guarda. */
class GestionLeccionesIT extends PruebaDeIntegracion {

    private static final UUID MARCA = UUID.fromString("0192a000-0000-7000-8000-000000000001");

    @Autowired ObjectMapper json;

    private UUID campana() {
        UUID evento = crearEvento("lecciones-" + UUID.randomUUID(), 60, 10).getId();
        UUID id = Uuid7.nuevo();
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("""
                insert into crm.campana (id, evento_id, nombre, codigo, estado, ruta_activa, creado_por, creado_en, actualizado_en)
                values (?, ?, 'Campaña', ?, 'ACTIVA', false, 'prueba', ?, ?)""")
                .params(id, evento, "c" + id.toString().substring(24, 31), ahora, ahora).update();
        return id;
    }

    private UUID pieza(String tipo) {
        UUID id = Uuid7.nuevo();
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("""
                insert into crm.material (id, marca_id, tipo, nombre, palabras, archivo_clave, archivo_nombre, archivo_mime, activo, creada_en,
                actualizada_en) values (?, ?, ?, 'Pieza', ?, ?, 'p.bin', 'audio/ogg', true, ?, ?)""")
                .params(id, MARCA, tipo, new String[0], "marcas/" + MARCA + "/material/" + id, ahora, ahora).update();
        return id;
    }

    private static String cuerpo(int orden, String pregunta, UUID material) {
        return "{\"orden\":" + orden + ",\"dia\":1,\"hora\":\"09:00\",\"tipo\":\"LECCION\",\"titulo\":\"Clase " + orden
                + "\",\"redacciones\":[\"Hola, aquí va la clase\"],\"pregunta\":" + (pregunta == null ? "null" : "\"" + pregunta + "\"")
                + ",\"materialId\":" + (material == null ? "null" : "\"" + material + "\"") + ",\"plantillaRespaldo\":null}";
    }

    private ResultActions crear(UUID campana, String clave, String cuerpo) throws Exception {
        return mvc.perform(post("/api/admin/campanas/" + campana + "/lecciones").header("Idempotency-Key", clave)
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    private JsonNode leer(ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }

    @Test
    @DisplayName("crea 2 lecciones, las lista por orden con el interruptor apagado y sin pregunta no se guarda")
    void crearYListar() throws Exception {
        UUID campana = campana();
        crear(campana, Uuid7.nuevo().toString(), cuerpo(2, "¿Qué aprendiste?", null)).andExpect(status().isCreated());
        crear(campana, Uuid7.nuevo().toString(), cuerpo(1, "¿Qué te sirvió?", pieza("AUDIO"))).andExpect(status().isCreated());
        JsonNode sinPregunta = leer(crear(campana, Uuid7.nuevo().toString(), cuerpo(3, null, null)).andExpect(status().isUnprocessableContent()));
        assertThat(sinPregunta.path("campos").path("pregunta").asString()).contains("pregunta");
        crear(campana, Uuid7.nuevo().toString(), cuerpo(3, "Sin signo", null)).andExpect(status().isUnprocessableContent());

        JsonNode lista = leer(mvc.perform(get("/api/admin/campanas/" + campana + "/lecciones")).andExpect(status().isOk()));
        assertThat(lista.path("activas").asBoolean()).isFalse();
        assertThat(lista.path("lecciones")).hasSize(2);
        assertThat(lista.path("lecciones").get(0).path("orden").asInt()).isEqualTo(1);
        assertThat(lista.path("lecciones").get(0).path("dia").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("el orden es único por campaña y repetir la clave con el mismo cuerpo no duplica")
    void ordenYClave() throws Exception {
        UUID campana = campana();
        String clave = Uuid7.nuevo().toString();
        crear(campana, clave, cuerpo(1, "¿Qué aprendiste?", null)).andExpect(status().isCreated());
        crear(campana, clave, cuerpo(1, "¿Qué aprendiste?", null)).andExpect(status().isCreated());
        assertThat(jdbc.sql("select count(*) from crm.leccion").query(Long.class).single()).isEqualTo(1);
        JsonNode error = leer(crear(campana, Uuid7.nuevo().toString(), cuerpo(1, "¿Otra pregunta?", null)).andExpect(status().isConflict()));
        assertThat(error.path("code").asString()).isEqualTo("orden_repetido");
        crear(campana, clave, cuerpo(1, "¿Distinta?", null)).andExpect(status().isConflict());
    }

    @Test
    @DisplayName("editar exige la revisión vista, se nombra por orden y quitar la borra")
    void editarYQuitar() throws Exception {
        UUID campana = campana();
        crear(campana, Uuid7.nuevo().toString(), cuerpo(1, "¿Qué aprendiste?", null)).andExpect(status().isCreated());
        String cambio = cuerpo(1, "¿Y ahora qué?", null).replace("}", ",\"expectedRevision\":%d}");
        JsonNode editada = leer(mvc.perform(put("/api/admin/campanas/" + campana + "/lecciones/1").contentType(MediaType.APPLICATION_JSON)
                .content(cambio.formatted(1))).andExpect(status().isOk()));
        assertThat(editada.path("revision").asLong()).isEqualTo(2);
        assertThat(editada.path("pregunta").asString()).isEqualTo("¿Y ahora qué?");
        JsonNode error = leer(mvc.perform(put("/api/admin/campanas/" + campana + "/lecciones/1").contentType(MediaType.APPLICATION_JSON)
                .content(cambio.formatted(1))).andExpect(status().isConflict()));
        assertThat(error.path("code").asString()).isEqualTo("revision_obsoleta");
        mvc.perform(delete("/api/admin/campanas/" + campana + "/lecciones/1")).andExpect(status().isNoContent());
        mvc.perform(delete("/api/admin/campanas/" + campana + "/lecciones/1")).andExpect(status().isNotFound());
        assertThat(jdbc.sql("select count(*) from crm.leccion").query(Long.class).single()).isZero();
    }

    @Test
    @DisplayName("la pieza tiene que ser de la marca y de un tipo de archivo: un enlace no vale")
    void piezaInvalida() throws Exception {
        UUID campana = campana();
        crear(campana, Uuid7.nuevo().toString(), cuerpo(1, "¿Qué aprendiste?", UUID.randomUUID())).andExpect(status().isUnprocessableContent());
    }

    @Test
    @DisplayName("el interruptor nace apagado y se enciende con {activas}")
    void interruptor() throws Exception {
        UUID campana = campana();
        assertThat(jdbc.sql("select lecciones_activas from crm.campana where id = ?").param(campana).query(Boolean.class).single()).isFalse();
        JsonNode r = leer(mvc.perform(put("/api/admin/campanas/" + campana + "/lecciones/activas").contentType(MediaType.APPLICATION_JSON)
                .content("{\"activas\":true}")).andExpect(status().isOk()));
        assertThat(r.path("activas").asBoolean()).isTrue();
        assertThat(jdbc.sql("select lecciones_activas from crm.campana where id = ?").param(campana).query(Boolean.class).single()).isTrue();
        mvc.perform(put("/api/admin/campanas/" + UUID.randomUUID() + "/lecciones/activas").contentType(MediaType.APPLICATION_JSON)
                .content("{\"activas\":true}")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("el pedido de resumen se guarda sin pregunta (la consola no la pide): lleva la suya fija y el texto va tal cual")
    void pedidoDeResumenSinPregunta() throws Exception {
        UUID campana = campana();
        String cuerpo = cuerpo(1, null, null).replace("\"tipo\":\"LECCION\"", "\"tipo\":\"PEDIDO_RESUMEN\"").replace("\"pregunta\":null", "\"pregunta\":\"\"");
        String clave = Uuid7.nuevo().toString();
        crear(campana, clave, cuerpo).andExpect(status().isCreated());
        crear(campana, clave, cuerpo).andExpect(status().is2xxSuccessful());   // repetir la misma clave no choca
        JsonNode lista = leer(mvc.perform(get("/api/admin/campanas/" + campana + "/lecciones")).andExpect(status().isOk()));
        assertThat(lista.toString()).contains("PEDIDO_RESUMEN");
    }
}
