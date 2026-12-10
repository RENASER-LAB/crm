package com.renaser.crm.renaser_crm.difusiones.aplicacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.conversationclient.JsonContrato;
import com.renaser.crm.renaser_crm.difusiones.PruebasDeDifusion;
import com.renaser.crm.renaser_crm.difusiones.PruebasDeDifusion.PlantillasFalsas;
import com.renaser.crm.renaser_crm.difusiones.aplicacion.ArmarPublico.Fuentes;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.ports.PlantillasAprobadas.Aprobada;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * FR-015 y FR-018 (spec 046): el bot informa «Sí, inscribirme» o «Ahora no» a una difusión con invitacion_evento con el mismo
 * aviso {@code interes.respuesta} de las invitaciones; el CRM lo anota en el envío y la difusión suma «respondieron».
 */
@Import(PruebasDeDifusion.class)
@TestPropertySource(properties = {"renaser.difusiones.habilitado=true", "renaser.difusiones.intervalo-ms=3600000"})
class DifusionRespuestaIT extends PruebaDeIntegracion {

    static final String BASE = "/api/integraciones/conversacion/v1";
    static final String TOKEN = "credencial-ficticia-difusion";
    static final UUID CUENTA = UUID.fromString("0199aabc-0000-7000-8000-000000000401");
    static final UUID CONVERSACION = UUID.fromString("0199aabc-0000-7000-8000-000000000403");
    static final UUID PARAISO = UUID.fromString("0192a000-0000-7000-8000-000000000001");

    @Autowired ObjectMapper json;
    @Autowired JsonContrato contrato;
    @Autowired ImportarLista importar;
    @Autowired ConfirmarDifusion confirmar;
    @Autowired PlantillasFalsas plantillas;

    @DynamicPropertySource
    static void configurar(DynamicPropertyRegistry r) {
        r.add("renaser.conversacion.integracion.habilitada", () -> "true");
        r.add("renaser.conversacion.integracion.credenciales", () -> """
                [{"token_sha256":"%s","ambito":"renaser-prueba-difusion","cuentas":["%s"],"eventos":"*",
                  "scopes":["crm:capture","crm:capture:read"]}]
                """.formatted(JsonContrato.sha256(TOKEN), CUENTA));
    }

    @BeforeEach
    void preparar() {
        plantillas.aprobadas.clear();
        plantillas.aprobadas.add(new Aprobada("invitacion_evento", "es", "MARKETING", "Hola {{1}}", 3, List.of()));
        plantillas.aprobadas.add(new Aprobada("taller_abierto", "es", "MARKETING", "Hola {{1}}", 1, List.of()));
    }

    /** Una difusión de una persona (+51987654321); con evento si {@code conEvento}. @return {id de la difusión, id del envío} */
    UUID[] difusion(boolean conEvento) {
        UUID lista = importar.importar(PARAISO, "L", "l.csv", "telefono,acepto\n987654321,sí\n".getBytes(StandardCharsets.UTF_8), false, "CONSOLA").listaId();
        UUID eventoId = null;
        if (conEvento) {
            Evento e = crearEvento("evento-r", 15, 6);
            crearDia(e, LocalDate.now(zona).plusDays(4), LocalTime.of(18, 0), LocalTime.of(21, 0));
            Timestamp ahora = Timestamp.from(Instant.now());
            jdbc.sql("insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en, acceso) values (?, ?, 'c', 'cod-r', 'ACTIVA', 'p', ?, ?, 'GRATIS')")
                    .params(UUID.randomUUID(), e.getId(), ahora, ahora).update();
            eventoId = e.getId();
        }
        var pedido = new PedidoDeDifusion(PARAISO, CUENTA, conEvento ? "invitacion_evento" : "taller_abierto", "es",
                Map.of("1", "{nombre}"), "hola", new Fuentes(List.of(lista), false), eventoId);
        UUID id = confirmar.confirmar(pedido, "k-" + conEvento, "CONSOLA").id();
        return new UUID[] {id, jdbc.sql("select id from crm.difusion_envio where difusion_id = ?").param(id).query(UUID.class).single()};
    }

