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
 * «Confirmo» y «No podré» en la entrada de un día (specs/021), por la integración de conversación: la
 * confirmación marca solo ese día y «No podré» lo suelta cancelando sus pendientes. En un evento gratuito y en
 * uno de pago. Mismos casos en H2 y en PostgreSQL aislado de puerto 15435; jamás en el CRM existente.
 */
class ConfirmacionPorDiaIT extends PruebaDeIntegracion {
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

    /** Se inscribe en los tres días, como quien eligió «Todos los días». */
    ObjectNode inscribir(String telefono) {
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

    private boolean confirmado(UUID registro, UUID dia) {
        return jdbc.sql("select confirmado_en is not null from crm.inscripcion_dia where asistente_id = ? and dia_evento_id = ?")
                .params(registro, dia).query(Boolean.class).single();
    }

    private long pendientes(UUID registro, UUID dia) {
        return jdbc.sql("select count(*) from crm.envio_programado where asistente_id = ? and dia_evento_id = ?"
                        + " and estado in ('PENDIENTE','DIFERIDO')")
                .params(registro, dia).query(Long.class).single();
    }

    private long ticketsVigentes(UUID registro, UUID dia) {
        return jdbc.sql("select count(*) from crm.ticket_checkin where asistente_id = ? and dia_evento_id = ?"
                        + " and invalidado_en is null")
                .params(registro, dia).query(Long.class).single();
    }

    private static UUID registroDe(JsonNode resultado) {
        return UUID.fromString(resultado.path("crm_ids").path("registro_id").asString());
    }

    private void hacerDePago(JsonNode alta) {
        jdbc.sql("update crm.asistente set requiere_pago = true where id = ?").param(registroDe(alta)).update();
    }

    @ParameterizedTest(name = "AC-03 «Confirmo» marca solo ese dia y no cambia el estado (pago={0})")
    @ValueSource(booleans = {false, true})
    void confirmoMarcaSoloEseDia(boolean pago) throws Exception {
        ObjectNode n = inscribir("51999999041");
        JsonNode alta = aplicar(n);
        UUID registro = registroDe(alta);
        ObjectNode sujeto = (ObjectNode) n.path("subject_ref");
        if (pago) {
            hacerDePago(alta);
            // Sin pago no hay entrada (R0): confirmar el día se rechaza con la razón y no marca nada.
            JsonNode rechazado = confirmarDia(alta, sujeto, sabado);
            assertThat(rechazado.path("estado").asString()).isEqualTo("RECHAZADA");
            assertThat(rechazado.path("reason").asString()).isEqualTo("pago_pendiente");
            assertThat(confirmado(registro, sabado)).isFalse();
            // Con el pago (la compra aprobada), el mismo botón sí confirma.
            pagar(registro);
        }

        JsonNode confirmadoElSabado = confirmarDia(alta, sujeto, sabado);

        assertThat(confirmadoElSabado.path("estado").asString()).isEqualTo("APLICADA");
        assertThat(confirmado(registro, sabado)).isTrue();
        assertThat(confirmado(registro, jueves)).isFalse();
        assertThat(confirmado(registro, lunes)).isFalse();
        assertThat(asistentes.findById(registro).orElseThrow().getEstado().name()).isEqualTo("REGISTRADO");
        // Dos veces es lo mismo: la primera hora se conserva y sigue APLICADA.
        Instant primera = jdbc.sql("select confirmado_en from crm.inscripcion_dia where asistente_id = ? and dia_evento_id = ?")
                .params(registro, sabado).query(java.sql.Timestamp.class).single().toInstant();
        assertThat(confirmarDia(confirmadoElSabado, sujeto, sabado).path("estado").asString()).isEqualTo("APLICADA");
        assertThat(jdbc.sql("select confirmado_en from crm.inscripcion_dia where asistente_id = ? and dia_evento_id = ?")
                .params(registro, sabado).query(java.sql.Timestamp.class).single().toInstant()).isEqualTo(primera);
    }

    @ParameterizedTest(name = "«Confirmo» un dia que no esta en la inscripcion se rechaza (pago={0})")
    @ValueSource(booleans = {false, true})
    void confirmarUnDiaQueNoEsDeLaPersonaSeRechaza(boolean pago) throws Exception {
        ObjectNode n = inscribir("51999999042");
        JsonNode alta = aplicar(n);
        ObjectNode sujeto = (ObjectNode) n.path("subject_ref");
        JsonNode sinElLunes = elegirDias(alta, sujeto, jueves, sabado);
        if (pago) {
            hacerDePago(alta);
            pagar(registroDe(alta));
        }

        JsonNode rechazado = confirmarDia(sinElLunes, sujeto, lunes);

        assertThat(rechazado.path("estado").asString()).isEqualTo("RECHAZADA");
        assertThat(rechazado.path("reason").asString()).isEqualTo("dia_no_confirmable");
    }

    @ParameterizedTest(name = "AC-02 «No podre» en un dia lo quita y cancela sus pendientes, los demas intactos (pago={0})")
    @ValueSource(booleans = {false, true})
    void noPodreSueltaEseDiaYDejaLosDemas(boolean pago) throws Exception {
        ObjectNode n = inscribir("51999999043");
        JsonNode alta = aplicar(n);
        UUID registro = registroDe(alta);
        ObjectNode sujeto = (ObjectNode) n.path("subject_ref");
        if (pago) {
            hacerDePago(alta);
            pagar(registro);
        }
        JsonNode confirmada = aplicar(operacion("CONFIRMAR_PARTICIPACION", alta, sujetoNuevo(sujeto)));
        for (UUID dia : List.of(jueves, sabado, lunes)) {
            escritor.programar(registro, dia, EVENTO, "recordatorio_evento", -120, Instant.now().plusSeconds(3600), null);
        }
        long delJueves = pendientes(registro, jueves);
        long delLunes = pendientes(registro, lunes);
        assertThat(pendientes(registro, sabado)).isPositive();
        assertThat(ticketsVigentes(registro, sabado)).isEqualTo(1);

        // «No podré» el sábado: el bot manda ELEGIR_DIAS con el jueves y el lunes.
        JsonNode resultado = elegirDias(confirmada, sujeto, jueves, lunes);

        assertThat(resultado.path("estado").asString()).isEqualTo("APLICADA");
        assertThat(estados.diasDe(registro)).containsExactlyInAnyOrder(jueves, lunes);
        assertThat(pendientes(registro, sabado)).isZero();
        assertThat(ticketsVigentes(registro, sabado)).isZero();
        assertThat(pendientes(registro, jueves)).isEqualTo(delJueves);
        assertThat(pendientes(registro, lunes)).isEqualTo(delLunes);
        assertThat(ticketsVigentes(registro, jueves)).isEqualTo(1);
        assertThat(ticketsVigentes(registro, lunes)).isEqualTo(1);
        assertThat(asistentes.findById(registro).orElseThrow().getEstado().name()).isEqualTo("CONFIRMADO");
    }

    /** Una compra aprobada de Hotmart: el pago que habilita la entrada (R0). */
    private void pagar(UUID registro) {
        jdbc.sql("""
                insert into crm.compra_hotmart (id, transaccion, estado, ultimo_aviso, ultimo_aviso_en, asistente_id,
                                                evento_id, creado_en, actualizado_en)
                values (?, ?, 'APROBADA', 'PURCHASE_APPROVED', ?, ?, ?, ?, ?)""")
                .params(UUID.randomUUID(), "TX-" + registro, java.sql.Timestamp.from(Instant.now()), registro, EVENTO,
                        java.sql.Timestamp.from(Instant.now()), java.sql.Timestamp.from(Instant.now()))
                .update();
    }
}
