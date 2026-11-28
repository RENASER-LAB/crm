package com.renaser.crm.renaser_crm.integracion;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.conversationclient.JsonContrato;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Base común de observaciones, publicaciones y proyecciones (US4). La configuración vive aquí para
 * que las tres suites compartan un único contexto Spring (la base ficticia admite pocas conexiones).
 * H2 por defecto; PostgreSQL solo con {@code TEST_CRM_JDBC_URL} del puerto 15435 ({@link BaseAislada}).
 */
abstract class BaseConversacionUS4 extends PruebaDeIntegracion {
    static final String BASE = "/api/integraciones/conversacion/v1";
    static final String AMBITO = "renaser-prueba-us4";
    static final String TOKEN = "credencial-ficticia-us4-2026";
    /** Solo lectura de observaciones y conocimiento: no puede escribir. */
    static final String TOKEN_LECTURA = "credencial-ficticia-us4-lectura";
    static final UUID CUENTA = UUID.fromString("0199aabc-0000-7000-8000-000000000101");
    static final UUID EVENTO = UUID.fromString("0199aabc-0000-7000-8000-000000000102");
    static final UUID CONVERSACION = UUID.fromString("0199aabc-0000-7000-8000-000000000103");
    @Autowired ObjectMapper json;
    @Autowired JsonContrato contrato;

    @DynamicPropertySource
    static void configurarUS4(DynamicPropertyRegistry r) throws Exception {
        r.add("renaser.conversacion.integracion.habilitada", () -> "true");
        // Las atribuciones (c:…) resuelven el código con OrigenDelContacto, que respeta este interruptor.
        r.add("renaser.campanas.bot", () -> "true");
        r.add("renaser.conversacion.integracion.credenciales", () -> """
                [{"token_sha256":"%s","ambito":"%s","cuentas":["%s"],"eventos":["%s"],
                  "scopes":["crm:capture","crm:capture:read","crm:knowledge:read","crm:projection","crm:material:read","crm:agenda:write","crm:agente:write"]},
                 {"token_sha256":"%s","ambito":"%s","cuentas":["%s"],"eventos":["%s"],
                  "scopes":["crm:capture:read","crm:knowledge:read"]}]
                """.formatted(sha(TOKEN), AMBITO, CUENTA, EVENTO, sha(TOKEN_LECTURA), AMBITO, CUENTA, EVENTO));
        BaseAislada.configurar(r);
    }

    static String sha(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    ObjectNode sujeto(String telefono, Instant cuando) {
        ObjectNode n = json.createObjectNode();
        n.put("account_id", CUENTA.toString());
        n.put("interlocutor", telefono);
        n.put("conversation_id", CONVERSACION.toString());
        n.put("message_id", Uuid7.nuevo().toString());
        n.put("provider_message_id", "wamid.ficticio." + Uuid7.nuevo());
        n.put("occurred_at", cuando.toString());
        n.put("evidence_hash", "a".repeat(64));
        return n;
    }

    /** Sobre v1 con el hash del payload calculado como el servicio de conversación. */
    ObjectNode sobre(String tipo, String entidad, UUID entidadId, long version, ObjectNode payload) {
        ObjectNode n = json.createObjectNode();
        n.put("schema_version", 1);
        n.put("event_id", Uuid7.nuevo().toString());
        n.put("type", tipo);
        n.put("origin", "conversation-service");
        n.put("occurred_at", Instant.now().toString());
        n.put("ambito", AMBITO);
        n.put("entity_type", entidad);
        n.put("entity_id", entidadId.toString());
        n.put("entity_version", version);
        n.put("correlation_id", Uuid7.nuevo().toString());
        n.set("payload", payload);
        n.put("payload_hash", contrato.hashExacto(payload));
        return n;
    }

    /** Tras tocar el payload en una prueba, el hash vuelve a corresponder. */
    ObjectNode rehash(ObjectNode n) {
        n.put("payload_hash", contrato.hashExacto(n.path("payload")));
        return n;
    }

    ResultActions enviar(String ruta, ObjectNode n, String token) throws Exception {
        var peticion = post(BASE + ruta).header("Idempotency-Key", n.path("event_id").asString())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(n));
        if (token != null) peticion.header("Authorization", "Bearer " + token);
        return mvc.perform(peticion);
    }
}
