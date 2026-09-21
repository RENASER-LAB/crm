package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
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
import com.renaser.crm.renaser_crm.api.ConversacionConsultaService;
import com.renaser.crm.renaser_crm.api.dto.ConversacionDetalle;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.intake.IntakeService;
import com.renaser.crm.renaser_crm.intake.ResultadoIntake;
import com.renaser.crm.renaser_crm.intake.SolicitudIntake;
import com.renaser.crm.renaser_crm.shared.dto.CanalOrigen;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;
import com.renaser.crm.renaser_crm.shared.ports.WhatsAppGateway;
import com.renaser.crm.renaser_crm.whatsapp.MensajeriaSaliente;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.application.InboxProcesador;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.MetaSignatureVerifier;

/**
 * El historial que lee la consola en {@code /conversaciones}.
 *
 * <p>Existe porque ese historial mintió de tres formas a la vez y no se podía ver sin abrir psql:
 * las respuestas del bot salían pero no se guardaban, todas las plantillas se mostraban como
 * «PLANTILLA» y un envío que fallaba no aparecía en ninguna parte.
 *
 * <p>Corre con {@code renaser.canal.proveedor=meta} —las reglas de canal de producción, con
 * {@code PersistentChannelPolicy}— y sin el registro en memoria de {@code devsupport}, así que
 * resuelve el {@code DominioMessagingContextSource} real. Lo único doblado es la llamada a Graph.
 */
@PostgresDisponible
@Import(HistorialConversacionIT.SinGraph.class)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:postgresql://localhost:5434/renaser?currentSchema=crm",
        "spring.datasource.username=crm_app",
        "spring.datasource.password=crm_app",
        "spring.datasource.driver-class-name=org.postgresql.Driver",
        "renaser.canal.proveedor=meta",
        "renaser.meta.phone-number-id=1366089443247760",
        "renaser.meta.business-account-id=1895731004722615",
        "renaser.meta.token=el-gateway-esta-doblado",
        "renaser.meta.app-secret=secreto-de-historial",
        "renaser.meta.verify-token=verify-de-historial",
        "spring.autoconfigure.exclude=com.renaser.crm.renaser_crm.devsupport.P2StubAutoConfiguration",
        "renaser.agenda.envio-intervalo-ms=3600000",
        "renaser.agenda.inbox-intervalo-ms=3600000",
        "renaser.agenda.reaper-intervalo-ms=3600000"
})
class HistorialConversacionIT extends PruebaDeIntegracion {

    private static final String A_E164 = "+51987654321";
    private static final String A_META = "51987654321";
    private static final String B_E164 = "+51961234567";
    private static final String B_META = "51961234567";

    @Autowired private IntakeService intake;
    @Autowired private MetaSignatureVerifier verificador;
    @Autowired private InboxProcesador procesador;
    @Autowired private MensajeriaSaliente mensajeria;
    @Autowired private ConversacionConsultaService consultas;
    @Autowired private GatewayGrabador grabador;

    private Evento evento;
    private UUID idA;

    @BeforeEach
    void prepararEvento() {
        grabador.limpiar();
        evento = crearEvento("historial", 15, 8);
        DiaEvento dia = crearDiaFuturo(evento);
        idA = registrar(dia, "Ana Quispe", A_E164);
        registrar(dia, "Bruno Salas", B_E164);
        // Sin la plantilla aprobada en la tabla, el gate corta antes de llegar al camino
        // que estas pruebas quieren ejercitar.
        aprobar("confirmacion_registro");
    }

    @Test
    @DisplayName("la respuesta del bot queda guardada, no solo enviada")
    void laRespuestaDelBotSeGuarda() throws Exception {
        recibir(texto(A_META, "Hola, ya me registre"));
        procesador.procesarPendientes();

        List<ConversacionDetalle.Mensaje> hilo = hiloDe(A_E164);
        assertThat(hilo).extracting(ConversacionDetalle.Mensaje::direccion)
                .as("el entrante de la persona y la respuesta del bot, en ese orden")
                .containsExactly("ENTRANTE", "SALIENTE");

        ConversacionDetalle.Mensaje respuesta = hilo.get(1);
        assertThat(respuesta.texto()).isNotBlank();
        assertThat(respuesta.tipo()).isEqualTo("TEXTO");
        // ACEPTADO: Meta se hizo cargo. Decir «entregado» aqui seria inventar una entrega.
        assertThat(respuesta.estado()).isEqualTo("ACEPTADO");
        assertThat(respuesta.estadoLegible()).isEqualTo("Enviado");
    }

    @Test
    @DisplayName("una plantilla guarda su nombre y sus parametros, no PLANTILLA a secas")
    void laPlantillaConservaNombreYParametros() {
        mensajeria.enviar(PeticionEnvio.plantilla(idA, A_E164, "confirmacion_registro",
                List.of("Ana Quispe", "Evento historial"), OrigenEnvio.AGENDA));

        ConversacionDetalle.Mensaje m = hiloDe(A_E164).getFirst();
        assertThat(m.plantilla()).isEqualTo("confirmacion_registro");
        assertThat(m.etiqueta()).isEqualTo("Confirmación de registro");
        // El nombre de la plantilla NO es el id de un Flow: son cosas distintas y mezclarlas
        // dejaba la columna buena vacia.
        assertThat(m.flowId()).isNull();
        assertThat(m.params()).contains("Ana Quispe").contains("Evento historial");
    }

