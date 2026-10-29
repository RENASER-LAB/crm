package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.conversationclient.JsonContrato;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * T040 (FR-018): con {@code "eventos":"*"} el bot alcanza todos los eventos del CRM, también uno creado después
 * de arrancar, sin script ni reinicio. Una credencial con lista explícita sigue limitada a su lista.
 * H2 por defecto; PostgreSQL solo con {@code TEST_CRM_JDBC_URL} del puerto 15435 ({@link BaseAislada}).
 */
class CredencialEventosIT extends PruebaDeIntegracion {
    static final String BASE = "/api/integraciones/conversacion/v1";
    static final String TODOS = "credencial-ficticia-todos-los-eventos";
    static final String LISTA = "credencial-ficticia-lista-de-eventos";
    static final UUID CUENTA = UUID.fromString("0199aabc-0000-7000-8000-000000000201");
    static final UUID EVENTO_DE_LA_LISTA = UUID.fromString("0199aabc-0000-7000-8000-000000000202");
    static final UUID CONVERSACION = UUID.fromString("0199aabc-0000-7000-8000-000000000203");
    static final String SCOPES = "[\"crm:operations\",\"crm:operations:read\",\"crm:knowledge:read\",\"crm:capture\"]";

    @Autowired ObjectMapper json;
    @Autowired JsonContrato contrato;

    @DynamicPropertySource
    static void configurar(DynamicPropertyRegistry r) {
        r.add("renaser.conversacion.integracion.habilitada", () -> "true");
        // Las atribuciones (c:…) solo se resuelven con el bot de campañas encendido, como en producción.
        r.add("renaser.campanas.bot", () -> "true");
        r.add("renaser.conversacion.integracion.credenciales", () -> """
                [{"token_sha256":"%s","ambito":"renaser-prueba-todos","cuentas":["%s"],"eventos":"*","scopes":%s},
                 {"token_sha256":"%s","ambito":"renaser-prueba-lista","cuentas":["%s"],"eventos":["%s"],"scopes":%s}]
                """.formatted(BaseConversacionUS4.sha(TODOS), CUENTA, SCOPES,
                BaseConversacionUS4.sha(LISTA), CUENTA, EVENTO_DE_LA_LISTA, SCOPES));
        BaseAislada.configurar(r);
    }

    /** Un evento creado ahora, con la aplicación ya arrancada y la caché de eventos ya leída. */
    Evento eventoNuevo(String slug) {
        Evento e = new Evento(Uuid7.nuevo(), slug, "Evento ficticio " + slug, "Sede de prueba", -16.4, -71.5, 15, 10,
                zona.getId(), reloj.instant());
        e.actualizarGeneral(e.getNombre(), null, true);
        e.permitirInscripcionPorWhatsApp(true);
        return eventos.save(e);
    }

    ObjectNode inscribir(UUID evento, UUID dia, String telefono) {
        ObjectNode n = json.createObjectNode();
        n.put("operation_id", Uuid7.nuevo().toString());
        ObjectNode s = n.putObject("subject_ref");
        s.put("account_id", CUENTA.toString()).put("interlocutor", telefono).put("conversation_id", CONVERSACION.toString())
                .put("message_id", Uuid7.nuevo().toString()).put("provider_message_id", "wamid.ficticio." + Uuid7.nuevo())
                .put("occurred_at", Instant.now().toString()).put("evidence_hash", "a".repeat(64));
        n.put("request_evidence", "Sí, acepto la inscripción y su consentimiento");
        n.put("expires_at", Instant.now().plusSeconds(300).toString());
        n.put("correlation_id", Uuid7.nuevo().toString());
        ObjectNode op = n.putObject("operation").put("type", "INSCRIBIR").put("nombre", "Rosa Ficticia")
                .put("evento_id", evento.toString());
        op.putArray("dias").add(dia.toString());
        op.putObject("consentimiento").put("texto", "Autorizo la entrada y los recordatorios de esta sesión.")
                .put("version", "ensayo-v1").put("occurred_at", s.path("occurred_at").asString()).put("origen", "WHATSAPP")
                .put("message_id", s.path("message_id").asString());
        return n;
    }

