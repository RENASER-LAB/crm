package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.intake.IntakeService;
import com.renaser.crm.renaser_crm.intake.ResultadoIntake;
import com.renaser.crm.renaser_crm.intake.SolicitudIntake;
import com.renaser.crm.renaser_crm.shared.dto.CanalOrigen;
import com.renaser.crm.renaser_crm.whatsapp.application.ConversacionService;
import com.renaser.crm.renaser_crm.whatsapp.application.InboxProcesador;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.MetaSignatureVerifier;

/**
 * DIAGNOSTICO — dos personas distintas hacen exactamente el mismo recorrido de /pase.
 *
 * <pre>
 *   intake real -> webhook con el "from" tal como lo manda Meta (sin "+")
 *               -> whatsapp_inbox -> procesador -> resolucion por telefono
 * </pre>
 *
 * <p>Dos diferencias deliberadas con {@code WebhookExtremoAExtremoIT}, que es lo que hace que
 * esta prueba mida lo que aquella no mide:
 * <ul>
 *   <li>se apaga {@code P2StubAutoConfiguration}, asi que resuelve el
 *       {@code DominioMessagingContextSource} real —el que corre en produccion— y no el
 *       registro en memoria;</li>
 *   <li>se usan <b>dos</b> numeros, no uno: un fallo que dependa de la persona no se ve
 *       con un solo telefono.</li>
 * </ul>
 */
@PostgresDisponible
@TestPropertySource(properties = {
        // PostgreSQL de verdad, no el H2 del perfil `test`: el worker del inbox reclama con
        // FOR UPDATE SKIP LOCKED y en H2 la consulta ni devuelve UUID.
        "spring.datasource.url=jdbc:postgresql://localhost:5434/renaser?currentSchema=crm",
        "spring.datasource.username=crm_app",
        "spring.datasource.password=crm_app",
        "spring.datasource.driver-class-name=org.postgresql.Driver",
        "renaser.meta.app-secret=secreto-de-diagnostico",
        "renaser.meta.verify-token=verify-de-diagnostico",
        "spring.autoconfigure.exclude=com.renaser.crm.renaser_crm.devsupport.P2StubAutoConfiguration",
        // Los workers no arrancan solos: la prueba decide cuando se procesa el inbox.
        "renaser.agenda.envio-intervalo-ms=3600000",
        "renaser.agenda.inbox-intervalo-ms=3600000",
        "renaser.agenda.reaper-intervalo-ms=3600000"
})
class InboundDosNumerosIT extends PruebaDeIntegracion {

    /** Como los guarda el dominio (E.164) y como los manda Meta en el webhook (sin "+"). */
    private static final String A_E164 = "+51987654321";
    private static final String A_META = "51987654321";
    private static final String B_E164 = "+51961234567";
    private static final String B_META = "51961234567";

    @Autowired
    private IntakeService intake;

    @Autowired
    private MetaSignatureVerifier verificador;

    @Autowired
    private InboxProcesador procesador;

    @Autowired
    private ConversacionService conversaciones;

    @Test
    @DisplayName("dos personas distintas: las dos se resuelven y las dos abren ventana")
    void dosNumerosDistintosLleganIgual() throws Exception {
        Evento evento = crearEvento("dirige-tu-vida", 15, 4);
        DiaEvento dia = crearDiaFuturo(evento);

        UUID idA = registrar(evento, dia, "Homero Simpson", A_E164);
        UUID idB = registrar(evento, dia, "Carl Carlson", B_E164);
        assertThat(idA).isNotEqualTo(idB);

        // El texto que precarga el boton "Confirmar asistencia por WhatsApp" de /pase.
        recibir(texto(A_META, "¡Hola! Ya completé mi registro para " + evento.getNombre()
                + ". Mi nombre es Homero Simpson."));
        recibir(texto(B_META, "¡Hola! Ya completé mi registro para " + evento.getNombre()
                + ". Mi nombre es Carl Carlson."));

        procesador.procesarPendientes();

        // PUNTO DE CORTE Nº4/Nº5: sin asistente_id, PuenteAgente omite el mensaje y el bot calla.
        assertThat(asistenteDeLaConversacion(A_E164))
                .as("A: la conversacion quedo vinculada a su asistente")
                .contains(idA);
        assertThat(asistenteDeLaConversacion(B_E164))
                .as("B: la conversacion quedo vinculada a su asistente")
                .contains(idB);

        // La respuesta del bot es texto libre: sin ventana abierta, PolicyGate la rechaza.
        assertThat(conversaciones.ventanaAbiertaPorTelefono(A_E164)).as("A: ventana 24 h").isTrue();
        assertThat(conversaciones.ventanaAbiertaPorTelefono(B_E164)).as("B: ventana 24 h").isTrue();
    }

    // ------------------------------------------------------------------ utilidades

    private UUID registrar(Evento evento, DiaEvento dia, String nombre, String telefono) {
        ResultadoIntake r = intake.registrar(new SolicitudIntake(
                evento.getSlug(), nombre, telefono, null, List.of(dia.getFecha()),
                new SolicitudIntake.DatosConsentimiento(true, "2026-09-v1", "Autorizo",
                        "127.0.0.1", CanalOrigen.LANDING),
                null, null));
        assertThat(r.creado()).as("registro nuevo de " + nombre).isTrue();
        return r.asistenteId();
    }

    private Optional<UUID> asistenteDeLaConversacion(String telefonoE164) {
        return jdbc.sql("select asistente_id from crm.conversacion where telefono_normalizado = ?")
                .param(telefonoE164)
                .query(UUID.class)
                .optional();
    }

    private void recibir(byte[] cuerpo) throws Exception {
        mvc.perform(post("/webhooks/whatsapp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Hub-Signature-256",
                                verificador.cabeceraPara(cuerpo, "secreto-de-diagnostico"))
                        .content(cuerpo))
                .andExpect(status().isOk());
    }

    private static byte[] texto(String from, String cuerpo) {
        String interior = """
                "messages": [{
                  "from": "%s", "id": "wamid.%s", "timestamp": "%s",
                  "type": "text", "text": {"body": "%s"}
                }]""".formatted(from, UUID.randomUUID(),
                java.time.Instant.now().getEpochSecond(), cuerpo);
        return """
                {"object":"whatsapp_business_account","entry":[{"id":"WABA","changes":[{
                  "field":"messages",
                  "value":{"messaging_product":"whatsapp",
                           "metadata":{"display_phone_number":"51928439930","phone_number_id":"1366089443247760"},
                           %s}
                }]}]}""".formatted(interior).getBytes(StandardCharsets.UTF_8);
    }
}
