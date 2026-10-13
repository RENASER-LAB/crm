package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * PAR-04 en el recorrido nuevo: el servicio de conversación informa la respuesta de un WhatsApp
 * Flow y el CRM aplica el mismo efecto que el bot heredado ({@code alResponderFlow}), solo si el
 * asistente del {@code flow_token} es del teléfono del sujeto. Las llamadas llegan por HTTP, sin
 * transacción alrededor: el feedback tiene que quedar en la base, no en una transacción cerrada.
 */
class FlujosConversacionIT extends BaseConversacionUS4 {
    static final String TELEFONO = "51999999071";
    @Autowired AsistenteRepository asistentes;
    Asistente ana;
    DiaEvento dia;

    @BeforeEach
    void prepararAsistente() {
        Evento evento = eventos.save(new Evento(EVENTO, "us4-flujos", "Evento ficticio", "Local",
                -16.4, -71.5, 15, 10, zona.getId(), reloj.instant()));
        dia = crearDiaFuturo(evento);
        ana = asistentes.save(Asistente.registrar(EVENTO, "Ana de prueba", "+" + TELEFONO, null, reloj.instant()));
    }

    ObjectNode flujo(String telefono, String token, ObjectNode datos) {
        UUID id = Uuid7.nuevo();
        ObjectNode d = json.createObjectNode();
        d.set("subject_ref", sujeto(telefono, Instant.now()));
        d.put("flujo_id", id.toString());
        d.put("flow_token", token);
        d.set("datos", datos);
        return sobre("flujo.respondido", "flujo", id, 1, d);
    }

    ObjectNode encuesta() {
        return json.createObjectNode().put("calificacion", 5).put("bien", "La charla").put("mejorar", "El sonido");
    }

    JsonNode registrar(ObjectNode n) throws Exception {
        return json.readTree(enviar("/flujos", n, TOKEN).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    long contar(String sql, Object... params) {
        return jdbc.sql(sql).params(params).query(Long.class).single();
    }

    @Test
    void laEncuestaQuedaGuardadaUnaSolaVez() throws Exception {
        ObjectNode n = flujo(TELEFONO, "feedback_evento:" + ana.getId(), encuesta());
        JsonNode original = registrar(n);
        assertThat(original.path("estado").asString()).isEqualTo("APLICADO");
        assertThat(original.propertyNames()).containsOnly("event_id", "estado", "revision");
        for (int i = 0; i < 5; i++) {
            assertThat(registrar(n)).isEqualTo(original);
        }
        assertThat(json.readTree(mvc.perform(get(BASE + "/flujos/" + n.path("event_id").asString())
                        .param("account_id", CUENTA.toString()).header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())).isEqualTo(original);
        var fila = jdbc.sql("select calificacion, bien, mejorar from crm.feedback where asistente_id = ?").param(ana.getId())
                .query((rs, i) -> rs.getInt(1) + "|" + rs.getString(2) + "|" + rs.getString(3)).single();
        assertThat(fila).isEqualTo("5|La charla|El sonido");
        assertThat(contar("select count(*) from crm.conversacion_flujo")).isEqualTo(1);
        assertThat(contar("select count(*) from crm.auditoria where accion = 'CONVERSACION_FLUJO'")).isEqualTo(1);

        ((ObjectNode) n.path("payload").path("datos")).put("calificacion", 1);
        enviar("/flujos", rehash(n), TOKEN).andExpect(status().isConflict());
        assertThat(contar("select calificacion from crm.feedback where asistente_id = ?", ana.getId())).isEqualTo(5);
    }

    @Test
    void laSeleccionDeDiasActualizaLaInscripcion() throws Exception {
        ObjectNode datos = json.createObjectNode();
        datos.putArray("dias").add(dia.getId().toString());
        assertThat(registrar(flujo(TELEFONO, "seleccion_dias:" + ana.getId(), datos)).path("estado").asString())
                .isEqualTo("APLICADO");
        assertThat(contar("select count(*) from crm.inscripcion_dia where asistente_id = ? and dia_evento_id = ?",
                ana.getId(), dia.getId())).isEqualTo(1);
    }

    @Test
    void unTokenDeOtraPersonaOAjenoNoTieneEfecto() throws Exception {
        JsonNode ajeno = registrar(flujo("51999999072", "feedback_evento:" + ana.getId(), encuesta()));
        assertThat(ajeno.path("estado").asString()).isEqualTo("RECHAZADO");
        assertThat(ajeno.path("reason").asString()).isEqualTo("asistente_ajeno");
        JsonNode inexistente = registrar(flujo(TELEFONO, "feedback_evento:" + UUID.randomUUID(), encuesta()));
        assertThat(inexistente.path("reason").asString()).isEqualTo("asistente_ajeno");
        JsonNode desconocido = registrar(flujo(TELEFONO, "otro_flujo:" + ana.getId(), encuesta()));
        assertThat(desconocido.path("reason").asString()).isEqualTo("flujo_desconocido");

        jdbc.sql("insert into crm.supresion_global (id, telefono_normalizado, motivo, origen, creado_en) values (?, ?, 'BAJA', 'WHATSAPP', ?)")
                .params(UUID.randomUUID(), "+" + TELEFONO, Timestamp.from(Instant.now())).update();
        JsonNode suprimido = registrar(flujo(TELEFONO, "feedback_evento:" + ana.getId(), encuesta()));
        assertThat(suprimido.path("reason").asString()).isEqualTo("sujeto_suprimido");

        assertThat(contar("select count(*) from crm.feedback")).isZero();
        assertThat(contar("select count(*) from crm.conversacion_flujo where estado = 'RECHAZADO'")).isEqualTo(4);
    }

    @Test
    void datosAnidadosOTokenMalFormadoSeRechazanSinGuardar() throws Exception {
        ObjectNode anidado = json.createObjectNode();
        anidado.putObject("x").put("y", 1);
        enviar("/flujos", flujo(TELEFONO, "feedback_evento:" + ana.getId(), anidado), TOKEN)
                .andExpect(status().isUnprocessableEntity());
        enviar("/flujos", flujo(TELEFONO, "feedback_evento", encuesta()), TOKEN).andExpect(status().isUnprocessableEntity());
        enviar("/flujos", flujo(TELEFONO, "feedback_evento:" + ana.getId(), encuesta()), TOKEN_LECTURA)
                .andExpect(status().isForbidden());
        assertThat(contar("select count(*) from crm.conversacion_flujo")).isZero();
        assertThat(contar("select count(*) from crm.feedback")).isZero();
    }
}
