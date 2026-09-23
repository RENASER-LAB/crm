package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import com.renaser.crm.renaser_crm.devsupport.RegistroMessagingContext;
import com.renaser.crm.renaser_crm.shared.events.AsistenteCancelo;
import com.renaser.crm.renaser_crm.shared.events.AsistenteConfirmo;
import com.renaser.crm.renaser_crm.shared.events.AsistenteSolicitoBaja;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.events.EstadoEntregaActualizado;
import com.renaser.crm.renaser_crm.shared.events.FlowRespondido;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContext;
import com.renaser.crm.renaser_crm.whatsapp.application.InboxProcesador;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.MetaSignatureVerifier;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.WhatsAppInboxRepository;

/**
 * El camino entrante completo, tal como ocurre en producción:
 *
 * <pre>
 *   POST /webhooks/whatsapp -> firma sobre el cuerpo crudo -> whatsapp_inbox -> ACK 200
 *                           -> (despues) worker -> eventos de dominio
 * </pre>
 *
 * <p>Comprueba las dos garantías que el contrato pone por escrito: <b>el ACK no espera al
 * negocio</b> y <b>el mismo entrante dos veces produce un solo efecto</b>.
 */
@AutoConfigureMockMvc
@Import(WebhookExtremoAExtremoIT.EscuchaDeEventos.class)
@TestPropertySource(properties = {
        "renaser.meta.app-secret=secreto-de-integracion",
        "renaser.meta.verify-token=verify-de-integracion"
})
class WebhookExtremoAExtremoIT extends BaseIntegracion {

    private static final String TELEFONO = "+51987000111";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MetaSignatureVerifier verificador;

    @Autowired
    private InboxProcesador procesador;

    @Autowired
    private WhatsAppInboxRepository inbox;

    @Autowired
    private RegistroMessagingContext contextos;

    @Autowired
    private EscuchaDeEventos eventos;

    @Autowired
    private org.springframework.jdbc.core.simple.JdbcClient jdbc;

    private UUID asistenteId;

    @BeforeEach
    void preparar() {
        eventos.limpiar();
        asistenteId = UUID.randomUUID();
        contextos.registrar(new MessagingContext(
                asistenteId, "María", TELEFONO,
                new MessagingContext.Evento(UUID.randomUUID(), "demo", "Evento Demo", "Sala"),
                List.of(),
                new MessagingContext.Inscripcion(Estado.REGISTRADO, List.of())));
    }

    /**
     * Inscrita en dos eventos: el «Confirmo» responde a la confirmación del otro evento, no al del
     * contexto que devolvería el teléfono. Tiene que confirmar el evento del mensaje original.
     */
    @Test
    @DisplayName("CONFIRMO en respuesta a un mensaje: confirma a quien se le mando ese mensaje")
    void botonQueRespondeConfirmaElEventoDelMensajeOriginal() throws Exception {
        UUID otraInscripcion = UUID.randomUUID();
        contextos.registrar(new MessagingContext(
                otraInscripcion, "María", TELEFONO,
                new MessagingContext.Evento(UUID.randomUUID(), "otro", "Otro evento", "Sala"),
                List.of(), new MessagingContext.Inscripcion(Estado.REGISTRADO, List.of())));
        String original = "wamid.CONFIRMACION." + UUID.randomUUID();
        jdbc.sql("""
                insert into crm.whatsapp_outbox (id, telefono_normalizado, plantilla, tipo, estado,
                    provider_message_id, asistente_id, creado_en)
                values (?, ?, 'confirmacion_registro', 'PLANTILLA', 'ACEPTADO', ?, ?, now())""")
                .param(UUID.randomUUID()).param(TELEFONO).param(original).param(otraInscripcion).update();

        recibir(botonQueResponde("wamid.RESP." + UUID.randomUUID(), "CONFIRMO", original));
        procesador.procesarPendientes();

        assertThat(eventos.confirmaciones).extracting(AsistenteConfirmo::asistenteId)
                .containsExactly(otraInscripcion);
    }

