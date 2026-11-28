package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.experimentos.aplicacion.MedirExperimentos;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** Spec 043, C-02 y C-03 (FR-12 a FR-15): el envío del bot guarda la etapa de ese momento; a las 48 h se mide quién avanzó; el panel lo muestra. */
class ExperimentosIT extends BaseConversacionUS4 {

    static final UUID MARCA = UUID.fromString("0192a000-0000-7000-8000-000000000001");
    static final String RUTA = BASE + "/experimentos/envios";

    @Autowired MedirExperimentos medir;

    @BeforeEach
    void marcaDeLaCuenta() {
        jdbc.sql("delete from crm.cuenta_marca where cuenta_id = ?").param(CUENTA).update();
        jdbc.sql("insert into crm.cuenta_marca (cuenta_id, marca_id, asignada_en) values (?, ?, current_timestamp)").params(CUENTA, MARCA).update();
    }

    ObjectNode envio(String clave, String telefono, int variante) {
        ObjectNode n = json.createObjectNode();
        n.put("account_id", CUENTA.toString());
        n.put("telefono", telefono);
        n.put("variante", variante);
        n.put("enviado_en", Instant.now().toString());
        n.put("experimento", clave).put("flujo", "seguimiento").put("paso", "1");
        n.putArray("textos").add("Hola, ¿sigues interesado?").add("¿Te guardo tu cupo?");
        return n;
    }