    @Test
    @DisplayName("sent, delivered y read mueven el estado del mismo mensaje sin duplicarlo")
    void losEstadosNoDuplicanElMensaje() throws Exception {
        mensajeria.enviar(PeticionEnvio.plantilla(idA, A_E164, "confirmacion_registro",
                List.of("Ana", "Evento"), OrigenEnvio.AGENDA));
        String wamid = jdbc.sql("select provider_message_id from crm.mensaje where direccion = 'SALIENTE'")
                .query(String.class).single();

        for (String estado : List.of("sent", "delivered", "read")) {
            recibir(estadoDe(wamid, A_META, estado));
        }
        procesador.procesarPendientes();

        assertThat(hiloDe(A_E164))
                .as("tres notificaciones sobre el mismo wamid, un solo mensaje en el hilo")
                .hasSize(1);
        assertThat(hiloDe(A_E164).getFirst().estado()).isEqualTo("READ");
        assertThat(hiloDe(A_E164).getFirst().estadoLegible()).isEqualTo("Leído");
    }

    @Test
    @DisplayName("un envio que el gate rechaza aparece en el hilo, con su motivo")
    void elRechazoQuedaVisibleConMotivo() {
        // encuesta_post_evento no existe en Meta: el gate la ve DESCONOCIDA y corta.
        mensajeria.enviar(PeticionEnvio.plantilla(idA, A_E164, "encuesta_post_evento",
                List.of("Ana", "Evento"), OrigenEnvio.AGENDA));

        ConversacionDetalle.Mensaje m = hiloDe(A_E164).getFirst();
        assertThat(m.estado()).isEqualTo("RECHAZADO");
        assertThat(m.estadoLegible()).isEqualTo("Rechazado");
        assertThat(m.motivo())
                .as("el motivo tecnico se conserva para poder diagnosticarlo")
                .contains("PLANTILLA_NO_APROBADA");
        assertThat(m.plantilla()).isEqualTo("encuesta_post_evento");
    }

    @Test
    @DisplayName("cada asistente tiene su hilo: los mensajes no se mezclan")
    void losHilosNoSeMezclan() throws Exception {
        recibir(texto(A_META, "pregunta de Ana"));
        recibir(texto(B_META, "pregunta de Bruno"));
        procesador.procesarPendientes();

        assertThat(hiloDe(A_E164)).extracting(ConversacionDetalle.Mensaje::texto)
                .anyMatch(t -> t != null && t.contains("Ana"))
                .noneMatch(t -> t != null && t.contains("Bruno"));
        assertThat(hiloDe(B_E164)).extracting(ConversacionDetalle.Mensaje::texto)
                .anyMatch(t -> t != null && t.contains("Bruno"))
                .noneMatch(t -> t != null && t.contains("Ana"));
    }

    @Test
    @DisplayName("la lista y el detalle cuentan lo mismo")
    void listaYDetalleCoinciden() throws Exception {
        recibir(texto(A_META, "Hola"));
        procesador.procesarPendientes();

        UUID id = conversacionDe(A_E164);
        var fila = consultas.listar(null, 0, 50).items().stream()
                .filter(c -> c.id().equals(id))
                .findFirst().orElseThrow();
        var detalle = consultas.detalle(id);

        assertThat(fila.nombre()).isEqualTo(detalle.nombre()).isEqualTo("Ana Quispe");
        assertThat(fila.ventanaAbierta()).isEqualTo(detalle.ventanaAbierta()).isTrue();
        // Lo ultimo del hilo es lo que la lista anuncia como ultimo mensaje.
        assertThat(fila.ultimoMensajeDireccion())
                .isEqualTo(detalle.mensajes().getLast().direccion());
    }

    // ------------------------------------------------------------------ utilidades

    private UUID registrar(DiaEvento dia, String nombre, String telefono) {
        ResultadoIntake r = intake.registrar(new SolicitudIntake(
                evento.getSlug(), nombre, telefono, null, List.of(dia.getFecha()),
                new SolicitudIntake.DatosConsentimiento(true, "2026-09-v1", "Autorizo",
                        "127.0.0.1", CanalOrigen.LANDING),
                null, null));
        return r.asistenteId();
    }

    /**
     * La clave de {@code crm.plantilla} es el nombre, y {@code PruebaDeIntegracion} no la limpia
     * entre pruebas: por eso el upsert y no un insert a secas.
     */
    private void aprobar(String plantilla) {
        jdbc.sql("insert into crm.plantilla (nombre, idioma, categoria, estado, actualizado_en) "
                        + "values (?, 'es', 'UTILITY', 'APROBADA', now()) "
                        + "on conflict (nombre) do update set estado = 'APROBADA'")
                .param(plantilla).update();
    }

    private UUID conversacionDe(String telefonoE164) {
        return jdbc.sql("select id from crm.conversacion where telefono_normalizado = ?")
                .param(telefonoE164).query(UUID.class).single();
    }

    private List<ConversacionDetalle.Mensaje> hiloDe(String telefonoE164) {
        return consultas.detalle(conversacionDe(telefonoE164)).mensajes();
    }

    private void recibir(byte[] cuerpo) throws Exception {
        mvc.perform(post("/webhooks/whatsapp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Hub-Signature-256",
                                verificador.cabeceraPara(cuerpo, "secreto-de-historial"))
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
        return envoltorio(interior);
    }

    private static byte[] estadoDe(String wamid, String destinatario, String estado) {
        String interior = """
                "statuses": [{
                  "id": "%s", "status": "%s", "timestamp": "%s", "recipient_id": "%s"
                }]""".formatted(wamid, estado,
                java.time.Instant.now().getEpochSecond(), destinatario);
        return envoltorio(interior);
    }

    private static byte[] envoltorio(String interior) {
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
