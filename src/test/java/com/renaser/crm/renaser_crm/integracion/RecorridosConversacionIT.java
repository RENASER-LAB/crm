package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.recorridos.LimpiaRecorridos;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * T031 (spec 012): el sobre {@code recorrido.cambio} del bot se proyecta en {@code crm.recorrido_persona}, deduplicado
 * por {@code event_id} y por versión, y alimenta la ficha de la persona y el conteo por estado. Sin autoridad: no cambia
 * ningún dato de negocio.
 */
class RecorridosConversacionIT extends BaseConversacionUS4 {
    UUID campana;
    UUID campanaAjena;

    @BeforeEach
    void prepararCampanas() {
        Evento evento = eventos.save(new Evento(EVENTO, "us4-recorridos", "Evento ficticio", "Local", -16.4, -71.5, 15, 10,
                zona.getId(), reloj.instant()));
        crearDiaFuturo(evento);
        campana = campana(evento, "rec1");
        Evento ajeno = crearEvento("us4-recorridos-ajeno", 15, 4);
        campanaAjena = campana(ajeno, "rec2");
    }

    @AfterEach
    void limpiar() {
        LimpiaRecorridos.todo(jdbc);
        jdbc.sql("delete from crm.interesado").update();
    }

    UUID campana(Evento e, String codigo) {
        UUID id = Uuid7.nuevo();
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("""
                insert into crm.campana (id, evento_id, nombre, codigo, estado, ruta_activa, creado_por, creado_en, actualizado_en)
                values (?, ?, ?, ?, 'ACTIVA', false, 'prueba', ?, ?)
                """).params(id, e.getId(), "Campaña " + codigo, codigo, ahora, ahora).update();
        return id;
    }

    ObjectNode cambio(UUID recorrido, UUID campanaId, String telefono, int version, String paso, String estado, boolean abierto,
                      String motivo, long entityVersion) {
        ObjectNode d = json.createObjectNode();
        d.set("subject_ref", sujeto(telefono, Instant.now()));
        d.put("recorrido_id", recorrido.toString());
        d.put("campana_id", campanaId.toString());
        d.put("version", version);
        d.put("paso", paso);
        d.put("estado_canonico", estado);
        d.put("abierto", abierto);
        if (motivo != null) d.put("motivo_cierre", motivo);
        return sobre("recorrido.cambio", "recorrido", recorrido, entityVersion, d);
    }

