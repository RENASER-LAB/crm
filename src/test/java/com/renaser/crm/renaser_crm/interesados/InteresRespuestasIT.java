package com.renaser.crm.renaser_crm.interesados;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.conversationclient.JsonContrato;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/** T011: el bot informa «Sí» o «Ahora no» por la cola de integración; «Ahora no» descarta, «Sí» deja ofrecido. */
class InteresRespuestasIT extends PruebaDeIntegracion {

    static final String BASE = "/api/integraciones/conversacion/v1";
    static final String TOKEN = "credencial-ficticia-interes";
    static final UUID CUENTA = UUID.fromString("0199aabc-0000-7000-8000-000000000301");
    static final UUID CONVERSACION = UUID.fromString("0199aabc-0000-7000-8000-000000000303");
    static final String TELEFONO = "+51999000111";

    @Autowired ObjectMapper json;
    @Autowired JsonContrato contrato;

    @DynamicPropertySource
    static void configurar(DynamicPropertyRegistry r) {
        r.add("renaser.conversacion.integracion.habilitada", () -> "true");
        r.add("renaser.conversacion.integracion.credenciales", () -> """
                [{"token_sha256":"%s","ambito":"renaser-prueba-interes","cuentas":["%s"],"eventos":"*",
                  "scopes":["crm:capture","crm:capture:read"]}]
                """.formatted(JsonContrato.sha256(TOKEN), CUENTA));
    }

    UUID mensajeOfrecido(Evento evento) {
        Instant ahora = Instant.now();
        UUID mensaje = Uuid7.nuevo();
        jdbc.sql("""
                insert into crm.interes_mensaje (id, telefono_normalizado, nombre, eventos, plantilla, solicitud, estado,
                  intentos, debido_en, proximo_intento_en, creado_en, actualizado_en)
                values (?, ?, 'Ana', '[]', 'interes_evento', '{}', 'ENVIADO', 0, ?, ?, ?, ?)
                """).params(mensaje, TELEFONO, ts(ahora), ts(ahora), ts(ahora), ts(ahora)).update();
        jdbc.sql("""
                insert into crm.interesado_landing (id, telefono_normalizado, evento_id, nombre, etapa, clave,
                  consentimiento_version, consentimiento_texto, consentimiento_en, estado, ultima_actividad,
                  interes_mensaje_id, creado_en, actualizado_en)
                values (?, ?, ?, 'Ana', 'DATOS', 'k', '2026-11-v1', 't', ?, 'OFRECIDO', ?, ?, ?, ?)
                """).params(Uuid7.nuevo(), TELEFONO, evento.getId(), ts(ahora), ts(ahora), mensaje, ts(ahora), ts(ahora)).update();
        return mensaje;
    }

    static java.time.OffsetDateTime ts(Instant i) { return i.atOffset(java.time.ZoneOffset.UTC); }

    ObjectNode sobre(UUID mensaje, String respuesta, String telefono) {
        return sobre(mensaje, respuesta, telefono, 1);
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
                .put("ambito", "renaser-prueba-interes").put("entity_type", "interes_mensaje")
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

    String estadoDelInteresado() {
        return jdbc.sql("select estado from crm.interesado_landing").query(String.class).single();
    }

    Evento evento() {
        Evento e = crearEvento("taller-r", 15, 6);
        crearDia(e, LocalDate.now(zona).plusDays(4), LocalTime.of(18, 0), LocalTime.of(21, 0));
        return e;
    }

    @Test
    void ahoraNoDescartaTodosLosEventosDelMensajeYElAvisoRepetidoDaLoMismo() throws Exception {
        UUID mensaje = mensajeOfrecido(evento());
        ObjectNode n = sobre(mensaje, "NO", "51999000111");
        JsonNode r = json.readTree(enviar(n).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(r.path("estado").asString()).isEqualTo("APLICADO");
        // Lo que el bot exige de la respuesta (ResultadoAplicacion): event_id, estado y revisión >= 1.
        assertThat(r.path("event_id").asString()).isEqualTo(n.path("event_id").asString());
        assertThat(r.path("revision").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(estadoDelInteresado()).isEqualTo("DESCARTADO");
        // Idempotente por event_id.
        JsonNode otra = json.readTree(enviar(n).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(otra).isEqualTo(r);
        assertThat(jdbc.sql("select count(*) from crm.interes_respuesta_evento").query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void elEventoIdNuloQueMandaElBotSeTomaComoAusente() throws Exception {
        UUID mensaje = mensajeOfrecido(evento());
        ObjectNode n = sobre(mensaje, "NO", "51999000111");
        ((ObjectNode) n.get("payload")).putNull("evento_id");
        n.put("payload_hash", contrato.hashExacto(n.get("payload")));
        JsonNode r = json.readTree(enviar(n).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(r.path("estado").asString()).isEqualTo("APLICADO");
        assertThat(estadoDelInteresado()).isEqualTo("DESCARTADO");
    }

    @Test
    void siDejaElInteresadoOfrecido() throws Exception {
        UUID mensaje = mensajeOfrecido(evento());
        JsonNode r = json.readTree(enviar(sobre(mensaje, "SI", "51999000111")).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString());
        assertThat(r.path("estado").asString()).isEqualTo("APLICADO");
        assertThat(estadoDelInteresado()).isEqualTo("OFRECIDO");
    }

    @Test
    void unMensajeDesconocidoOContestadoPorOtroCelularSeIgnora() throws Exception {
        UUID mensaje = mensajeOfrecido(evento());
        JsonNode otro = json.readTree(enviar(sobre(mensaje, "NO", "51999000999")).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString());
        assertThat(otro.path("estado").asString()).isEqualTo("APLICADO");
        assertThat(otro.path("reason").asString()).isEqualTo("ignorado");
        JsonNode desconocido = json.readTree(enviar(sobre(Uuid7.nuevo(), "NO", "51999000111")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(desconocido.path("estado").asString()).isEqualTo("APLICADO");
        assertThat(desconocido.path("reason").asString()).isEqualTo("ignorado");
        assertThat(estadoDelInteresado()).isEqualTo("OFRECIDO");
    }

    @Test
    void ganaLaVersionMasAltaAunqueLleguenDesordenadasYUnSiReabreElAhoraNo() throws Exception {
        UUID mensaje = mensajeOfrecido(evento());
        enviar(sobre(mensaje, "NO", "51999000111", 2)).andExpect(status().isOk());
        assertThat(estadoDelInteresado()).isEqualTo("DESCARTADO");
        // Un SI de versión anterior llega tarde: no cambia nada.
        JsonNode vieja = json.readTree(enviar(sobre(mensaje, "SI", "51999000111", 1)).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString());
        assertThat(vieja.path("estado").asString()).isEqualTo("APLICADO");
        assertThat(vieja.path("reason").asString()).isEqualTo("ignorado");
        assertThat(estadoDelInteresado()).isEqualTo("DESCARTADO");
        // Un SI posterior (versión 3) reabre lo que el NO descartó.
        enviar(sobre(mensaje, "SI", "51999000111", 3)).andExpect(status().isOk());
        assertThat(estadoDelInteresado()).isEqualTo("OFRECIDO");
        enviar(sobre(mensaje, "NO", "51999000111", 4)).andExpect(status().isOk());
        assertThat(estadoDelInteresado()).isEqualTo("DESCARTADO");
    }

    @Test
    void unaRespuestaQueNoEsSiNiNoSeRechaza() throws Exception {
        UUID mensaje = mensajeOfrecido(evento());
        enviar(sobre(mensaje, "TAL VEZ", "51999000111")).andExpect(status().isUnprocessableEntity());
    }
}