    JsonNode enviar(ObjectNode cuerpo, int estado) throws Exception {
        return json.readTree(mvc.perform(post(RUTA).header("Authorization", "Bearer " + TOKEN).header("Idempotency-Key", Uuid7.nuevo().toString())
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo.toString())).andExpect(status().is(estado)).andReturn().getResponse()
                .getContentAsString());
    }

    void asistente(String telefono, String estado) {
        UUID evento = crearEvento("ab-" + telefono.substring(telefono.length() - 4) + estado.toLowerCase(), 60, 10).getId();
        jdbc.sql("insert into crm.asistente (id, evento_id, nombre, telefono_normalizado, estado, creado_en, actualizado_en) values (?, ?, 'N', ?, ?, ?, ?)")
                .params(UUID.randomUUID(), evento, telefono, estado, Timestamp.from(Instant.now()), Timestamp.from(Instant.now())).update();
    }

    void atrasar() {
        jdbc.sql("update crm.experimento_envio set enviado_en = ?").param(Timestamp.from(Instant.now().minus(49, ChronoUnit.HOURS))).update();
    }

    @Test
    @DisplayName("el envío guarda la etapa de ese momento y repetirlo no duplica (YA_REGISTRADO)")
    void registraUnaVez() throws Exception {
        assertThat(enviar(envio("exp-1", "+51900000001", 0), 200).path("estado").asString()).isEqualTo("APLICADO");
        assertThat(enviar(envio("exp-1", "+51900000001", 0), 200).path("estado").asString()).isEqualTo("YA_REGISTRADO");
        assertThat(jdbc.sql("select count(*) from crm.experimento_envio").query(Long.class).single()).isEqualTo(1L);
        assertThat(jdbc.sql("select etapa_al_enviar from crm.experimento_envio").query(String.class).single()).isEqualTo("NUEVO");
        assertThat(jdbc.sql("select count(*) from crm.experimento").query(Long.class).single()).isEqualTo(1L);
    }

    @Test
    @DisplayName("una variante distinta de 0 y 1 es 422, y sin credencial es 401")
    void rechazos() throws Exception {
        enviar(envio("exp-2", "+51900000001", 2), 422);
        mvc.perform(post(RUTA).header("Idempotency-Key", Uuid7.nuevo().toString()).contentType(MediaType.APPLICATION_JSON)
                .content(envio("exp-2", "+51900000001", 0).toString())).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("a las 48 h se guarda la etapa de entonces y si avanzó; repetir la medición no cambia nada")
    void mide() throws Exception {
        enviar(envio("exp-3", "+51900000001", 0), 200);   // se inscribe después: avanza
        enviar(envio("exp-3", "+51900000002", 1), 200);   // no hace nada: no avanza
        assertThat(medir.medirVencidos()).isZero();        // todavía no pasaron 48 h
        asistente("+51900000001", "REGISTRADO");
        atrasar();
        assertThat(medir.medirVencidos()).isEqualTo(2);
        assertThat(medir.medirVencidos()).isZero();
        var filas = jdbc.sql("select telefono_normalizado, etapa_a_48h, avanzo from crm.experimento_envio order by telefono_normalizado")
                .query((rs, n) -> rs.getString(1) + "|" + rs.getString(2) + "|" + rs.getBoolean(3)).list();
        assertThat(filas).containsExactly("+51900000001|INSCRITO|true", "+51900000002|NUEVO|false");
    }

    @Test
    @DisplayName("una persona en dos experimentos cuenta en cada uno; cambiar el texto (otra clave) crea otro experimento")
    void dosExperimentos() throws Exception {
        enviar(envio("exp-4", "+51900000001", 0), 200);
        enviar(envio("exp-4-texto-nuevo", "+51900000001", 0), 200);
        assertThat(jdbc.sql("select count(*) from crm.experimento").query(Long.class).single()).isEqualTo(2L);
        assertThat(jdbc.sql("select count(*) from crm.experimento_envio").query(Long.class).single()).isEqualTo(2L);
    }

    @Test
    @DisplayName("el panel muestra envíos, medidos, avanzaron y tasa por variante; con 99 dice «faltan 1» y con 100 y diferencia clara declara la ganadora")
    void panel() throws Exception {
        // 100 en A (20 avanzan) y 99 en B (45 avanzan): falta 1
        for (int i = 0; i < 100; i++) sembrar("exp-5", i, 0, i < 20);
        for (int i = 100; i < 199; i++) sembrar("exp-5", i, 1, i < 145);
        atrasar();
        medir.medirVencidos();
        JsonNode lista = json.readTree(mvc.perform(get("/api/admin/experimentos").param("marcaId", MARCA.toString())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        JsonNode e = lista.path("items").get(0);
        assertThat(e.path("veredicto").path("estado").asString()).isEqualTo("EN_CURSO");
        assertThat(e.path("veredicto").path("faltan").asInt()).isEqualTo(1);
        assertThat(e.path("variantes").get(0).path("envios").asInt()).isEqualTo(100);
        assertThat(e.path("variantes").get(0).path("avanzaron").asInt()).isEqualTo(20);
        assertThat(e.path("variantes").get(0).path("tasa").asDouble()).isEqualTo(0.2);
        assertThat(e.path("variantes").get(1).path("medidos").asInt()).isEqualTo(99);
        assertThat(e.path("veredicto").path("ganadora").isNull() || e.path("veredicto").path("ganadora").isMissingNode()).isTrue();
        // llega el envío 100 de B y avanza: ya hay 100 y 100 y 20 % contra 46 %
        sembrar("exp-5", 199, 1, true);
        atrasar();
        medir.medirVencidos();
        JsonNode despues = json.readTree(mvc.perform(get("/api/admin/experimentos").param("marcaId", MARCA.toString())).andReturn().getResponse()
                .getContentAsString()).path("items").get(0);
        assertThat(despues.path("veredicto").path("estado").asString()).isEqualTo("GANADORA");
        assertThat(despues.path("veredicto").path("ganadora").asString()).isEqualTo("B");
    }

    @Test
    @DisplayName("la pantalla /experimentos no manda marca: sin marcaId lista los de todas las marcas")
    void sinMarcaListaTodos() throws Exception {
        sembrar("exp-7", 0, 0, false);
        sembrar("exp-7", 1, 1, false);
        JsonNode lista = json.readTree(mvc.perform(get("/api/admin/experimentos")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(lista.path("total").asInt()).isEqualTo(1);
        assertThat(lista.path("items").get(0).path("marcaId").asString()).isEqualTo(MARCA.toString());
    }

    @Test
    @DisplayName("sin experimentos el panel está vacío (todo apagado = como antes)")
    void vacio() throws Exception {
        JsonNode lista = json.readTree(mvc.perform(get("/api/admin/experimentos").param("marcaId", MARCA.toString())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(lista.path("total").asInt()).isZero();
    }

    /** Un envío con su asistente ya inscrito si debe avanzar; se escribe directo para no pagar 200 llamadas HTTP. */
    private void sembrar(String clave, int i, int variante, boolean avanza) throws Exception {
        String tel = "+5190%07d".formatted(i);
        if (i == 0) enviar(envio(clave, tel, variante), 200);
        else {
            UUID id = jdbc.sql("select id from crm.experimento where clave = ?").param(clave).query(UUID.class).optional().orElse(null);
            if (id == null) { enviar(envio(clave, tel, variante), 200); }
            else jdbc.sql("insert into crm.experimento_envio (id, experimento_id, telefono_normalizado, variante, enviado_en, etapa_al_enviar) values (?, ?, ?, ?, ?, 'NUEVO')")
                    .params(Uuid7.nuevo(), id, tel, variante, Timestamp.from(Instant.now())).update();
        }
        if (avanza) asistenteRapido(tel);
    }

    private UUID eventoRapido;

    private void asistenteRapido(String tel) {
        if (eventoRapido == null) eventoRapido = crearEvento("ab-rapido", 60, 10).getId();
        jdbc.sql("insert into crm.asistente (id, evento_id, nombre, telefono_normalizado, estado, creado_en, actualizado_en) values (?, ?, 'N', ?, 'REGISTRADO', ?, ?)")
                .params(UUID.randomUUID(), eventoRapido, tel, Timestamp.from(Instant.now()), Timestamp.from(Instant.now())).update();
    }
}