    JsonNode registrar(ObjectNode n) throws Exception {
        return json.readTree(enviar("/recorridos", n, TOKEN).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    long contar() {
        return jdbc.sql("select count(*) from crm.recorrido_persona").query(Long.class).single();
    }

    @Test
    @DisplayName("el primer sobre crea la proyección, un reenvío no cambia nada y el siguiente la actualiza")
    void proyectaYDeduplica() throws Exception {
        UUID rec = Uuid7.nuevo();
        ObjectNode primero = cambio(rec, campana, "51999999081", 1, "bienvenida", "INTERES", true, null, 1);
        JsonNode r = registrar(primero);
        assertThat(r.path("estado").asString()).isEqualTo("APLICADO");
        assertThat(r.path("revision").asLong()).isEqualTo(1);
        assertThat(r.propertyNames()).containsOnly("event_id", "estado", "revision");
        for (int i = 0; i < 3; i++) assertThat(registrar(primero)).isEqualTo(r);
        assertThat(contar()).isEqualTo(1);

        ObjectNode segundo = cambio(rec, campana, "51999999081", 1, "detalles", "INTERES", true, null, 2);
        assertThat(registrar(segundo).path("revision").asLong()).isEqualTo(2);
        var fila = jdbc.sql("select paso, estado_canonico, abierto, entidad_version, telefono_normalizado, contacto_id from crm.recorrido_persona")
                .query().singleRow();
        assertThat(fila.get("paso")).isEqualTo("detalles");
        assertThat(((Number) fila.get("entidad_version")).longValue()).isEqualTo(2);
        assertThat(fila.get("telefono_normalizado")).isEqualTo("+51999999081");
        assertThat(fila.get("contacto_id").toString())
                .isEqualTo(com.renaser.crm.renaser_crm.conversationclient.JsonContrato.contactoPublico("+51999999081").toString());
        // Un sobre más viejo que el ya aplicado (llegó fuera de orden) responde bien pero no pisa.
        registrar(primero);
        registrar(cambio(rec, campana, "51999999081", 1, "bienvenida", "INTERES", true, null, 1));
        assertThat(jdbc.sql("select paso from crm.recorrido_persona").query(String.class).single()).isEqualTo("detalles");
        // Cierre con motivo.
        registrar(cambio(rec, campana, "51999999081", 1, "gracias", "SIGUIENTE_PASO", false, "TERMINADO", 3));
        var cerrado = jdbc.sql("select abierto, motivo_cierre from crm.recorrido_persona").query().singleRow();
        assertThat(cerrado.get("abierto")).isEqualTo(false);
        assertThat(cerrado.get("motivo_cierre")).isEqualTo("TERMINADO");
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'CONVERSACION_RECORRIDO'").query(Long.class).single())
                .isGreaterThanOrEqualTo(4);
        // No toca ningún dato de negocio.
        assertThat(jdbc.sql("select count(*) from crm.asistente").query(Long.class).single()).isZero();
    }

    @Test
    @DisplayName("la reconciliación responde por el último evento aplicado; otro, de otra cuenta o sin credencial no se ve")
    void reconciliacion() throws Exception {
        UUID rec = Uuid7.nuevo();
        ObjectNode n = cambio(rec, campana, "51999999084", 1, "bienvenida", "INTERES", true, null, 7);
        registrar(n);
        String evento = n.path("event_id").asString();
        JsonNode r = json.readTree(mvc.perform(get(BASE + "/recorridos/" + evento).param("account_id", CUENTA.toString())
                .header("Authorization", "Bearer " + TOKEN)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(r.path("estado").asString()).isEqualTo("APLICADO");
        assertThat(r.path("revision").asLong()).isEqualTo(7);
        mvc.perform(get(BASE + "/recorridos/" + Uuid7.nuevo()).param("account_id", CUENTA.toString())
                .header("Authorization", "Bearer " + TOKEN)).andExpect(status().isNotFound());
        mvc.perform(get(BASE + "/recorridos/" + evento).param("account_id", Uuid7.nuevo().toString())
                .header("Authorization", "Bearer " + TOKEN)).andExpect(status().is4xxClientError());
        mvc.perform(get(BASE + "/recorridos/" + evento).param("account_id", CUENTA.toString())).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("una campaña desconocida o de otro evento se rechaza sin efecto; un contrato mal armado, 422")
    void rechazos() throws Exception {
        JsonNode ajena = registrar(cambio(Uuid7.nuevo(), campanaAjena, "51999999082", 1, "bienvenida", "INTERES", true, null, 1));
        assertThat(ajena.path("estado").asString()).isEqualTo("RECHAZADO");
        assertThat(ajena.path("reason").asString()).isEqualTo("evento_no_autorizado");
        JsonNode desconocida = registrar(cambio(Uuid7.nuevo(), Uuid7.nuevo(), "51999999082", 1, "bienvenida", "INTERES", true, null, 1));
        assertThat(desconocida.path("reason").asString()).isEqualTo("campana_desconocida");
        assertThat(contar()).isZero();

        UUID rec = Uuid7.nuevo();
        enviar("/recorridos", cambio(rec, campana, "51999999082", 1, "p", "INVENTADO", true, null, 1), TOKEN).andExpect(status().isUnprocessableEntity());
        enviar("/recorridos", cambio(rec, campana, "51999999082", 1, "p", "INTERES", false, null, 1), TOKEN).andExpect(status().isUnprocessableEntity());
        enviar("/recorridos", cambio(rec, campana, "51999999082", 1, "p", "INTERES", true, "BAJA", 1), TOKEN).andExpect(status().isUnprocessableEntity());
        enviar("/recorridos", cambio(rec, campana, "51999999082", 1, "p", "INTERES", false, "OTRO", 1), TOKEN).andExpect(status().isUnprocessableEntity());
        ObjectNode incoherente = cambio(rec, campana, "51999999082", 1, "p", "INTERES", true, null, 1);
        incoherente.put("entity_id", Uuid7.nuevo().toString());
        enviar("/recorridos", incoherente, TOKEN).andExpect(status().isUnprocessableEntity());
        // Sin credencial, 401; con una solo de lectura (sin crm:capture), 403.
        enviar("/recorridos", cambio(rec, campana, "51999999082", 1, "p", "INTERES", true, null, 1), null).andExpect(status().isUnauthorized());
        enviar("/recorridos", cambio(rec, campana, "51999999082", 1, "p", "INTERES", true, null, 1), TOKEN_LECTURA).andExpect(status().isForbidden());
        assertThat(contar()).isZero();
    }

    @Test
    @DisplayName("la ficha lista las conversaciones de la persona por campaña, y el conteo de la campaña las suma por estado")
    void fichaYConteo() throws Exception {
        String tel = "+51999999083";
        UUID interesado = Uuid7.nuevo();
        jdbc.sql("""
                insert into crm.interesado (id, telefono_normalizado, nombre, evento_id, evento_clave, origen, temperatura,
                primer_contacto, ultimo_contacto) values (?, ?, 'Rosa', ?, ?, 'MENU', 'TIBIO', ?, ?)
                """).params(interesado, tel, EVENTO, EVENTO, Timestamp.from(Instant.now()), Timestamp.from(Instant.now())).update();
        registrar(cambio(Uuid7.nuevo(), campana, "51999999083", 2, "detalles", "INTERES", true, null, 1));
        registrar(cambio(Uuid7.nuevo(), campana, "51999999084", 2, "bienvenida", "INTERES", true, null, 1));

        JsonNode ficha = json.readTree(mvc.perform(get("/api/admin/contactos/" + interesado + "/recorridos")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(ficha).hasSize(1);
        assertThat(ficha.get(0).path("campanaId").asString()).isEqualTo(campana.toString());
        assertThat(ficha.get(0).path("campana").asString()).isEqualTo("Campaña rec1");
        assertThat(ficha.get(0).path("paso").asString()).isEqualTo("detalles");
        assertThat(ficha.get(0).path("estadoCanonico").asString()).isEqualTo("INTERES");
        assertThat(ficha.get(0).path("abierto").asBoolean()).isTrue();
        assertThat(ficha.get(0).path("version").asInt()).isEqualTo(2);
        mvc.perform(get("/api/admin/contactos/" + UUID.randomUUID() + "/recorridos")).andExpect(status().isNotFound());

        // Conteo en la campaña (consola): dos en INTERES, abiertos.
        UUID flujo = com.renaser.crm.renaser_crm.recorridos.RecorridosFixture.flujo(jdbc, campana, "GRATUITO");
        assertThat(flujo).isNotNull();
        jdbc.sql("update crm.recorrido_flujo set borrador = '{\"tipo\":\"GRATUITO\",\"inicio\":\"p\",\"pasos\":[]}' where id = ?").param(flujo).update();
        JsonNode vista = json.readTree(mvc.perform(get("/api/admin/campanas/" + campana + "/recorrido/flujo")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(vista.path("conteoPorEstado")).hasSize(1);
        assertThat(vista.path("conteoPorEstado").get(0).path("estado").asString()).isEqualTo("INTERES");
        assertThat(vista.path("conteoPorEstado").get(0).path("abiertos").asInt()).isEqualTo(2);
        assertThat(vista.path("conteoPorEstado").get(0).path("total").asInt()).isEqualTo(2);
    }
}