    @Test
    @DisplayName("CONFIRMO: llega, se guarda, se ACKea y despues publica AsistenteConfirmo")
    void botonConfirmoPublicaElEvento() throws Exception {
        String wamid = "wamid.CONF." + UUID.randomUUID();

        recibir(boton(wamid, "CONFIRMO"));

        // Antes de procesar: la recepcion ya es durable, pero el dominio no se ha enterado.
        assertThat(inbox.existsByProviderMessageId(wamid)).isTrue();
        assertThat(eventos.confirmaciones).isEmpty();

        procesador.procesarPendientes();

        assertThat(eventos.confirmaciones).extracting(AsistenteConfirmo::asistenteId)
                .containsExactly(asistenteId);
    }

    @Test
    @DisplayName("NO_PODRE publica AsistenteCancelo")
    void botonNoPodrePublicaCancelacion() throws Exception {
        recibir(boton("wamid.NOPODRE." + UUID.randomUUID(), "NO_PODRE"));
        procesador.procesarPendientes();

        assertThat(eventos.cancelaciones).extracting(AsistenteCancelo::asistenteId)
                .containsExactly(asistenteId);
    }

    /**
     * La baja va por teléfono: funciona aunque P2 no reconozca el número y sobrevive a que la
     * persona se registre de nuevo mañana.
     */
    @Test
    @DisplayName("texto de baja publica AsistenteSolicitoBaja con el telefono")
    void textoDeBajaPublicaSolicitud() throws Exception {
        recibir(texto("wamid.BAJA." + UUID.randomUUID(), "BAJA!!!"));
        procesador.procesarPendientes();

        assertThat(eventos.bajas).extracting(AsistenteSolicitoBaja::telefono)
                .containsExactly(TELEFONO);
    }

    @Test
    @DisplayName("nfm_reply publica FlowRespondido con los datos ya normalizados")
    void flowPublicaFlowRespondido() throws Exception {
        recibir(flow("wamid.FLOW." + UUID.randomUUID()));
        procesador.procesarPendientes();

        assertThat(eventos.flows).hasSize(1);
        assertThat(eventos.flows.get(0).flowId()).isEqualTo("feedback_evento");
        assertThat(eventos.flows.get(0).datos())
                .containsEntry("calificacion", 5)
                .doesNotContainKey("flow_token");
    }

    @Test
    @DisplayName("un estado de entrega publica EstadoEntregaActualizado")
    void estadoDeEntregaSePublica() throws Exception {
        String wamid = "wamid.SAL." + UUID.randomUUID();
        recibir(estado(wamid, "delivered"));
        procesador.procesarPendientes();

        assertThat(eventos.entregas).extracting(EstadoEntregaActualizado::providerMessageId)
                .containsExactly(wamid);
    }

    /**
     * La garantía central del contrato: Meta reenvía webhooks y el mismo
     * {@code provider_message_id} dos veces tiene que producir un único efecto.
     */
    @Test
    @DisplayName("el mismo webhook dos veces: ACK 200 las dos, un solo evento")
    void mismoWebhookDosVecesUnSoloEfecto() throws Exception {
        String wamid = "wamid.DUP." + UUID.randomUUID();
        byte[] cuerpo = boton(wamid, "CONFIRMO");

        recibir(cuerpo);
        recibir(cuerpo);

        procesador.procesarPendientes();

        assertThat(eventos.confirmaciones).hasSize(1);
        assertThat(inbox.findAll().stream()
                .filter(f -> wamid.equals(f.getProviderMessageId()))
                .count()).isEqualTo(1);
    }

    @Test
    @DisplayName("firma invalida: 401, nada se guarda y nada se publica")
    void firmaInvalidaNoEntraNada() throws Exception {
        String wamid = "wamid.MALA." + UUID.randomUUID();

        mockMvc.perform(post("/webhooks/whatsapp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Hub-Signature-256", "sha256=" + "0".repeat(64))
                        .content(boton(wamid, "CONFIRMO")))
                .andExpect(status().isUnauthorized());

        procesador.procesarPendientes();

        assertThat(inbox.existsByProviderMessageId(wamid)).isFalse();
        assertThat(eventos.confirmaciones).isEmpty();
    }

