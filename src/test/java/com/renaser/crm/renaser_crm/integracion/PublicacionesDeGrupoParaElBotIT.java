package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;

/**
 * Spec 044, G2, C-04: lo vencido que el bot pide y el avance que informa. Solo lo programado o entregado de campañas con el interruptor
 * encendido y con administradora; la redacción elegida es estable; el estado es idempotente y respeta las transiciones.
 */
class PublicacionesDeGrupoParaElBotIT extends BaseConversacionUS4 {

    private static final Instant HORA = Instant.parse("2026-12-07T14:00:00Z");
    private static final UUID MARCA = UUID.fromString("0192a000-0000-7000-8000-000000000001");
    private static final String VENCIDAS = BASE + "/grupos/publicaciones/vencidas";

    private UUID campana(boolean publicador) {
        UUID evento = crearEvento("grupos-bot-" + UUID.randomUUID(), 60, 10).getId();
        UUID id = Uuid7.nuevo();
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("""
                insert into crm.campana (id, evento_id, nombre, codigo, estado, ruta_activa, publicador_asistido, creado_por, creado_en, actualizado_en)
                values (?, ?, 'Campaña', ?, 'ACTIVA', false, ?, 'prueba', ?, ?)""")
                .params(id, evento, "c" + id.toString().substring(24, 31), publicador, ahora, ahora).update();
        return id;
    }

    private UUID grupo(boolean conAdministradora) {
        UUID id = Uuid7.nuevo();
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("""
                insert into crm.grupo_whatsapp (id, nombre, enlace, ciudades, ciudades_texto, fuera_del_peru, activo, revision,
                creado_por, creado_en, actualizado_en) values (?, 'Arequipa', ?, ?, ?, false, true, 1, 'prueba', ?, ?)""")
                .params(id, "https://chat.whatsapp.com/" + id, new String[]{"c" + id}, new String[]{"Ciudad"}, ahora, ahora).update();
        if (conAdministradora) {
            jdbc.sql("insert into crm.grupo_whatsapp_admin (id, grupo_id, puesto, nombre, telefono) values (?, ?, 1, 'Ana', '+51987654321')")
                    .params(Uuid7.nuevo(), id).update();
            jdbc.sql("insert into crm.grupo_whatsapp_admin (id, grupo_id, puesto, nombre, telefono) values (?, ?, 2, 'Luis', '+51912345678')")
                    .params(Uuid7.nuevo(), id).update();
        }
        return id;
    }

    private UUID publicacion(UUID campana, UUID grupo, String estado, Instant hora, String tipo, UUID material, String... redacciones) {
        UUID id = Uuid7.nuevo();
        jdbc.sql("""
                insert into crm.publicacion_grupo (id, campana_id, grupo_id, programada_para, tipo, redacciones, material_id, estado,
                creada_por, revision) values (?, ?, ?, ?, ?, ?, ?, ?, 'prueba', 1)""")
                .params(id, campana, grupo, Timestamp.from(hora), tipo, redacciones, material, estado).update();
        return id;
    }

    private UUID audio() {
        UUID id = Uuid7.nuevo();
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("""
                insert into crm.material (id, marca_id, tipo, nombre, palabras, archivo_clave, archivo_nombre, archivo_mime, activo, creada_en,
                actualizada_en) values (?, ?, 'AUDIO', 'Nota', ?, ?, 'n.ogg', 'audio/ogg', true, ?, ?)""")
                .params(id, MARCA, new String[0], "marcas/" + MARCA + "/material/" + id, ahora, ahora).update();
        return id;
    }

