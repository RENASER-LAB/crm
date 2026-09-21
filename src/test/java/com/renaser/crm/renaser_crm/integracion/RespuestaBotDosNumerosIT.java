package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.intake.IntakeService;
import com.renaser.crm.renaser_crm.intake.ResultadoIntake;
import com.renaser.crm.renaser_crm.intake.SolicitudIntake;
import com.renaser.crm.renaser_crm.shared.dto.CanalOrigen;
import com.renaser.crm.renaser_crm.shared.ports.WhatsAppGateway;
import com.renaser.crm.renaser_crm.whatsapp.application.InboxProcesador;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.MetaSignatureVerifier;

/**
 * DIAGNOSTICO — el ultimo tramo, con las reglas de canal de <b>produccion</b>.
 *
 * <p>{@code renaser.canal.proveedor=meta} hace que mande {@code PersistentChannelPolicy}, que es
 * la que aplica de verdad la ventana de 24 h, el estado de las plantillas y el tier. El unico
 * doble es el {@code WhatsAppGateway}: no se llama a Graph desde una prueba.
 *
 * <p>Pregunta que responde: cuando dos personas distintas escriben primero, ¿PolicyGate autoriza
 * las <b>dos</b> respuestas de texto libre del bot, o solo una?
 */
@PostgresDisponible
@Import(RespuestaBotDosNumerosIT.SinGraph.class)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:postgresql://localhost:5434/renaser?currentSchema=crm",
        "spring.datasource.username=crm_app",
        "spring.datasource.password=crm_app",
        "spring.datasource.driver-class-name=org.postgresql.Driver",
        // Las reglas de canal reales, las mismas que corren en produccion.
        "renaser.canal.proveedor=meta",
        "renaser.meta.phone-number-id=1366089443247760",
        "renaser.meta.business-account-id=1895731004722615",
        "renaser.meta.token=no-se-usa-el-gateway-esta-doblado",
        "renaser.meta.app-secret=secreto-de-diagnostico",
        "renaser.meta.verify-token=verify-de-diagnostico",
        "spring.autoconfigure.exclude=com.renaser.crm.renaser_crm.devsupport.P2StubAutoConfiguration",
        "renaser.agenda.envio-intervalo-ms=3600000",
        "renaser.agenda.inbox-intervalo-ms=3600000",
        "renaser.agenda.reaper-intervalo-ms=3600000"
})
class RespuestaBotDosNumerosIT extends PruebaDeIntegracion {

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
    private GatewayGrabador grabador;

    @Test
    @DisplayName("PolicyGate autoriza la respuesta del bot a las dos personas, no solo a una")
    void lasDosRespuestasSalen() throws Exception {
        grabador.limpiar();
        Evento evento = crearEvento("dirige-tu-vida", 15, 4);
        DiaEvento dia = crearDiaFuturo(evento);

        registrar(evento, dia, "Homero Simpson", A_E164);
        registrar(evento, dia, "Carl Carlson", B_E164);

        recibir(texto(A_META, "¡Hola! Ya completé mi registro. Mi nombre es Homero Simpson."));
        recibir(texto(B_META, "¡Hola! Ya completé mi registro. Mi nombre es Carl Carlson."));
        procesador.procesarPendientes();

        // PUNTO DE CORTE Nº8: si el gate cortase por persona, aqui habria un solo destinatario.
        assertThat(grabador.envios())
                .as("el bot respondio a las dos personas")
                .extracting(GatewayGrabador.Envio::to)
                .containsExactlyInAnyOrder(A_E164, B_E164);

        // Y ninguno salio como plantilla: es texto dentro de la ventana de servicio.
        assertThat(grabador.envios()).allMatch(e -> "TEXTO".equals(e.tipo()));

        // El outbox lo confirma de forma durable, con su estado.
        List<String> destinos = jdbc
                .sql("select telefono_normalizado from crm.whatsapp_outbox where estado = 'ACEPTADO'")
                .query(String.class).list();
        assertThat(destinos).containsExactlyInAnyOrder(A_E164, B_E164);

        // Y el hilo tiene que quedar legible en /conversaciones: un SALIENTE por persona.
        List<String> salientes = jdbc.sql("""
                select c.telefono_normalizado from crm.mensaje m
                join crm.conversacion c on c.id = m.conversacion_id
                where m.direccion = 'SALIENTE'""")
                .query(String.class).list();
        assertThat(salientes)
                .as("el saliente quedo guardado en crm.mensaje para las dos personas")
                .containsExactlyInAnyOrder(A_E164, B_E164);
    }

    // ------------------------------------------------------------------ utilidades

    private void registrar(Evento evento, DiaEvento dia, String nombre, String telefono) {
        ResultadoIntake r = intake.registrar(new SolicitudIntake(
                evento.getSlug(), nombre, telefono, null, List.of(dia.getFecha()),
                new SolicitudIntake.DatosConsentimiento(true, "2026-09-v1", "Autorizo",
                        "127.0.0.1", CanalOrigen.LANDING),
                null, null));
        assertThat(r.creado()).as("registro nuevo de " + nombre).isTrue();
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

    /** Lo unico doblado: la llamada a Graph. Las reglas de canal son las de produccion. */
    @TestConfiguration
    static class SinGraph {

        @Bean
        GatewayGrabador grabador() {
            return new GatewayGrabador();
        }

        @Bean
        @Primary
        WhatsAppGateway gatewayDoblado(GatewayGrabador grabador) {
            return grabador;
        }
    }
}