    ResultActions aplicar(String token, ObjectNode n) throws Exception {
        return mvc.perform(post(BASE + "/operaciones").header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", n.path("operation_id").asString())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(n)));
    }

    List<String> entidadesDelFeed(String token) throws Exception {
        List<String> entidades = new ArrayList<>();
        String cursor = null;
        while (true) {
            var peticion = get(BASE + "/publicaciones").header("Authorization", "Bearer " + token)
                    .param("account_id", CUENTA.toString()).param("limit", "100");
            if (cursor != null) peticion.param("cursor", cursor);
            JsonNode pagina = json.readTree(mvc.perform(peticion).andExpect(status().isOk()).andReturn().getResponse()
                    .getContentAsString());
            if (pagina.path("items").isEmpty()) return entidades;
            pagina.path("items").forEach(i -> entidades.add(i.path("external_entity").asString()));
            cursor = pagina.path("next_cursor").asString();
        }
    }

    @Test
    void conAsteriscoUnEventoCreadoDespuesDeArrancarSeInscribeYSePublicaSinReiniciar() throws Exception {
        // La caché de eventos ya se leyó (feed vacío) antes de que existiera el evento.
        assertThat(entidadesDelFeed(TODOS)).doesNotContain("evento:" + EVENTO_DE_LA_LISTA);
        Evento nuevo = eventoNuevo("credencial-todos");
        UUID dia = crearDiaFuturo(nuevo).getId();
        JsonNode r = json.readTree(aplicar(TODOS, inscribir(nuevo.getId(), dia, "51999990201"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(r.path("estado").asString()).isEqualTo("APLICADA");
        assertThat(jdbc.sql("select count(*) from crm.asistente where evento_id = ?").param(nuevo.getId())
                .query(Long.class).single()).isEqualTo(1);
        // Reconocer un evento que no estaba en la caché la renueva: el feed ya lo publica.
        assertThat(entidadesDelFeed(TODOS)).contains("evento:" + nuevo.getId());
        assertThat(entidadesDelFeed(LISTA)).doesNotContain("evento:" + nuevo.getId());
    }

    /** El {@code (c:…)} de una campaña activa del evento, informado por el bot como sobre v1. */
    ObjectNode atribucion(String telefono, String codigo) {
        UUID id = Uuid7.nuevo();
        ObjectNode d = json.createObjectNode();
        d.putObject("subject_ref").put("account_id", CUENTA.toString()).put("interlocutor", telefono)
                .put("conversation_id", CONVERSACION.toString()).put("message_id", Uuid7.nuevo().toString())
                .put("provider_message_id", "wamid.ficticio." + Uuid7.nuevo()).put("occurred_at", Instant.now().toString())
                .put("evidence_hash", "a".repeat(64));
        d.put("atribucion_id", id.toString()).put("codigo", codigo).put("canal", "WHATSAPP");
        ObjectNode n = json.createObjectNode();
        n.put("schema_version", 1).put("event_id", Uuid7.nuevo().toString()).put("type", "atribucion.campana")
                .put("origin", "conversation-service").put("occurred_at", Instant.now().toString())
                .put("ambito", "renaser-prueba-todos").put("entity_type", "atribucion").put("entity_id", id.toString())
                .put("entity_version", 1).put("correlation_id", Uuid7.nuevo().toString());
        n.set("payload", d);
        n.put("payload_hash", contrato.hashExacto(d));
        return n;
    }

    @Test
    void conAsteriscoElEnlaceDeUnEventoRecienCreadoSeAtribuyeSinEsperarLaCache() throws Exception {
        // La caché de eventos ya se leyó antes de que existiera el evento (antes: RECHAZADO evento_no_autorizado
        // durante 30 s y nunca se reintentaba).
        assertThat(entidadesDelFeed(TODOS)).isNotNull();
        Evento nuevo = eventoNuevo("credencial-atribucion");
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("""
                insert into crm.campana (id, evento_id, dia_evento_id, nombre, codigo, estado, ruta_activa, creado_por, creado_en, actualizado_en)
                values (?, ?, ?, 'Campaña ficticia', '5h8j2kwe', 'ACTIVA', false, 'prueba', ?, ?)
                """).params(Uuid7.nuevo(), nuevo.getId(), crearDiaFuturo(nuevo).getId(), ahora, ahora).update();
        ObjectNode n = atribucion("51999990203", "5h8j2kwe");
        JsonNode r = json.readTree(mvc.perform(post(BASE + "/atribuciones").header("Authorization", "Bearer " + TODOS)
                        .header("Idempotency-Key", n.path("event_id").asString())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(n)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(r.path("estado").asString()).isEqualTo("APLICADO");
        assertThat(jdbc.sql("select estado from crm.conversacion_atribucion where evento_id = ?").param(nuevo.getId())
                .query(String.class).single()).isEqualTo("APLICADO");
    }

    @Test
    void conListaExplicitaUnEventoFueraDeLaListaSigueSinAutorizacion() throws Exception {
        Evento nuevo = eventoNuevo("credencial-lista");
        UUID dia = crearDiaFuturo(nuevo).getId();
        aplicar(LISTA, inscribir(nuevo.getId(), dia, "51999990202")).andExpect(status().isForbidden());
        assertThat(jdbc.sql("select count(*) from crm.asistente").query(Long.class).single()).isZero();
    }
}