    // ------------------------------------------------------------------ utilidades

    private void recibir(byte[] cuerpo) throws Exception {
        mockMvc.perform(post("/webhooks/whatsapp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Hub-Signature-256",
                                verificador.cabeceraPara(cuerpo, "secreto-de-integracion"))
                        .content(cuerpo))
                .andExpect(status().isOk());
    }

    private static byte[] boton(String wamid, String id) {
        return envoltorio("""
                "messages": [{
                  "from": "51987000111", "id": "%s", "timestamp": "1789000000",
                  "type": "button", "button": {"payload": "%s", "text": "%s"}
                }]""".formatted(wamid, id, id));
    }

    private static byte[] botonQueResponde(String wamid, String id, String respondeA) {
        return envoltorio("""
                "messages": [{
                  "from": "51987000111", "id": "%s", "timestamp": "1789000000",
                  "context": {"from": "51928439930", "id": "%s"},
                  "type": "button", "button": {"payload": "%s", "text": "%s"}
                }]""".formatted(wamid, respondeA, id, id));
    }

    private static byte[] texto(String wamid, String cuerpo) {
        return envoltorio("""
                "messages": [{
                  "from": "51987000111", "id": "%s", "timestamp": "1789000000",
                  "type": "text", "text": {"body": "%s"}
                }]""".formatted(wamid, cuerpo));
    }

    private static byte[] flow(String wamid) {
        return envoltorio("""
                "messages": [{
                  "from": "51987000111", "id": "%s", "timestamp": "1789000000",
                  "type": "interactive",
                  "interactive": {"type": "nfm_reply", "nfm_reply": {
                    "name": "flow",
                    "response_json": "{\\"flow_token\\":\\"feedback_evento:x\\",\\"calificacion\\":5,\\"bien\\":\\"todo\\",\\"mejorar\\":\\"nada\\"}"
                  }}
                }]""".formatted(wamid));
    }

    private static byte[] estado(String wamid, String estado) {
        return envoltorio("""
                "statuses": [{
                  "id": "%s", "status": "%s", "timestamp": "1789000000",
                  "recipient_id": "51987000111"
                }]""".formatted(wamid, estado));
    }

    private static byte[] envoltorio(String interior) {
        return """
                {"object":"whatsapp_business_account","entry":[{"id":"WABA","changes":[{
                  "field":"messages",
                  "value":{"messaging_product":"whatsapp",
                           "metadata":{"display_phone_number":"15550000000","phone_number_id":"PNID"},
                           %s}
                }]}]}""".formatted(interior).getBytes(StandardCharsets.UTF_8);
    }

    /** Recoge los eventos de dominio que publica P1, para poder afirmar sobre ellos. */
    @TestConfiguration
    static class EscuchaDeEventos {

        final List<AsistenteConfirmo> confirmaciones = new CopyOnWriteArrayList<>();
        final List<AsistenteCancelo> cancelaciones = new CopyOnWriteArrayList<>();
        final List<AsistenteSolicitoBaja> bajas = new CopyOnWriteArrayList<>();
        final List<FlowRespondido> flows = new CopyOnWriteArrayList<>();
        final List<EstadoEntregaActualizado> entregas = new CopyOnWriteArrayList<>();

        void limpiar() {
            confirmaciones.clear();
            cancelaciones.clear();
            bajas.clear();
            flows.clear();
            entregas.clear();
        }

        @EventListener
        void onConfirmo(AsistenteConfirmo e) {
            confirmaciones.add(e);
        }

        @EventListener
        void onCancelo(AsistenteCancelo e) {
            cancelaciones.add(e);
        }

        @EventListener
        void onBaja(AsistenteSolicitoBaja e) {
            bajas.add(e);
        }

        @EventListener
        void onFlow(FlowRespondido e) {
            flows.add(e);
        }

        @EventListener
        void onEntrega(EstadoEntregaActualizado e) {
            entregas.add(e);
        }
    }
}
