package com.renaser.crm.renaser_crm.grupos.aplicacion;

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
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Spec 044, G1, C-03: el calendario de publicaciones de grupo y las administradoras, de punta a punta en H2: crear, listar por rango y grupo,
 * editar con revisión, idempotencia, lo ya entregado no se edita, cancelar, y teléfono normalizado y único por grupo.
 */
class GestionPublicacionesIT extends PruebaDeIntegracion {

    private static final String AQP = "https://chat.whatsapp.com/EIYQTth5LraCatOrZhSaEX";
    private static final UUID MARCA_OTRA = UUID.fromString("0192a000-0000-7000-8000-000000000002");
    private static final Instant LUNES = Instant.parse("2026-12-07T14:00:00Z");

    @Autowired ObjectMapper json;

    private JsonNode leer(ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }

    private UUID campana() {
        UUID evento = crearEvento("calendario-" + UUID.randomUUID(), 60, 10).getId();
        UUID id = Uuid7.nuevo();
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("""
                insert into crm.campana (id, evento_id, nombre, codigo, estado, ruta_activa, creado_por, creado_en, actualizado_en)
                values (?, ?, 'Campaña', ?, 'ACTIVA', false, 'prueba', ?, ?)""")
                .params(id, evento, "c" + id.toString().substring(24, 31), ahora, ahora).update();
        return id;
    }

    private UUID grupo(boolean activo) {
        UUID id = Uuid7.nuevo();
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("""
                insert into crm.grupo_whatsapp (id, nombre, enlace, ciudades, ciudades_texto, fuera_del_peru, activo, revision,
                creado_por, creado_en, actualizado_en) values (?, 'Arequipa', ?, ?, ?, false, ?, 1, 'prueba', ?, ?)""")
                .params(id, AQP + id, new String[]{"c" + id}, new String[]{"Ciudad"}, activo, ahora, ahora).update();
        return id;
    }

    private void administradora(UUID grupo) throws Exception {
        mvc.perform(put("/api/admin/grupos-whatsapp/" + grupo + "/administradores").contentType(MediaType.APPLICATION_JSON)
                .content("{\"administradora\":{\"nombre\":\"Ana\",\"telefono\":\"987 654 321\"}}")).andExpect(status().isOk());
    }

    private UUID pieza(UUID marca, String tipo) {
        UUID id = Uuid7.nuevo();
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("""
                insert into crm.material (id, marca_id, tipo, nombre, palabras, archivo_clave, archivo_nombre, archivo_mime, activo, creada_en,
                actualizada_en) values (?, ?, ?, 'Pieza', ?, ?, 'p.bin', ?, true, ?, ?)""")
                .params(id, marca, tipo, new String[0], "marcas/" + marca + "/material/" + id, tipo.equals("AUDIO") ? "audio/ogg" : "image/png",
                        ahora, ahora).update();
        return id;
    }

    private String local(Instant hora) {
        return java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm").format(hora.atZone(zona));
    }

    private String cuerpo(UUID grupo, Instant hora, String tipo, String redacciones, UUID material) {
        return "{\"grupoId\":\"" + grupo + "\",\"fechaHora\":\"" + local(hora) + "\",\"tipo\":\"" + tipo + "\",\"redacciones\":["
                + redacciones + "],\"materialId\":" + (material == null ? "null" : "\"" + material + "\"") + "}";
    }

