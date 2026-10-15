package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.conversationclient.JsonContrato;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * T029 (spec 012): {@code /registros} lleva el campo opcional {@code pago_confirmado}, calculado desde
 * {@code compra_hotmart}. Es un hecho del CRM (Hotmart), nunca de la IA: {@code true} con una compra APROBADA,
 * {@code false} si fue anulada, y ausente en un gratuito o con un pago pendiente.
 */
class ConsultasConversacionIT extends PruebaDeIntegracion {
    static final String BASE = "/api/integraciones/conversacion/v1";
    static final String TOKEN = "credencial-ficticia-consultas-2026";
    static final UUID CUENTA = UUID.fromString("0199aabc-0000-7000-8000-000000000301");
    static final UUID EVENTO = UUID.fromString("0199aabc-0000-7000-8000-000000000302");
    static final UUID CONVERSACION = UUID.fromString("0199aabc-0000-7000-8000-000000000303");
    @Autowired ObjectMapper json;
    UUID dia;

    @DynamicPropertySource
    static void configurar(DynamicPropertyRegistry r) throws Exception {
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(TOKEN.getBytes(StandardCharsets.UTF_8)));
        r.add("renaser.conversacion.integracion.habilitada", () -> "true");
        r.add("renaser.conversacion.integracion.credenciales", () -> """
                [{"token_sha256":"%s","ambito":"renaser-prueba-consultas","cuentas":["%s"],"eventos":["%s"],
                  "scopes":["crm:identity","crm:records:read","crm:attendance:read","crm:operations","crm:operations:read"]}]
                """.formatted(hash, CUENTA, EVENTO));
        BaseAislada.configurar(r);
    }

    @BeforeEach
    void prepararEvento() {
        var evento = eventos.save(new Evento(EVENTO, "consultas-prueba", "Evento ficticio", "Local", -16.4, -71.5, 15, 10,
                zona.getId(), reloj.instant()));
        evento.permitirInscripcionPorWhatsApp(true);
        eventos.save(evento);
        dia = crearDiaFuturo(evento).getId();
    }

    ObjectNode sujeto(String telefono) {
        ObjectNode n = json.createObjectNode();
        n.put("account_id", CUENTA.toString());
        n.put("interlocutor", telefono);
        n.put("conversation_id", CONVERSACION.toString());
        n.put("message_id", Uuid7.nuevo().toString());
        n.put("provider_message_id", "wamid.ficticio." + Uuid7.nuevo());
        n.put("occurred_at", Instant.now().toString());
        n.put("evidence_hash", "a".repeat(64));
        return n;
    }

    /** Inscribe a la persona por la operación de siempre y devuelve el registro_id. */
    UUID inscribir(String telefono) throws Exception {
        ObjectNode n = json.createObjectNode();
        n.put("operation_id", Uuid7.nuevo().toString());
        n.set("subject_ref", sujeto(telefono));
        n.put("request_evidence", "Sí, acepto la inscripción y su consentimiento");
        n.put("expires_at", Instant.now().plusSeconds(300).toString());
        n.put("correlation_id", Uuid7.nuevo().toString());
        ObjectNode op = n.putObject("operation");
        op.put("type", "INSCRIBIR");
        op.put("nombre", "Rosa Ñañez");
        op.put("evento_id", EVENTO.toString());
        op.putArray("dias").add(dia.toString());
        ObjectNode c = op.putObject("consentimiento");
        c.put("texto", "Autorizo la entrada y los recordatorios de esta sesión.");
        c.put("version", "ensayo-v1");
        c.set("occurred_at", n.path("subject_ref").path("occurred_at"));
        c.put("origen", "WHATSAPP");
        c.set("message_id", n.path("subject_ref").path("message_id"));
        JsonNode r = json.readTree(mvc.perform(post(BASE + "/operaciones").header("Authorization", "Bearer " + TOKEN)
                        .header("Idempotency-Key", n.path("operation_id").asString()).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(n))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        return UUID.fromString(r.path("crm_ids").path("registro_id").asString());
    }

    JsonNode registros(String telefono) throws Exception {
        ObjectNode n = json.createObjectNode();
        n.set("subject_ref", sujeto(telefono));
        n.put("proposito", "CONSULTAR_REGISTRO");
        JsonNode vinculo = json.readTree(mvc.perform(post(BASE + "/identidades/resolver").header("Authorization", "Bearer " + TOKEN)
                        .header("Idempotency-Key", "identidad:" + new JsonContrato().hash(n)).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(n))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        return json.readTree(mvc.perform(get(BASE + "/registros").header("Authorization", "Bearer " + TOKEN)
                        .param("account_id", CUENTA.toString()).param("conversation_id", CONVERSACION.toString())
                        .param("vinculo_id", vinculo.path("vinculo_id").asString()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    void compra(UUID registro, String transaccion, String estado) {
        Timestamp t = Timestamp.from(Instant.now());
        jdbc.sql("""
                insert into crm.compra_hotmart (id, transaccion, estado, ultimo_aviso, ultimo_aviso_en, evento_id, asistente_id,
                creado_en, actualizado_en) values (?, ?, ?, 'PURCHASE_APPROVED', ?, ?, ?, ?, ?)
                """).params(Uuid7.nuevo(), transaccion, estado, t, EVENTO, registro, t, t).update();
    }

    JsonNode unRegistro(String telefono) throws Exception {
        JsonNode items = registros(telefono).path("items");
        assertThat(items).hasSize(1);
        return items.get(0);
    }

    @Test
    @DisplayName("un registro gratuito no lleva pago_confirmado; con compra APROBADA, true; si se anula, false")
    void pagoConfirmadoDesdeHotmart() throws Exception {
        String telefono = "51999999301";
        UUID registro = inscribir(telefono);
        // Gratuito: el campo ni viaja.
        assertThat(unRegistro(telefono).has("pago_confirmado")).isFalse();
        // Pago pendiente: tampoco confirma ni anula.
        compra(registro, "HP-PEND", "PENDIENTE");
        assertThat(unRegistro(telefono).has("pago_confirmado")).isFalse();
        // Aprobada: true.
        jdbc.sql("update crm.compra_hotmart set estado = 'APROBADA' where transaccion = 'HP-PEND'").update();
        JsonNode aprobado = unRegistro(telefono);
        assertThat(aprobado.path("pago_confirmado").asBoolean()).isTrue();
        assertThat(aprobado.propertyNames()).contains("registro_id", "evento_id", "estado", "dias", "business_version", "as_of");
        // Anulada (reembolso): false, vuelve a CHECKOUT en el bot.
        jdbc.sql("update crm.compra_hotmart set estado = 'REEMBOLSADA' where transaccion = 'HP-PEND'").update();
        JsonNode anulado = unRegistro(telefono);
        assertThat(anulado.has("pago_confirmado")).isTrue();
        assertThat(anulado.path("pago_confirmado").asBoolean()).isFalse();
        // Otra compra aprobada del mismo registro: la entrada sigue en pie.
        compra(registro, "HP-OTRA", "APROBADA");
        assertThat(unRegistro(telefono).path("pago_confirmado").asBoolean()).isTrue();
        // Contracargo y cancelación también anulan; una disputa abierta no confirma ni anula.
        jdbc.sql("delete from crm.compra_hotmart where transaccion = 'HP-OTRA'").update();
        jdbc.sql("update crm.compra_hotmart set estado = 'CONTRACARGO' where transaccion = 'HP-PEND'").update();
        assertThat(unRegistro(telefono).path("pago_confirmado").asBoolean(true)).isFalse();
        jdbc.sql("update crm.compra_hotmart set estado = 'EN_DISPUTA' where transaccion = 'HP-PEND'").update();
        assertThat(unRegistro(telefono).has("pago_confirmado")).isFalse();
    }
}
