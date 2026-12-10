package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.AsistenteService;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/** Mismos casos en H2 y en PostgreSQL aislado de puerto 15435; jamás en el CRM existente. */
class ConversacionOperacionesIT extends PruebaDeIntegracion {
    static final String BASE = "/api/integraciones/conversacion/v1";
    static final String TOKEN = "credencial-ficticia-conversacion-2026";
    static final UUID CUENTA = UUID.fromString("0199aabc-0000-7000-8000-000000000001");
    static final UUID EVENTO = UUID.fromString("0199aabc-0000-7000-8000-000000000002");
    static final UUID CONVERSACION = UUID.fromString("0199aabc-0000-7000-8000-000000000003");
    @Autowired ObjectMapper json;
    @Autowired AsistenteRepository asistentes;
    @Autowired AsistenteService estados;
    @Autowired com.renaser.crm.renaser_crm.scheduling.application.ProgramacionEscritor escritor;
    UUID dia;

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
        String url = System.getenv("TEST_CRM_JDBC_URL");
        if (url != null) {
            if (!url.equals("jdbc:postgresql://127.0.0.1:15435/renaser_conversation_crm?currentSchema=crm")) {
                throw new IllegalArgumentException("Solo se permite el PostgreSQL aislado del ensayo");
            }
            r.add("spring.datasource.url", () -> url);
            r.add("spring.datasource.username", () -> "conversation_crm");
            r.add("spring.datasource.password", () -> "solo-desarrollo");
            r.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        }
    }

    @BeforeEach
    void prepararEvento() {
        var evento = eventos.save(new Evento(EVENTO, "conversacion-prueba", "Evento ficticio", "Local",
                -16.4, -71.5, 15, 10, zona.getId(), reloj.instant()));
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
        op.putArray("dias").add(dia.toString());
        ObjectNode c = op.putObject("consentimiento");
        c.put("texto", "Autorizo la entrada y los recordatorios de esta sesión.");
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
                        .header("Authorization", "Bearer " + TOKEN).header("Idempotency-Key", "identidad:" + new com.renaser.crm.renaser_crm.conversationclient.JsonContrato().hash(n))
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(n)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    ObjectNode cambio(String tipo, JsonNode resultado, ObjectNode sujeto) throws Exception {
        ObjectNode n = json.createObjectNode();
        n.put("operation_id", Uuid7.nuevo().toString());
        n.set("subject_ref", sujeto);
        n.set("vinculo_id", vincular(sujeto, "OPERACION").path("vinculo_id"));
        n.set("expected_version", resultado.path("business_version"));
        n.put("request_evidence", "Solicito " + tipo);
        n.put("expires_at", Instant.now().plusSeconds(300).toString());
        n.put("correlation_id", Uuid7.nuevo().toString());
        n.putObject("operation").put("type", tipo)
                .set("registro_id", resultado.path("crm_ids").path("registro_id"));
        return n;
    }

    @Test
    void inscribirGuardaElNumeroDeWhatsAppPorElQueEscribioYUnaRepeticionNoLoCambia() throws Exception {
        ObjectNode n = inscribir("51999999026");
        JsonNode alta = aplicar(n);
        UUID registro = UUID.fromString(alta.path("crm_ids").path("registro_id").asString());
        // Spec 047: el bot sabe si la campaña es virtual para decir «el enlace lo compartimos en el grupo» en vez de la entrada.
        assertThat(alta.path("campana_virtual").asBoolean(true)).isFalse();
        // Spec 025: la cuenta del bot por la que escribió queda en la persona; de ahí saldrán su pase y sus recordatorios.
        assertThat(jdbc.sql("select cuenta_whatsapp_id from crm.asistente where id = ?").param(registro)
                .query(UUID.class).single()).isEqualTo(CUENTA);
        // Una inscripción repetida (otra operación sobre la misma persona) no cambia el número guardado.
        UUID otro = Uuid7.nuevo();
        jdbc.sql("update crm.asistente set cuenta_whatsapp_id = ? where id = ?").params(otro, registro).update();
        ObjectNode repetida = inscribir("51999999026");
        aplicar(repetida);
        assertThat(jdbc.sql("select cuenta_whatsapp_id from crm.asistente where id = ?").param(registro)
                .query(UUID.class).single()).isEqualTo(otro);
    }

    @Test
    void cienReintentosYRecuperacionesNoRepitenNegocioNiConsentimiento() throws Exception {
        ObjectNode n = inscribir("51999999021");
        JsonNode original = aplicar(n);
        assertThat(original.path("estado").asString()).isEqualTo("APLICADA");
        for (int i = 0; i < 100; i++) {
            assertThat(aplicar(n)).isEqualTo(original);
            String recuperado = mvc.perform(get(BASE + "/operaciones/" + n.path("operation_id").asString())
                            .param("account_id", CUENTA.toString()).header("Authorization", "Bearer " + TOKEN))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertThat(json.readTree(recuperado)).isEqualTo(original);
        }
        assertThat(asistentes.count()).isEqualTo(1);
        assertThat(jdbc.sql("select count(*) from crm.consentimiento").query(Long.class).single()).isEqualTo(1);
        ((ObjectNode) n.path("operation")).put("nombre", "Otra persona");
        mvc.perform(post(BASE + "/operaciones").header("Authorization", "Bearer " + TOKEN)
                        .header("Idempotency-Key", n.path("operation_id").asString())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(n)))
                .andExpect(status().isConflict());
        assertThat(asistentes.findAll().getFirst().getNombre()).isEqualTo("Rosa Ñañez");
    }

    @Test
    void expiradaYConsentimientoAjenoNoTienenEfectos() throws Exception {
        ObjectNode n = inscribir("51999999022");
        n.put("expires_at", Instant.now().minusSeconds(1).toString());
        assertThat(aplicar(n).path("estado").asString()).isEqualTo("EXPIRADA");
        ObjectNode mala = inscribir("51999999023");
        ((ObjectNode) mala.path("operation").path("consentimiento")).put("message_id", Uuid7.nuevo().toString());
        mvc.perform(post(BASE + "/operaciones").header("Authorization", "Bearer " + TOKEN)
                        .header("Idempotency-Key", mala.path("operation_id").asString())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(mala)))
                .andExpect(status().isUnprocessableEntity());
        assertThat(asistentes.count()).isZero();
    }

    @Test
    void firmaDeServicioCuentaYVersionSeExigenAntesDeCambiar() throws Exception {
        ObjectNode n = inscribir("51999999024");
        mvc.perform(post(BASE + "/operaciones").header("Idempotency-Key", n.path("operation_id").asString())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(n))).andExpect(status().isUnauthorized());
        ObjectNode otraCuenta = n.deepCopy();
        ((ObjectNode) otraCuenta.path("subject_ref")).put("account_id", Uuid7.nuevo().toString());
        mvc.perform(post(BASE + "/operaciones").header("Authorization", "Bearer " + TOKEN)
                .header("Idempotency-Key", n.path("operation_id").asString())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(otraCuenta))).andExpect(status().isForbidden());
        JsonNode alta = aplicar(n);
        ObjectNode cancelar = cambio("CANCELAR_PARTICIPACION", alta, (ObjectNode) n.path("subject_ref"));
        estados.confirmar(UUID.fromString(alta.path("crm_ids").path("registro_id").asString()), null, "operador", "prueba");
        assertThat(aplicar(cancelar).path("estado").asString()).isEqualTo("CONFLICTO");
    }

    @Test
    void qrConfirmaReemiteUnaVezEInvalidaElAnterior() throws Exception {
        ObjectNode n = inscribir("51999999025");
        JsonNode alta = aplicar(n);
        ObjectNode qr = cambio("REENVIAR_QR", alta, (ObjectNode) n.path("subject_ref"));
        ((ObjectNode) qr.path("operation")).put("dia_id", dia.toString());
        JsonNode resultado = aplicar(qr);
        assertThat(resultado.path("estado").asString()).isEqualTo("APLICADA");
        for (int i = 0; i < 100; i++) assertThat(aplicar(qr)).isEqualTo(resultado);
        assertThat(asistentes.findAll().getFirst().getEstado().name()).isEqualTo("CONFIRMADO");
        assertThat(jdbc.sql("select count(*) from crm.ticket_checkin where invalidado_en is null")
                .query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("select count(*) from crm.ticket_checkin where invalidado_en is not null")
                .query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void confirmacionDiasCancelacionYLecturasNoMarcanAsistencia() throws Exception {
        ObjectNode n = inscribir("51999999026");
        JsonNode alta = aplicar(n);
        ObjectNode sujeto = (ObjectNode) n.path("subject_ref");
        JsonNode confirmado = aplicar(cambio("CONFIRMAR_PARTICIPACION", alta, sujeto));
        assertThat(confirmado.path("estado").asString()).isEqualTo("APLICADA");
        UUID segundoDia = crearDia(eventos.findById(EVENTO).orElseThrow(), LocalDate.now(zona).plusDays(3),
                LocalTime.of(9, 0), LocalTime.of(18, 0)).getId();
        ObjectNode elegir = cambio("ELEGIR_DIAS", confirmado, sujeto);
        ((ObjectNode) elegir.path("operation")).putArray("dias").add(segundoDia.toString());
        JsonNode elegido = aplicar(elegir);
        assertThat(elegido.path("estado").asString()).isEqualTo("APLICADA");
        assertThat(estados.diasDe(UUID.fromString(alta.path("crm_ids").path("registro_id").asString())))
                .containsExactly(segundoDia);
        JsonNode identidad = vincular(sujeto, "CONSULTAR_ASISTENCIA");
        JsonNode asistencia = json.readTree(mvc.perform(get(BASE + "/asistencias").header("Authorization", "Bearer " + TOKEN)
                        .param("account_id", CUENTA.toString()).param("conversation_id", CONVERSACION.toString())
                        .param("vinculo_id", identidad.path("vinculo_id").asString()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(asistencia.path("items").get(0).path("presente").asBoolean()).isFalse();
        assertThat(aplicar(cambio("CANCELAR_PARTICIPACION", elegido, sujeto)).path("estado").asString()).isEqualTo("APLICADA");
    }

    @Test
    void cambiarDeDiaCancelaLoPendienteDelDiaQuitado() throws Exception {
        ObjectNode n = inscribir("51999999032");
        JsonNode alta = aplicar(n);
        ObjectNode sujeto = (ObjectNode) n.path("subject_ref");
        JsonNode confirmado = aplicar(cambio("CONFIRMAR_PARTICIPACION", alta, sujeto));
        UUID registro = UUID.fromString(alta.path("crm_ids").path("registro_id").asString());
        UUID segundoDia = crearDia(eventos.findById(EVENTO).orElseThrow(), LocalDate.now(zona).plusDays(3),
                LocalTime.of(9, 0), LocalTime.of(18, 0)).getId();
        String pendientes = "select count(*) from crm.envio_programado where asistente_id = ? and dia_evento_id = ?"
                + " and estado in ('PENDIENTE','DIFERIDO')";
        escritor.programar(registro, dia, EVENTO, "recordatorio_evento", -120,
                java.time.Instant.now().plusSeconds(3600), null);
        assertThat(jdbc.sql(pendientes).params(registro, dia).query(Long.class).single()).isPositive();
        ObjectNode elegir = cambio("ELEGIR_DIAS", confirmado, sujeto);
        ((ObjectNode) elegir.path("operation")).putArray("dias").add(segundoDia.toString());
        assertThat(aplicar(elegir).path("estado").asString()).isEqualTo("APLICADA");
        // Lo quitado deja de recordarse (lo sumado se programa; eso lo cubre el e2e con la agenda configurada).
        assertThat(jdbc.sql(pendientes).params(registro, dia).query(Long.class).single()).isZero();
    }

    @Test
    void docePeticionesConcurrentesCompartenElResultado() throws Exception {
        ObjectNode n = inscribir("51999999027");
        CountDownLatch salida = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(12)) {
            var pendientes = new ArrayList<java.util.concurrent.Future<JsonNode>>();
            for (int i = 0; i < 12; i++) pendientes.add(pool.submit(() -> { salida.await(); return aplicar(n); }));
            salida.countDown();
            JsonNode primero = pendientes.getFirst().get();
            for (var futuro : pendientes) assertThat(futuro.get()).isEqualTo(primero);
        }
        assertThat(asistentes.count()).isEqualTo(1);
        assertThat(jdbc.sql("select count(*) from crm.consentimiento").query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void falloAlGuardarResultadoRevierteInscripcionConsentimientoYTicket() throws Exception {
        ObjectNode n = inscribir("51999999028");
        jdbc.sql("alter table crm.conversacion_operacion add constraint fallo_resultado check (id <> '"
                + n.path("operation_id").asString() + "')").update();
        try {
            mvc.perform(post(BASE + "/operaciones").header("Authorization", "Bearer " + TOKEN)
                    .header("Idempotency-Key", n.path("operation_id").asString())
                    .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(n)))
                    .andExpect(status().isServiceUnavailable());
            assertThat(asistentes.count()).isZero();
            assertThat(jdbc.sql("select count(*) from crm.consentimiento").query(Long.class).single()).isZero();
            assertThat(jdbc.sql("select count(*) from crm.ticket_checkin").query(Long.class).single()).isZero();
        } finally {
            jdbc.sql("alter table crm.conversacion_operacion drop constraint fallo_resultado").update();
        }
    }

    @Test
    void vinculoIdempotenteNoPermiteLeerOtroPropositoOtraConversacionNiOtroRegistro() throws Exception {
        ObjectNode n = inscribir("51999999029");
        JsonNode alta = aplicar(n);
        ObjectNode s = (ObjectNode) n.path("subject_ref");
        JsonNode identidad = vincular(s, "CONSULTAR_REGISTRO");
        assertThat(vincular(s, "CONSULTAR_REGISTRO")).isEqualTo(identidad);
        // El contacto se expone con el id público opaco de la consola, no con una clave interna.
        assertThat(identidad.path("crm_contact_id").asString())
                .isEqualTo(com.renaser.crm.renaser_crm.api.IndiceContactos.idDe("+51999999029").toString());
        assertThat(vincular(s, "CONSULTAR_ASISTENCIA").path("crm_contact_id")).isEqualTo(identidad.path("crm_contact_id"));
        mvc.perform(get(BASE + "/registros").header("Authorization", "Bearer " + TOKEN)
                .param("account_id", CUENTA.toString()).param("conversation_id", CONVERSACION.toString())
                .param("vinculo_id", identidad.path("vinculo_id").asString()))
                .andExpect(status().isOk());
        mvc.perform(get(BASE + "/asistencias").header("Authorization", "Bearer " + TOKEN)
                .param("account_id", CUENTA.toString()).param("conversation_id", CONVERSACION.toString())
                .param("vinculo_id", identidad.path("vinculo_id").asString()))
                .andExpect(status().isForbidden());
        mvc.perform(get(BASE + "/registros").header("Authorization", "Bearer " + TOKEN)
                .param("account_id", CUENTA.toString()).param("conversation_id", Uuid7.nuevo().toString())
                .param("vinculo_id", identidad.path("vinculo_id").asString()))
                .andExpect(status().isForbidden());
        ObjectNode ajeno = inscribir("51999999030");
        JsonNode otraAlta = aplicar(ajeno);
        ObjectNode cancelar = cambio("CANCELAR_PARTICIPACION", alta, s);
        ((ObjectNode) cancelar.path("operation")).set("registro_id", otraAlta.path("crm_ids").path("registro_id"));
        assertThat(aplicar(cancelar).path("estado").asString()).isEqualTo("RECHAZADA");
        assertThat(asistentes.findAll()).allMatch(a -> a.getEstado().name().equals("REGISTRADO"));
    }

    @Test
    void unDiaDeOtroEventoYUnaAccionDeAsistenciaNoSeEjecutan() throws Exception {
        ObjectNode n = inscribir("51999999031");
        JsonNode alta = aplicar(n);
        ObjectNode elegir = cambio("ELEGIR_DIAS", alta, (ObjectNode) n.path("subject_ref"));
        var ajeno = crearEvento("evento-ajeno", 15, 4);
        UUID diaAjeno = crearDiaFuturo(ajeno).getId();
        ((ObjectNode) elegir.path("operation")).putArray("dias").add(diaAjeno.toString());
        assertThat(aplicar(elegir).path("estado").asString()).isEqualTo("RECHAZADA");
        ((ObjectNode) elegir.path("operation")).put("type", "MARCAR_ASISTENCIA");
        mvc.perform(post(BASE + "/operaciones").header("Authorization", "Bearer " + TOKEN)
                .header("Idempotency-Key", elegir.path("operation_id").asString())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(elegir)))
                .andExpect(status().isUnprocessableEntity());
        assertThat(jdbc.sql("select count(*) from crm.escaneo").query(Long.class).single()).isZero();
    }

    JsonNode entradas(JsonNode operacion, int esperado) throws Exception {
        var r = mvc.perform(get(BASE + "/operaciones/" + operacion.path("operation_id").asString() + "/entradas")
                        .param("account_id", CUENTA.toString()).header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().is(esperado)).andReturn().getResponse();
        if (esperado == 200) assertThat(r.getHeader("Cache-Control")).isEqualTo("no-store");
        return json.readTree(r.getContentAsString());
    }

    void verificarPng(JsonNode item) throws Exception {
        byte[] png = java.util.Base64.getDecoder().decode(item.path("contenido_base64").asString());
        assertThat(png).startsWith(new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'});
        assertThat(png.length).isLessThanOrEqualTo(512 * 1024);
        assertThat(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(png))).isEqualTo(item.path("sha256").asString());
        assertThat(item.path("media_type").asString()).isEqualTo("image/png");
    }

    @Test
    void entradasDelQrReemitidoYSoloMientrasSigaVigente() throws Exception {
        ObjectNode n = inscribir("51999999032");
        JsonNode alta = aplicar(n);
        ObjectNode qr = cambio("REENVIAR_QR", alta, (ObjectNode) n.path("subject_ref"));
        ((ObjectNode) qr.path("operation")).put("dia_id", dia.toString());
        JsonNode reemitido = aplicar(qr);
        JsonNode e = entradas(qr, 200);
        assertThat(e.propertyNames()).containsExactlyInAnyOrder("operation_id", "registro_id", "business_version", "items");
        assertThat(e.path("operation_id").asString()).isEqualTo(qr.path("operation_id").asString());
        assertThat(e.path("registro_id")).isEqualTo(reemitido.path("crm_ids").path("registro_id"));
        assertThat(e.path("business_version")).isEqualTo(reemitido.path("business_version"));
        assertThat(e.path("items")).hasSize(1);
        assertThat(e.path("items").get(0).path("ticket_id")).isEqualTo(reemitido.path("crm_ids").path("ticket_id"));
        assertThat(e.path("items").get(0).path("dia_id").asString()).isEqualTo(dia.toString());
        verificarPng(e.path("items").get(0));
        assertThat(entradas(qr, 200)).isEqualTo(e);
        // Otra reemisión invalida ese ticket: la operación anterior ya no entrega nada.
        ObjectNode otra = cambio("REENVIAR_QR", reemitido, (ObjectNode) n.path("subject_ref"));
        ((ObjectNode) otra.path("operation")).put("dia_id", dia.toString());
        aplicar(otra);
        entradas(qr, 409);
        assertThat(entradas(otra, 200).path("items")).hasSize(1);
        // La inscripción no entrega entradas por esta vía; una operación desconocida no existe.
        entradas(n, 409);
        entradas(json.createObjectNode().put("operation_id", Uuid7.nuevo().toString()), 404);
    }

    @Test
    void entradasDeLaConfirmacionYConflictoSiYaNoEstaConfirmado() throws Exception {
        ObjectNode n = inscribir("51999999033");
        JsonNode alta = aplicar(n);
        ObjectNode confirmar = cambio("CONFIRMAR_PARTICIPACION", alta, (ObjectNode) n.path("subject_ref"));
        JsonNode confirmado = aplicar(confirmar);
        JsonNode e = entradas(confirmar, 200);
        assertThat(e.path("business_version")).isEqualTo(confirmado.path("business_version"));
        assertThat(e.path("items")).hasSize(1);
        verificarPng(e.path("items").get(0));
        aplicar(cambio("CANCELAR_PARTICIPACION", confirmado, (ObjectNode) n.path("subject_ref")));
        entradas(confirmar, 409);
    }
}