    private ResultActions crear(UUID campana, String clave, String cuerpo) throws Exception {
        return mvc.perform(post("/api/admin/campanas/" + campana + "/publicaciones-grupo").header("Idempotency-Key", clave)
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    private JsonNode texto(UUID campana, UUID grupo, Instant hora) throws Exception {
        return leer(crear(campana, Uuid7.nuevo().toString(), cuerpo(grupo, hora, "TEXTO", "\"Hola grupo\"", null))
                .andExpect(status().isCreated()));
    }

    @Test
    @DisplayName("crea 3 publicaciones, las lista por rango y por grupo en orden y con su estado")
    void crearYListar() throws Exception {
        UUID campana = campana();
        UUID grupo = grupo(true);
        UUID otro = grupo(true);
        administradora(grupo);
        texto(campana, grupo, LUNES.plusSeconds(7200));
        texto(campana, grupo, LUNES);
        texto(campana, otro, LUNES.plusSeconds(86400));

        JsonNode calendario = leer(mvc.perform(get("/api/admin/campanas/" + campana + "/publicaciones-grupo")).andExpect(status().isOk()));
        assertThat(calendario.path("publicadorActivo").asBoolean()).isFalse();
        JsonNode todas = calendario.path("publicaciones");
        assertThat(todas).hasSize(3);
        assertThat(todas.get(0).path("fechaHora").asString()).isEqualTo(local(LUNES));
        assertThat(todas.get(0).path("grupoNombre").asString()).isEqualTo("Arequipa");
        assertThat(todas.get(0).path("estado").asString()).isEqualTo("PROGRAMADA");
        assertThat(todas.get(2).path("estado").asString()).as("el grupo sin administradora").isEqualTo("SIN_ADMIN");

        JsonNode delGrupo = leer(mvc.perform(get("/api/admin/campanas/" + campana + "/publicaciones-grupo").param("grupoId", grupo.toString()))
                .andExpect(status().isOk())).path("publicaciones");
        assertThat(delGrupo).hasSize(2);
        JsonNode delDia = leer(mvc.perform(get("/api/admin/campanas/" + campana + "/publicaciones-grupo")
                .param("desde", LUNES.toString()).param("hasta", LUNES.plusSeconds(3600).toString())).andExpect(status().isOk()))
                .path("publicaciones");
        assertThat(delDia).hasSize(1);
        // La consola pide la semana con días «YYYY-MM-DD» (el último inclusive), en la zona del CRM.
        String diaLocal = LUNES.atZone(zona).toLocalDate().toString();
        JsonNode porDia = leer(mvc.perform(get("/api/admin/campanas/" + campana + "/publicaciones-grupo")
                .param("desde", diaLocal).param("hasta", diaLocal)).andExpect(status().isOk())).path("publicaciones");
        assertThat(porDia).as("un día suelto trae lo de ese día").isNotEmpty();
    }

    @Test
    @DisplayName("repetir con la misma clave y el mismo cuerpo no duplica; con otro cuerpo es 409 clave_reutilizada")
    void idempotencia() throws Exception {
        UUID campana = campana();
        UUID grupo = grupo(true);
        String clave = Uuid7.nuevo().toString();
        String cuerpo = cuerpo(grupo, LUNES, "TEXTO", "\"Hola\"", null);
        crear(campana, clave, cuerpo).andExpect(status().isCreated());
        crear(campana, clave, cuerpo).andExpect(status().isCreated());
        assertThat(jdbc.sql("select count(*) from crm.publicacion_grupo").query(Long.class).single()).isEqualTo(1);
        crear(campana, clave, cuerpo(grupo, LUNES, "TEXTO", "\"Otro texto\"", null)).andExpect(status().isConflict());
        crear(campana, "no-es-uuid", cuerpo).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("editar exige la revisión vista: con la vieja, 409 revision_obsoleta con lo vigente; con la nueva, sube la revisión")
    void editarConRevision() throws Exception {
        UUID campana = campana();
        UUID grupo = grupo(true);
        JsonNode p = texto(campana, grupo, LUNES);
        String id = p.path("id").asString();
        String cambio = "{\"grupoId\":\"" + grupo + "\",\"fechaHora\":\"" + local(LUNES.plusSeconds(1800)) + "\",\"tipo\":\"TEXTO\","
                + "\"redacciones\":[\"Hola de nuevo\"],\"materialId\":null,\"expectedRevision\":%d}";
        JsonNode editada = leer(mvc.perform(put("/api/admin/publicaciones-grupo/" + id).contentType(MediaType.APPLICATION_JSON)
                .content(cambio.formatted(1))).andExpect(status().isOk()));
        assertThat(editada.path("revision").asLong()).isEqualTo(2);
        assertThat(editada.path("redacciones").get(0).asString()).isEqualTo("Hola de nuevo");

        ResultActions obsoleta = mvc.perform(put("/api/admin/publicaciones-grupo/" + id).contentType(MediaType.APPLICATION_JSON)
                .content(cambio.formatted(1).replace("Hola de nuevo", "Pisando")));
        obsoleta.andExpect(status().isConflict());
        JsonNode error = leer(obsoleta);
        assertThat(error.path("code").asString()).isEqualTo("revision_obsoleta");
        assertThat(error.path("actual").path("revision").asLong()).isEqualTo(2);
    }

    @Test
    @DisplayName("una publicación ya entregada no se edita ni se cancela: 409 publicacion_ya_entregada")
    void loEntregadoNoSeToca() throws Exception {
        UUID campana = campana();
        UUID grupo = grupo(true);
        administradora(grupo);
        String id = texto(campana, grupo, LUNES).path("id").asString();
        jdbc.sql("update crm.publicacion_grupo set estado = 'ENTREGADA' where id = ?").param(UUID.fromString(id)).update();
        mvc.perform(put("/api/admin/publicaciones-grupo/" + id).contentType(MediaType.APPLICATION_JSON)
                .content(cuerpo(grupo, LUNES, "TEXTO", "\"Nuevo\"", null).replace("}", ",\"expectedRevision\":1}")))
                .andExpect(status().isConflict());
        JsonNode error = leer(mvc.perform(delete("/api/admin/publicaciones-grupo/" + id)).andExpect(status().isConflict()));
        assertThat(error.path("code").asString()).isEqualTo("publicacion_ya_entregada");
    }

    @Test
    @DisplayName("cancelar deja la fila CANCELADA, repetirlo no cambia nada y queda en la auditoría")
    void cancelar() throws Exception {
        UUID campana = campana();
        String id = texto(campana, grupo(true), LUNES).path("id").asString();
        assertThat(leer(mvc.perform(delete("/api/admin/publicaciones-grupo/" + id)).andExpect(status().isOk())).path("estado").asString())
                .isEqualTo("CANCELADA");
        long revision = leer(mvc.perform(delete("/api/admin/publicaciones-grupo/" + id)).andExpect(status().isOk())).path("revision").asLong();
        assertThat(revision).isEqualTo(2);
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'PUBLICACION_GRUPO_CANCELADA' and entidad_id = ?")
                .param(UUID.fromString(id)).query(Long.class).single()).isEqualTo(1);
    }

    @Test
    @DisplayName("rechaza, por campo y en llano, un grupo apagado, una imagen sin pieza, 4 redacciones y una pieza de otra marca")
    void validaciones() throws Exception {
        UUID campana = campana();
        UUID grupo = grupo(true);
        JsonNode apagado = leer(crear(campana, Uuid7.nuevo().toString(), cuerpo(grupo(false), LUNES, "TEXTO", "\"x\"", null))
                .andExpect(status().isUnprocessableContent()));
        assertThat(apagado.path("campos").has("grupoId")).isTrue();
        assertThat(leer(crear(campana, Uuid7.nuevo().toString(), cuerpo(grupo, LUNES, "IMAGEN", "\"x\"", null))
                .andExpect(status().isUnprocessableContent())).path("campos").has("materialId")).isTrue();
        assertThat(leer(crear(campana, Uuid7.nuevo().toString(), cuerpo(grupo, LUNES, "TEXTO", "\"a\",\"b\",\"c\",\"d\"", null))
                .andExpect(status().isUnprocessableContent())).path("campos").has("redacciones")).isTrue();
        UUID deOtraMarca = pieza(MARCA_OTRA, "IMAGEN");
        assertThat(leer(crear(campana, Uuid7.nuevo().toString(), cuerpo(grupo, LUNES, "IMAGEN", "\"x\"", deOtraMarca))
                .andExpect(status().isUnprocessableContent())).path("campos").has("materialId")).isTrue();
        UUID audioParaImagen = pieza(UUID.fromString("0192a000-0000-7000-8000-000000000001"), "AUDIO");
        crear(campana, Uuid7.nuevo().toString(), cuerpo(grupo, LUNES, "IMAGEN", "\"x\"", audioParaImagen))
                .andExpect(status().isUnprocessableContent());
        assertThat(jdbc.sql("select count(*) from crm.publicacion_grupo").query(Long.class).single()).isZero();
    }

    @Test
    @DisplayName("un audio de la biblioteca de la marca vale; la publicación nace con su pieza")
    void audioDeLaMarca() throws Exception {
        UUID campana = campana();
        UUID grupo = grupo(true);
        UUID audio = pieza(UUID.fromString("0192a000-0000-7000-8000-000000000001"), "AUDIO");
        JsonNode p = leer(crear(campana, Uuid7.nuevo().toString(), cuerpo(grupo, LUNES, "AUDIO", "\"Nota para ti\"", audio))
                .andExpect(status().isCreated()));
        assertThat(p.path("materialId").asString()).isEqualTo(audio.toString());
    }

    @Test
    @DisplayName("duplicar crea otra programada a otra hora y no toca la original")
    void duplicar() throws Exception {
        UUID campana = campana();
        UUID grupo = grupo(true);
        String id = texto(campana, grupo, LUNES).path("id").asString();
        JsonNode copia = leer(mvc.perform(post("/api/admin/publicaciones-grupo/" + id + "/duplicar").header("Idempotency-Key", Uuid7.nuevo().toString())
                .contentType(MediaType.APPLICATION_JSON).content("{\"fechaHora\":\"" + local(LUNES.plusSeconds(86400)) + "\"}"))
                .andExpect(status().isCreated()));
        assertThat(copia.path("id").asString()).isNotEqualTo(id);
        assertThat(copia.path("redacciones").get(0).asString()).isEqualTo("Hola grupo");
        assertThat(jdbc.sql("select count(*) from crm.publicacion_grupo").query(Long.class).single()).isEqualTo(2);
    }

    @Test
    @DisplayName("el teléfono de la administradora se normaliza a E.164 y es único en el grupo; al cargarla, lo que esperaba vuelve a PROGRAMADA")
    void administradoras() throws Exception {
        UUID campana = campana();
        UUID grupo = grupo(true);
        String id = texto(campana, grupo, LUNES).path("id").asString();
        assertThat(jdbc.sql("select estado from crm.publicacion_grupo where id = ?").param(UUID.fromString(id)).query(String.class).single())
                .isEqualTo("SIN_ADMIN");

        JsonNode fijadas = leer(mvc.perform(put("/api/admin/grupos-whatsapp/" + grupo + "/administradores").contentType(MediaType.APPLICATION_JSON)
                .content("{\"administradora\":{\"nombre\":\" Ana  Pérez \",\"telefono\":\"987 654 321\"},\"segundoAdministrador\":{\"nombre\":\"Luis\",\"telefono\":\"+51 912 345 678\"}}"))
                .andExpect(status().isOk()));
        assertThat(fijadas.path("administradora").path("telefonoEnmascarado").asString()).isEqualTo("+51•••••4321");
        assertThat(fijadas.path("administradora").has("telefono")).as("al leer no viaja el número completo").isFalse();
        assertThat(fijadas.path("administradora").path("nombre").asString()).isEqualTo("Ana Pérez");
        assertThat(jdbc.sql("select telefono from crm.grupo_whatsapp_admin where grupo_id = ? and puesto = 1").param(grupo).query(String.class)
                .single()).isEqualTo("+51987654321");
        assertThat(jdbc.sql("select estado from crm.publicacion_grupo where id = ?").param(UUID.fromString(id)).query(String.class).single())
                .isEqualTo("PROGRAMADA");

        JsonNode repetido = leer(mvc.perform(put("/api/admin/grupos-whatsapp/" + grupo + "/administradores").contentType(MediaType.APPLICATION_JSON)
                .content("{\"administradora\":{\"nombre\":\"Ana\",\"telefono\":\"987654321\"},\"segundoAdministrador\":{\"nombre\":\"Luis\",\"telefono\":\"+51987654321\"}}"))
                .andExpect(status().isUnprocessableContent()));
        assertThat(repetido.path("campos").has("telefono2")).isTrue();
        mvc.perform(put("/api/admin/grupos-whatsapp/" + grupo + "/administradores").contentType(MediaType.APPLICATION_JSON)
                .content("{\"administradora\":{\"nombre\":\"Ana\",\"telefono\":\"abc\"}}")).andExpect(status().isUnprocessableContent());
        mvc.perform(get("/api/admin/grupos-whatsapp/" + UUID.randomUUID() + "/administradores")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("el publicador nace apagado; al encenderlo avisa qué grupos no tienen administradora")
    void interruptor() throws Exception {
        UUID campana = campana();
        UUID sinAdmin = grupo(true);
        texto(campana, sinAdmin, LUNES);
        assertThat(jdbc.sql("select publicador_asistido from crm.campana where id = ?").param(campana).query(Boolean.class).single()).isFalse();
        JsonNode estado = leer(mvc.perform(put("/api/admin/campanas/" + campana + "/publicador").contentType(MediaType.APPLICATION_JSON)
                .content("{\"activo\":true}")).andExpect(status().isOk()));
        assertThat(estado.path("activo").asBoolean()).isTrue();
        assertThat(List.of(estado.path("gruposSinAdministradora").get(0).asString())).containsExactly(sinAdmin.toString());
        mvc.perform(put("/api/admin/campanas/" + UUID.randomUUID() + "/publicador").contentType(MediaType.APPLICATION_JSON)
                .content("{\"activo\":true}")).andExpect(status().isNotFound());
    }
}