    private JsonNode vencidas(Instant hasta) throws Exception {
        return json.readTree(mvc.perform(get(VENCIDAS).header("Authorization", "Bearer " + TOKEN_LECTURA).param("hasta", hasta.toString()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private ResultActions estado(UUID id, String estado, Instant cuando, String token) throws Exception {
        var peticion = post(BASE + "/grupos/publicaciones/" + id + "/estados").header("Idempotency-Key", Uuid7.nuevo().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"estado\":\"" + estado + "\",\"ocurrio_en\":\"" + cuando + "\",\"publicada_por\":\"Ana\"}");
        if (token != null) peticion.header("Authorization", "Bearer " + token);
        return mvc.perform(peticion);
    }

    @Test
    @DisplayName("devuelve lo programado vencido y lo entregado con su administradora, la redacción elegida, el enlace firmado y los minutos de la marca")
    void vencidasConTodo() throws Exception {
        UUID campana = campana(true);
        UUID grupo = grupo(true);
        UUID nota = audio();
        UUID texto = publicacion(campana, grupo, "PROGRAMADA", HORA, "TEXTO", null, "Uno", "Dos", "Tres");
        UUID entregada = publicacion(campana, grupo, "ENTREGADA", HORA.minusSeconds(3600), "AUDIO", nota, "Nota");
        publicacion(campana, grupo, "PROGRAMADA", HORA.plusSeconds(7200), "TEXTO", null, "Futura");
        publicacion(campana, grupo, "PUBLICADA", HORA, "TEXTO", null, "Ya");
        publicacion(campana, grupo, "CANCELADA", HORA, "TEXTO", null, "Cancelada");

        JsonNode items = vencidas(HORA.plusSeconds(60)).path("items");
        assertThat(items).hasSize(2);
        JsonNode t = null;
        JsonNode e = null;
        for (JsonNode n : items) {
            if (n.path("id").asString().equals(texto.toString())) t = n;
            if (n.path("id").asString().equals(entregada.toString())) e = n;
        }
        assertThat(t.path("texto").asString()).isIn("Uno", "Dos", "Tres");
        assertThat(t.path("administradora").path("telefono").asString()).isEqualTo("+51987654321");
        assertThat(t.path("segundo_administrador").path("nombre").asString()).isEqualTo("Luis");
        assertThat(t.path("grupo").asString()).isEqualTo("Arequipa");
        assertThat(t.path("minutos").path("recordatorio").asInt()).isEqualTo(30);
        assertThat(t.path("minutos").path("jefe").asInt()).isEqualTo(60);
        assertThat(t.path("enlace_archivo").isNull()).isTrue();
        assertThat(e.path("estado").asString()).isEqualTo("ENTREGADA");
        assertThat(e.path("enlace_archivo").asString()).startsWith("http").contains("firma=").contains("exp=");
        assertThat(e.path("mime_archivo").asString()).isEqualTo("audio/ogg");

        String primera = t.path("texto").asString();
        for (JsonNode n : vencidas(HORA.plusSeconds(120)).path("items")) {
            if (n.path("id").asString().equals(texto.toString())) {
                assertThat(n.path("texto").asString()).as("la redacción es estable entre vueltas").isEqualTo(primera);
            }
        }
    }

    @Test
    @DisplayName("con el publicador apagado no devuelve nada, y una programada sin administradora pasa a SIN_ADMIN y no se entrega")
    void apagadoYSinAdministradora() throws Exception {
        publicacion(campana(false), grupo(true), "PROGRAMADA", HORA, "TEXTO", null, "No sale");
        UUID sinAdmin = publicacion(campana(true), grupo(false), "PROGRAMADA", HORA, "TEXTO", null, "Sin administradora");
        assertThat(vencidas(HORA.plusSeconds(60)).path("items")).isEmpty();
        assertThat(jdbc.sql("select estado from crm.publicacion_grupo where id = ?").param(sinAdmin).query(String.class).single())
                .isEqualTo("SIN_ADMIN");
    }

    @Test
    @DisplayName("sin credencial es 401 y una credencial sin el scope de escritura no informa estados")
    void credencial() throws Exception {
        mvc.perform(get(VENCIDAS)).andExpect(status().isUnauthorized());
        UUID id = publicacion(campana(true), grupo(true), "PROGRAMADA", HORA, "TEXTO", null, "Hola");
        estado(id, "ENTREGADA", HORA, null).andExpect(status().isUnauthorized());
        estado(id, "ENTREGADA", HORA, TOKEN_LECTURA).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("el estado es idempotente por (id, estado) y PUBLICADA no vuelve a ENTREGADA")
    void estados() throws Exception {
        UUID id = publicacion(campana(true), grupo(true), "PROGRAMADA", HORA, "TEXTO", null, "Hola");
        assertThat(json.readTree(estado(id, "ENTREGADA", HORA, TOKEN).andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                .path("resultado").asString()).isEqualTo("APLICADO");
        assertThat(json.readTree(estado(id, "ENTREGADA", HORA.plusSeconds(5), TOKEN).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString()).path("resultado").asString()).isEqualTo("YA_REGISTRADO");
        estado(id, "RECORDADA", HORA.plusSeconds(1800), TOKEN).andExpect(status().isOk());
        estado(id, "PUBLICADA", HORA.plusSeconds(2000), TOKEN).andExpect(status().isOk());
        estado(id, "ENTREGADA", HORA.plusSeconds(2100), TOKEN).andExpect(status().isConflict());
        estado(id, "INVENTADA", HORA, TOKEN).andExpect(status().isUnprocessableContent());
        estado(Uuid7.nuevo(), "ENTREGADA", HORA, TOKEN).andExpect(status().isNotFound());
        var fila = jdbc.sql("select estado, publicada_por from crm.publicacion_grupo where id = ?").param(id)
                .query((rs, n) -> rs.getString(1) + "/" + rs.getString(2)).single();
        assertThat(fila).isEqualTo("PUBLICADA/Ana");
        assertThat(vencidas(HORA.plusSeconds(3600)).path("items")).as("una publicada ya no es del publicador").isEmpty();
    }
}
