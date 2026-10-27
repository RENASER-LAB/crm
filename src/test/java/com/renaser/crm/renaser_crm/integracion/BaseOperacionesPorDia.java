package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.AsistenteService;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.scheduling.application.ProgramacionEscritor;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Lo común de las pruebas por día de la integración de conversación (specs/021): un evento de tres días
 * (jueves, sábado y lunes), la inscripción en los tres y las operaciones que el bot manda sobre ella.
 */
abstract class BaseOperacionesPorDia extends PruebaDeIntegracion {
    static final String BASE = "/api/integraciones/conversacion/v1";
    static final String TOKEN = "credencial-ficticia-conversacion-2026";
    static final UUID CUENTA = UUID.fromString("0199aabc-0000-7000-8000-000000000011");
    static final UUID EVENTO = UUID.fromString("0199aabc-0000-7000-8000-000000000012");
    static final UUID CONVERSACION = UUID.fromString("0199aabc-0000-7000-8000-000000000013");
    @Autowired ObjectMapper json;
    @Autowired AsistenteRepository asistentes;
    @Autowired AsistenteService estados;
    @Autowired ProgramacionEscritor escritor;
    UUID jueves;
    UUID sabado;
    UUID lunes;

    @DynamicPropertySource
    static void configurar(DynamicPropertyRegistry r) throws Exception {
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(TOKEN.getBytes(StandardCharsets.UTF_8)));
        r.add("renaser.conversacion.integracion.habilitada", () -> "true");
        r.add("renaser.conversacion.integracion.credenciales", () -> """
                [{"token_sha256":"%s","ambito":"renaser-prueba","cuentas":["%s"],
                  "eventos":["%s"],"scopes":["crm:identity","crm:records:read",
                  "crm:attendance:read","crm:operations","crm:operations:read","crm:tickets:read"]}]
                """.formatted(hash, CUENTA, EVENTO));
    }

    @BeforeEach
    void prepararEvento() {
        Evento evento = eventos.save(new Evento(EVENTO, "dias-prueba", "Evento de varios dias", "Local",
                -16.4, -71.5, 15, 10, zona.getId(), reloj.instant()));
        evento.permitirInscripcionPorWhatsApp(true);
        eventos.save(evento);
        LocalDate hoy = LocalDate.now(zona);
        jueves = crearDia(evento, hoy.plusDays(3), LocalTime.of(18, 0), LocalTime.of(21, 0)).getId();
        sabado = crearDia(evento, hoy.plusDays(5), LocalTime.of(18, 0), LocalTime.of(21, 0)).getId();
        lunes = crearDia(evento, hoy.plusDays(7), LocalTime.of(18, 0), LocalTime.of(21, 0)).getId();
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

    ObjectNode inscribir(String telefono) {
        return inscribir(telefono, false);
    }

    /** Se inscribe en los tres días, como quien eligió «Todos los días» (o «sin recibir mensajes»). */
    ObjectNode inscribir(String telefono, boolean sinMensajes) {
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
        op.putArray("dias").add(jueves.toString()).add(sabado.toString()).add(lunes.toString());
        if (sinMensajes) op.put("sin_mensajes", true);
        ObjectNode c = op.putObject("consentimiento");
        c.put("texto", "Autorizo la entrada y los recordatorios de mis días.");
        c.put("version", "ensayo-v1");
        c.set("occurred_at", n.path("subject_ref").path("occurred_at"));
        c.put("origen", "WHATSAPP");
        c.set("message_id", n.path("subject_ref").path("message_id"));
        return n;
    }

    JsonNode aplicar(ObjectNode n) throws Exception {
        return json.readTree(mvc.perform(post(BASE + "/operaciones")
                        .header("Authorization", "Bearer " + TOKEN)
                        .header("Idempotency-Key", n.path("operation_id").asString())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(n)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    JsonNode vincular(ObjectNode sujeto, String proposito) throws Exception {
        ObjectNode n = json.createObjectNode();
        n.set("subject_ref", sujeto);
        n.put("proposito", proposito);
        return json.readTree(mvc.perform(post(BASE + "/identidades/resolver")
                        .header("Authorization", "Bearer " + TOKEN)
                        .header("Idempotency-Key", "identidad:" + new com.renaser.crm.renaser_crm.conversationclient.JsonContrato().hash(n))
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(n)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    /** Una operación sobre el registro, con la versión que dejó la anterior. */
    ObjectNode operacion(String tipo, JsonNode anterior, ObjectNode sujeto) throws Exception {
        ObjectNode n = json.createObjectNode();
        n.put("operation_id", Uuid7.nuevo().toString());
        n.set("subject_ref", sujeto);
        n.set("vinculo_id", vincular(sujeto, "OPERACION").path("vinculo_id"));
        n.set("expected_version", anterior.path("business_version"));
        n.put("request_evidence", "Solicito " + tipo);
        n.put("expires_at", Instant.now().plusSeconds(300).toString());
        n.put("correlation_id", Uuid7.nuevo().toString());
        n.putObject("operation").put("type", tipo).set("registro_id", anterior.path("crm_ids").path("registro_id"));
        return n;
    }

    ObjectNode sujetoNuevo(ObjectNode base) {
        ObjectNode s = base.deepCopy();
        s.put("message_id", Uuid7.nuevo().toString());
        s.put("provider_message_id", "wamid.ficticio." + Uuid7.nuevo());
        return s;
    }

    JsonNode confirmarDia(JsonNode anterior, ObjectNode sujeto, UUID dia) throws Exception {
        ObjectNode n = operacion("CONFIRMAR_DIA", anterior, sujetoNuevo(sujeto));
        ((ObjectNode) n.path("operation")).put("dia_id", dia.toString());
        return aplicar(n);
    }

    JsonNode elegirDias(JsonNode anterior, ObjectNode sujeto, UUID... dias) throws Exception {
        ObjectNode n = operacion("ELEGIR_DIAS", anterior, sujetoNuevo(sujeto));
        var lista = ((ObjectNode) n.path("operation")).putArray("dias");
        for (UUID dia : dias) lista.add(dia.toString());
        return aplicar(n);
    }

    boolean confirmado(UUID registro, UUID dia) {
        return jdbc.sql("select confirmado_en is not null from crm.inscripcion_dia where asistente_id = ? and dia_evento_id = ?")
                .params(registro, dia).query(Boolean.class).single();
    }

    long pendientes(UUID registro, UUID dia) {
        return jdbc.sql("select count(*) from crm.envio_programado where asistente_id = ? and dia_evento_id = ?"
                        + " and estado in ('PENDIENTE','DIFERIDO')")
                .params(registro, dia).query(Long.class).single();
    }

    long ticketsVigentes(UUID registro, UUID dia) {
        return jdbc.sql("select count(*) from crm.ticket_checkin where asistente_id = ? and dia_evento_id = ?"
                        + " and invalidado_en is null")
                .params(registro, dia).query(Long.class).single();
    }

    static UUID registroDe(JsonNode resultado) {
        return UUID.fromString(resultado.path("crm_ids").path("registro_id").asString());
    }

    void hacerDePago(JsonNode alta) {
        jdbc.sql("update crm.asistente set requiere_pago = true where id = ?").param(registroDe(alta)).update();
    }

    /** Una compra aprobada de Hotmart: el pago que habilita la entrada (R0). */
    void pagar(UUID registro) {
        jdbc.sql("""
                insert into crm.compra_hotmart (id, transaccion, estado, ultimo_aviso, ultimo_aviso_en, asistente_id,
                                                evento_id, creado_en, actualizado_en)
                values (?, ?, 'APROBADA', 'PURCHASE_APPROVED', ?, ?, ?, ?, ?)""")
                .params(UUID.randomUUID(), "TX-" + registro, java.sql.Timestamp.from(Instant.now()), registro, EVENTO,
                        java.sql.Timestamp.from(Instant.now()), java.sql.Timestamp.from(Instant.now()))
                .update();
    }
}
