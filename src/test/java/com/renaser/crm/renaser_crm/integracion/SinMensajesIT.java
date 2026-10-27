package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import com.renaser.crm.renaser_crm.attendee.DominioMessagingContextSource;
import com.renaser.crm.renaser_crm.devsupport.RegistroMessagingContext;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * «Inscribirme sin recibir mensajes» y ACEPTO (specs/021, D2), por la integración de conversación, en un evento
 * <b>gratuito</b> y en uno <b>de pago</b>: se inscribe y recibe sus entradas en el momento, pero la agenda no le
 * programa nada; al escribir ACEPTO queda su consentimiento y se programa lo que falte.
 */
@TestPropertySource(properties = {
        "renaser.gestion-eventos=true",
        "renaser.agenda.envio-intervalo-ms=3600000",
        "renaser.agenda.inbox-intervalo-ms=3600000",
        "renaser.agenda.reaper-intervalo-ms=3600000"
})
class SinMensajesIT extends BaseOperacionesPorDia {

    @Autowired RegistroMessagingContext contexto;
    @Autowired DominioMessagingContextSource dominio;

    @BeforeEach
    void leerDelDominio() {
        contexto.leerDelDominio(dominio);
    }

    @AfterEach
    void soltar() {
        contexto.leerDelDominio(null);
    }

    private long consentimientos(UUID registro, boolean aceptado) {
        return jdbc.sql("select count(*) from crm.consentimiento where asistente_id = ? and aceptado = ?")
                .params(registro, aceptado).query(Long.class).single();
    }

    private long programados(UUID registro) {
        return jdbc.sql("select count(*) from crm.envio_programado where asistente_id = ?")
                .param(registro).query(Long.class).single();
    }

    private long entradasProgramadas(UUID registro) {
        return jdbc.sql("select count(*) from crm.envio_programado where asistente_id = ? and plantilla = 'entrada_evento'"
                + " and estado = 'PENDIENTE'").param(registro).query(Long.class).single();
    }

    private ObjectNode aceptar(JsonNode anterior, ObjectNode sujeto) throws Exception {
        ObjectNode n = operacion("ACEPTAR_MENSAJES", anterior, sujetoNuevo(sujeto));
        ObjectNode c = ((ObjectNode) n.path("operation")).putObject("consentimiento");
        c.put("texto", "Autorizo la entrada y los recordatorios de mis días.");
        c.put("version", "ensayo-v1");
        c.set("occurred_at", n.path("subject_ref").path("occurred_at"));
        c.put("origen", "WHATSAPP");
        c.set("message_id", n.path("subject_ref").path("message_id"));
        return n;
    }

    @ParameterizedTest(name = "AC-05 sin mensajes: se inscribe, no se programa nada y ACEPTO programa lo pendiente (pago={0})")
    @ValueSource(booleans = {false, true})
    void sinMensajesNoProgramaNadaYAceptoProgramaLoPendiente(boolean pago) throws Exception {
        ObjectNode n = inscribir("51999999051", true);
        JsonNode alta = aplicar(n);
        UUID registro = registroDe(alta);
        ObjectNode sujeto = (ObjectNode) n.path("subject_ref");

        assertThat(alta.path("estado").asString()).isEqualTo("APLICADA");
        assertThat(estados.diasDe(registro)).containsExactlyInAnyOrder(jueves, sabado, lunes);
        assertThat(consentimientos(registro, false)).isEqualTo(1);
        assertThat(consentimientos(registro, true)).isZero();
        // Ningún envío proactivo queda programado: ni confirmación, ni entrada, ni recordatorios.
        assertThat(programados(registro)).isZero();
        if (pago) {
            // Sin pago no hay entrada (R0): ACEPTO deja el consentimiento, pero no hay nada que programar todavía.
            hacerDePago(alta);
            jdbc.sql("delete from crm.ticket_checkin where asistente_id = ?").param(registro).update();
        } else {
            assertThat(ticketsVigentes(registro, jueves) + ticketsVigentes(registro, sabado)
                    + ticketsVigentes(registro, lunes)).isEqualTo(3);
        }

        JsonNode acepto = aplicar(aceptar(alta, sujeto));

        assertThat(acepto.path("estado").asString()).isEqualTo("APLICADA");
        assertThat(consentimientos(registro, true)).isEqualTo(1);
        // La entrada de cada día futuro queda programada a su víspera; con pago pendiente, no hay entradas que programar.
        assertThat(entradasProgramadas(registro)).isEqualTo(pago ? 0 : 3);
        // Aceptar dos veces no repite nada.
        aplicar(aceptar(acepto, sujeto));
        assertThat(consentimientos(registro, true)).isEqualTo(1);
        assertThat(entradasProgramadas(registro)).isEqualTo(pago ? 0 : 3);
    }

    @ParameterizedTest(name = "AC-05 con mensajes la agenda programa sola, para comparar (pago={0})")
    @ValueSource(booleans = {false, true})
    void conMensajesLaAgendaSiProgramaSolaLaEntrada(boolean pago) throws Exception {
        ObjectNode n = inscribir("51999999052", false);
        JsonNode alta = aplicar(n);
        UUID registro = registroDe(alta);
        if (pago) {
            hacerDePago(alta);
            return;
        }

        assertThat(consentimientos(registro, true)).isEqualTo(1);
        assertThat(entradasProgramadas(registro)).isEqualTo(3);
    }

    @ParameterizedTest(name = "AC-05 al inscribirse sin mensajes el CRM entrega todas sus entradas en el momento (pago={0})")
    @ValueSource(booleans = {false, true})
    void alInscribirseSinMensajesEntregaTodasLasEntradas(boolean pago) throws Exception {
        ObjectNode n = inscribir("51999999053", true);
        JsonNode alta = aplicar(n);
        if (pago) {
            // La entrada de un evento de pago no existe hasta que se paga: el endpoint no inventa entradas.
            jdbc.sql("update crm.ticket_checkin set invalidado_en = ? where asistente_id = ?")
                    .params(java.sql.Timestamp.from(Instant.now()), registroDe(alta)).update();
            mvc.perform(get(BASE + "/operaciones/" + alta.path("operation_id").asString() + "/entradas")
                            .param("account_id", CUENTA.toString()).header("Authorization", "Bearer " + TOKEN))
                    .andExpect(status().isConflict());
            return;
        }

        var respuesta = json.readTree(mvc.perform(get(BASE + "/operaciones/" + alta.path("operation_id").asString() + "/entradas")
                        .param("account_id", CUENTA.toString()).header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        assertThat(respuesta.path("items")).hasSize(3);
    }
}