    ObjectNode sobre(UUID mensaje, String respuesta, String telefono, int version) {
        ObjectNode d = json.createObjectNode();
        d.putObject("subject_ref").put("account_id", CUENTA.toString()).put("interlocutor", telefono)
                .put("conversation_id", CONVERSACION.toString()).put("message_id", Uuid7.nuevo().toString())
                .put("provider_message_id", "wamid.ficticio." + Uuid7.nuevo()).put("occurred_at", Instant.now().toString())
                .put("evidence_hash", "a".repeat(64));
        d.put("interes_mensaje_id", mensaje.toString()).put("respuesta", respuesta);
        ObjectNode n = json.createObjectNode();
        n.put("schema_version", 1).put("event_id", Uuid7.nuevo().toString()).put("type", "interes.respuesta")
                .put("origin", "conversation-service").put("occurred_at", Instant.now().toString())
                .put("ambito", "renaser-prueba-difusion").put("entity_type", "interes_mensaje")
                .put("entity_id", mensaje.toString()).put("entity_version", version).put("correlation_id", Uuid7.nuevo().toString());
        n.set("payload", d);
        n.put("payload_hash", contrato.hashExacto(d));
        return n;
    }

    ResultActions enviar(ObjectNode n) throws Exception {
        return mvc.perform(post(BASE + "/interes-respuestas").header("Authorization", "Bearer " + TOKEN)
                .header("Idempotency-Key", n.path("event_id").asString())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(n)));
    }

    String respondio(UUID envio) {
        return jdbc.sql("select coalesce(respondio, '-') from crm.difusion_envio where id = ?").param(envio).query(String.class).single();
    }

    @Test
    @DisplayName("un INTERES_SI a una difusión con evento marca respondio=SI y el GET devuelve respondieron=1")
    void elSiSeAnotaYSeSuma() throws Exception {
        UUID[] d = difusion(true);

        JsonNode r = json.readTree(enviar(sobre(d[1], "SI", "51987654321", 1)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        assertThat(r.path("estado").asString()).isEqualTo("APLICADO");
        assertThat(r.has("reason")).isFalse();
        assertThat(respondio(d[1])).isEqualTo("SI");
        assertThat(jdbc.sql("select count(*) from crm.interes_mensaje").query(Long.class).single()).isZero();
        mvc.perform(get("/api/admin/difusiones/" + d[0])).andExpect(status().isOk()).andExpect(jsonPath("$.respondieron").value(1));
    }

    @Test
    @DisplayName("gana la versión más alta, y la respuesta de otro celular se ignora")
    void versionYCelular() throws Exception {
        UUID[] d = difusion(true);
        enviar(sobre(d[1], "SI", "51987654321", 2)).andExpect(status().isOk());
        JsonNode viejo = json.readTree(enviar(sobre(d[1], "NO", "51987654321", 1)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(viejo.path("reason").asString()).isEqualTo("ignorado");
        assertThat(respondio(d[1])).isEqualTo("SI");
        enviar(sobre(d[1], "NO", "51987654321", 3)).andExpect(status().isOk());
        assertThat(respondio(d[1])).isEqualTo("NO");

        JsonNode otro = json.readTree(enviar(sobre(d[1], "SI", "51999000222", 9)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(otro.path("reason").asString()).isEqualTo("ignorado");
        assertThat(respondio(d[1])).isEqualTo("NO");
    }

    @Test
    @DisplayName("una difusión sin evento no tiene botón ligado: un aviso se ignora y respondieron sale null, no 0")
    void sinEventoNoHayRespuesta() throws Exception {
        UUID[] d = difusion(false);

        JsonNode r = json.readTree(enviar(sobre(d[1], "SI", "51987654321", 1)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        assertThat(r.path("reason").asString()).isEqualTo("ignorado");
        assertThat(respondio(d[1])).isEqualTo("-");
        mvc.perform(get("/api/admin/difusiones/" + d[0])).andExpect(jsonPath("$.respondieron").value((Object) null));
    }
}
