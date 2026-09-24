package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

import tools.jackson.databind.ObjectMapper;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.intake.IntakeService;
import com.renaser.crm.renaser_crm.intake.ResultadoIntake;
import com.renaser.crm.renaser_crm.intake.SolicitudIntake;
import com.renaser.crm.renaser_crm.shared.dto.CanalOrigen;
import com.renaser.crm.renaser_crm.shared.dto.TipoMensaje;
import com.renaser.crm.renaser_crm.shared.events.AsistenteConfirmo;
import com.renaser.crm.renaser_crm.shared.events.MensajeEntranteRecibido;
import com.renaser.crm.renaser_crm.shared.ports.MensajeInteractivo;
import com.renaser.crm.renaser_crm.shared.ports.MensajeInteractivo.Opcion;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;
import com.renaser.crm.renaser_crm.shared.ports.WhatsAppGateway;
import com.renaser.crm.renaser_crm.whatsapp.MensajeriaSaliente;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.ResultadoEnvio;
import com.renaser.crm.renaser_crm.whatsapp.application.InboundDespachador;
import com.renaser.crm.renaser_crm.whatsapp.domain.EntradaWebhook;
import com.renaser.crm.renaser_crm.whatsapp.fake.FakeWhatsAppGateway;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.MetaWebhookParser;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.MetaWebhookPayload;

/**
 * Menús de WhatsApp de punta a punta, sin PostgreSQL: el envío pasa por gate, canal fake, outbox e
 * historial; el toque de vuelta se parsea como lo manda Meta y se despacha.
 *
 * <p>El inbox se salta a propósito: su worker reclama con {@code FOR UPDATE SKIP LOCKED}, que en
 * H2 no se puede probar (lo cubren los IT de {@code integracion/}). Aquí se ejercita lo que va
 * del parser en adelante, que es lo que cambia con los mensajes interactivos.
 *
 * <p>Sin {@code P2StubAutoConfiguration}: el registro en memoria no conoce a la persona que se
 * inscribe aquí, y sin resolverla no hay {@code asistenteId} ni {@code AsistenteConfirmo}.
 */
@RecordApplicationEvents
@TestPropertySource(properties =
        "spring.autoconfigure.exclude=com.renaser.crm.renaser_crm.devsupport.P2StubAutoConfiguration")
class MensajesInteractivosIT extends PruebaDeIntegracion {

    private static final String TELEFONO = "+51987650001";

    @Autowired
    private MensajeriaSaliente mensajeria;

    @Autowired
    private WhatsAppGateway gateway;

    @Autowired
    private IntakeService intake;

    @Autowired
    private MetaWebhookParser parser;

    @Autowired
    private InboundDespachador despachador;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ApplicationEvents eventos;

    @Test
    @DisplayName("un menu sale por el canal y queda en outbox e historial con sus opciones legibles")
    void menuSaliente() {
        UUID asistenteId = registrar();
        MensajeInteractivo menu = MensajeInteractivo.conBotones("¿En qué te ayudo?", List.of(
                Opcion.de("menu.eventos", "Próximos eventos"), Opcion.de("menu.ubicacion", "Ubicación")));

        ResultadoEnvio resultado = mensajeria.enviar(
                PeticionEnvio.interactivo(asistenteId, TELEFONO, menu, OrigenEnvio.AGENTE));

        assertThat(resultado.salio()).as("salio: " + resultado.motivo()).isTrue();

        var enviados = ((FakeWhatsAppGateway) gateway).interactivosEnviados();
        assertThat(enviados).last().satisfies(e -> {
            assertThat(e.to()).isEqualTo(TELEFONO);
            assertThat(e.mensaje()).isEqualTo(menu);
            assertThat(e.providerMessageId()).isEqualTo(resultado.providerMessageId());
        });

        Map<String, Object> outbox = jdbc.sql("select tipo, estado, provider_message_id from crm.whatsapp_outbox"
                        + " where id = ?")
                .param(resultado.outboxId()).query().singleRow();
        assertThat(outbox.get("tipo")).isEqualTo("INTERACTIVO");
        assertThat(outbox.get("provider_message_id")).isEqualTo(resultado.providerMessageId());

        Map<String, Object> mensaje = jdbc.sql("select tipo, texto, direccion from crm.mensaje"
                        + " where provider_message_id = ?")
                .param(resultado.providerMessageId()).query().singleRow();
        assertThat(mensaje.get("tipo")).isEqualTo("INTERACTIVO");
        assertThat(mensaje.get("direccion")).isEqualTo("SALIENTE");
        assertThat(mensaje.get("texto")).isEqualTo("¿En qué te ayudo?\n[Próximos eventos] [Ubicación]");
    }

