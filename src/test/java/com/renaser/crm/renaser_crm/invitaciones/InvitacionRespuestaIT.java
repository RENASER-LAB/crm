package com.renaser.crm.renaser_crm.invitaciones;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.conversationclient.JsonContrato;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * AC-05 (lado CRM): el bot informa «Sí, inscribirme» o «Ahora no» a una invitación con el mismo aviso de la spec 026
 * ({@code interes.respuesta}); el CRM lo anota en la invitación y la vista suma en «dijeron que sí».
 */
@TestPropertySource(properties = "renaser.invitaciones.habilitado=false")
class InvitacionRespuestaIT extends PruebaDeIntegracion {

    static final String BASE = "/api/integraciones/conversacion/v1";
    static final String TOKEN = "credencial-ficticia-invitacion";
    static final UUID CUENTA = UUID.fromString("0199aabc-0000-7000-8000-000000000301");
    static final UUID CONVERSACION = UUID.fromString("0199aabc-0000-7000-8000-000000000303");
    static final String TELEFONO = "+51999000111";

    @Autowired ObjectMapper json;
    @Autowired JsonContrato contrato;

    @DynamicPropertySource
    static void configurar(DynamicPropertyRegistry r) {
        r.add("renaser.conversacion.integracion.habilitada", () -> "true");
        r.add("renaser.conversacion.integracion.credenciales", () -> """
                [{"token_sha256":"%s","ambito":"renaser-prueba-invitacion","cuentas":["%s"],"eventos":"*",
                  "scopes":["crm:capture","crm:capture:read"]}]
                """.formatted(JsonContrato.sha256(TOKEN), CUENTA));
    }

    UUID invitacion(Evento evento, String telefono) {
        UUID id = Uuid7.nuevo();
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("""
                insert into crm.invitacion (id, evento_id, telefono_normalizado, nombre, campana_codigo, estado, resultado,
                  creado_en, actualizado_en) values (?, ?, ?, 'Ana', 'c1', 'ENVIADA', 'PLANTILLA', ?, ?)
                """).params(id, evento.getId(), telefono, ahora, ahora).update();
        return id;
    }

    Evento evento() {
        Evento e = crearEvento("taller-i", 15, 6);
        crearDia(e, LocalDate.now(zona).plusDays(4), LocalTime.of(18, 0), LocalTime.of(21, 0));
        return e;
    }

    ObjectNode sobre(UUID mensaje, String respuesta, String telefono, int version) {
        ObjectNode d = json.createObjectNode();
        d.putObject("subject_ref").put("account_id", CUENTA.toString()).put("interlocutor", telefono)
                .put("conversation_id", CONVERSACION.toString()).put("message_id", Uuid7.nuevo().toString())
                .put("provider_message_id", "wamid.ficticio." + Uuid7.nuevo()).put("occurred_at", Instant.now().toString())
                .put("evidence_hash", "a".repeat(64));
        d.put("interes_mensaje_id", mensaje.toString()).put("respuesta", respuesta);
        ObjectNode n = json.createObjectNode();
        n.put("schema_version", 1).put("event_id", Uuid7.nuevo().toString()).put("type", "interes.respuesta")
                .put("origin", "conversation-service").put("occurred_at", Instant.now().toString())
                .put("ambito", "renaser-prueba-invitacion").put("entity_type", "interes_mensaje")
                .put("entity_id", mensaje.toString()).put("entity_version", version).put("correlation_id", Uuid7.nuevo().toString());
        n.set("payload", d);
        n.put("payload_hash", contrato.hashExacto(d));
        return n;
    }

    ResultActions enviar(ObjectNode n) throws Exception {
        return mvc.perform(post(BASE + "/interes-respuestas").header("Authorization", "Bearer " + TOKEN)
                .header("Idempotency-Key", n.path("event_id").asString())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(n)));
    }

    String respondio(UUID id) {
        return jdbc.sql("select coalesce(respondio, '-') from crm.invitacion where id = ?").param(id).query(String.class).single();
    }

    @Test
    void ac05_elSiSeAnotaEnLaInvitacionYLaVistaLoSuma() throws Exception {
        Evento e = evento();
        UUID id = invitacion(e, TELEFONO);
        JsonNode r = json.readTree(enviar(sobre(id, "SI", "51999000111", 1)).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString());
        assertThat(r.path("estado").asString()).isEqualTo("APLICADO");
        assertThat(r.has("reason")).isFalse();
        assertThat(respondio(id)).isEqualTo("SI");
        assertThat(jdbc.sql("select count(*) from crm.interes_mensaje").query(Long.class).single()).isZero();
        mvc.perform(get("/api/admin/eventos/" + e.getId() + "/invitaciones")).andExpect(jsonPath("$.resumen.dijeronSi").value(1));
    }

    @Test
    void ahoraNoSeAnotaYGanaLaVersionMasAlta() throws Exception {
        UUID id = invitacion(evento(), TELEFONO);
        enviar(sobre(id, "SI", "51999000111", 2)).andExpect(status().isOk());
        // Un aviso viejo (versión 1) no pisa al nuevo.
        JsonNode viejo = json.readTree(enviar(sobre(id, "NO", "51999000111", 1)).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString());
        assertThat(viejo.path("reason").asString()).isEqualTo("ignorado");
        assertThat(respondio(id)).isEqualTo("SI");
        enviar(sobre(id, "NO", "51999000111", 3)).andExpect(status().isOk());
        assertThat(respondio(id)).isEqualTo("NO");
    }

    @Test
    void laRespuestaDeOtroCelularSeIgnora() throws Exception {
        UUID id = invitacion(evento(), TELEFONO);
        JsonNode r = json.readTree(enviar(sobre(id, "SI", "51999000222", 1)).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString());
        assertThat(r.path("reason").asString()).isEqualTo("ignorado");
        assertThat(respondio(id)).isEqualTo("-");
    }
}