    @Test
    @DisplayName("tocar una fila de lista publica MensajeEntranteRecibido(BOTON, id) una sola vez")
    void filaDeListaEntrante() throws Exception {
        UUID asistenteId = registrar();

        despachar(toque("wamid.LISTA-" + UUID.randomUUID(), """
                {"type": "list_reply",
                 "list_reply": {"id": "evento.dirige-tu-vida", "title": "Dirige tu vida"}}"""));

        List<MensajeEntranteRecibido> recibidos = eventos.stream(MensajeEntranteRecibido.class).toList();
        assertThat(recibidos).hasSize(1);
        MensajeEntranteRecibido recibido = recibidos.get(0);
        assertThat(recibido.tipo()).isEqualTo(TipoMensaje.BOTON);
        assertThat(recibido.botonId()).isEqualTo("evento.dirige-tu-vida");
        assertThat(recibido.texto()).isEqualTo("Dirige tu vida");
        assertThat(recibido.asistenteId()).isEqualTo(asistenteId);
        assertThat(eventos.stream(AsistenteConfirmo.class)).as("una opcion de menu no es un CONFIRMO").isEmpty();

        Map<String, Object> mensaje = jdbc.sql("select tipo, texto, boton_id from crm.mensaje"
                        + " where direccion = 'ENTRANTE'")
                .query().singleRow();
        assertThat(mensaje.get("tipo")).isEqualTo("BOTON");
        assertThat(mensaje.get("boton_id")).isEqualTo("evento.dirige-tu-vida");
        assertThat(mensaje.get("texto")).isEqualTo("[Dirige tu vida]");
    }

    @Test
    @DisplayName("CONFIRMO por boton interactivo sigue publicando AsistenteConfirmo, como antes")
    void confirmoSigueIgual() throws Exception {
        UUID asistenteId = registrar();

        despachar(toque("wamid.CONF-" + UUID.randomUUID(), """
                {"type": "button_reply", "button_reply": {"id": "CONFIRMO", "title": "Confirmo"}}"""));

        assertThat(eventos.stream(AsistenteConfirmo.class))
                .singleElement()
                .satisfies(e -> assertThat(e.asistenteId()).isEqualTo(asistenteId));
        assertThat(eventos.stream(MensajeEntranteRecibido.class)).hasSize(1);
    }

    // ------------------------------------------------------------------ utilidades

    private UUID registrar() {
        Evento evento = crearEvento("menu-" + UUID.randomUUID().toString().substring(0, 8), 15, 8);
        DiaEvento dia = crearDiaFuturo(evento);
        ResultadoIntake r = intake.registrar(new SolicitudIntake(
                evento.getSlug(), "Marge Simpson", TELEFONO, null, List.of(dia.getFecha()),
                new SolicitudIntake.DatosConsentimiento(true, "2026-09-v1", "Autorizo",
                        "127.0.0.1", CanalOrigen.LANDING),
                null, null));
        return r.asistenteId();
    }

    private void despachar(String json) throws Exception {
        EntradaWebhook.Lote lote = parser.parsear(objectMapper.readValue(json, MetaWebhookPayload.class));
        assertThat(lote.entradas()).hasSize(1);
        lote.entradas().forEach(despachador::despachar);
    }

    /** Un webhook de Meta con un solo toque, con el {@code from} sin «+», como llega de verdad. */
    private static String toque(String wamid, String interactive) {
        return """
                {"object":"whatsapp_business_account","entry":[{"id":"WABA","changes":[{
                  "field":"messages","value":{"messaging_product":"whatsapp",
                  "messages":[{"from":"%s","id":"%s","timestamp":"%s","type":"interactive",
                               "interactive":%s}]}}]}]}"""
                .formatted(TELEFONO.substring(1), wamid, java.time.Instant.now().getEpochSecond(), interactive);
    }
}
