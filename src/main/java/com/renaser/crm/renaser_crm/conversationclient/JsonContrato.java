package com.renaser.crm.renaser_crm.conversationclient;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

@Component
public class JsonContrato {
    public final ObjectMapper json = JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build();

    public JsonNode leer(byte[] cuerpo) {
        if (cuerpo.length > 1024 * 1024) throw new ErrorIntegracion(422, "cuerpo_fuera_de_limite");
        try {
            JsonNode n = json.readTree(cuerpo);
            if (n == null || !n.isObject()) throw new ErrorIntegracion(422, "contrato_invalido");
            return n;
        } catch (ErrorIntegracion e) { throw e; }
        catch (RuntimeException e) { throw new ErrorIntegracion(422, "json_invalido"); }
    }

    public void campos(JsonNode n, Set<String> requeridos, Set<String> opcionales) {
        if (!n.isObject() || !n.propertyNames().containsAll(requeridos)
                || n.propertyNames().stream().anyMatch(k -> !requeridos.contains(k) && !opcionales.contains(k))) {
            throw new ErrorIntegracion(422, "contrato_invalido");
        }
    }

    public String texto(JsonNode n, String campo, int max) {
        JsonNode valor = n.path(campo);
        if (!valor.isString() || valor.asString().isBlank()
                || valor.asString().codePointCount(0, valor.asString().length()) > max) {
            throw new ErrorIntegracion(422, "contrato_invalido");
        }
        return valor.asString();
    }

    public UUID id(JsonNode n, String campo, boolean v7) {
        try {
            String raw = texto(n, campo, 36);
            UUID id = UUID.fromString(raw);
            if (raw.length() != 36 || (v7 && (id.version() != 7 || id.variant() != 2))) {
                throw new IllegalArgumentException();
            }
            return id;
        } catch (IllegalArgumentException e) { throw new ErrorIntegracion(422, "identificador_invalido"); }
    }

    public Instant fecha(JsonNode n, String campo) {
        try {
            var d = OffsetDateTime.parse(texto(n, campo, 64));
            if (d.getOffset().getTotalSeconds() != 0) throw new IllegalArgumentException();
            return d.toInstant();
        } catch (java.time.DateTimeException | IllegalArgumentException e) {
            throw new ErrorIntegracion(422, "fecha_utc_requerida");
        }
    }

    public long revision(JsonNode n, String campo) {
        JsonNode v = n.path(campo);
        if (!v.isIntegralNumber() || !v.canConvertToLong() || v.asLong() < 1) {
            throw new ErrorIntegracion(422, "revision_invalida");
        }
        return v.asLong();
    }

    public List<UUID> dias(JsonNode n) {
        JsonNode a = n.path("dias");
        if (!a.isArray() || a.isEmpty() || a.size() > 100) throw new ErrorIntegracion(422, "dias_invalidos");
        List<UUID> ids = a.valueStream().map(d -> id(json.createObjectNode().set("id", d), "id", false)).toList();
        if (Set.copyOf(ids).size() != ids.size()) throw new ErrorIntegracion(422, "dias_duplicados");
        return ids;
    }

    public void sujeto(JsonNode n) {
        campos(n, Set.of("account_id", "interlocutor", "conversation_id", "message_id", "provider_message_id",
                "occurred_at", "evidence_hash"), Set.of());
        for (String k : List.of("account_id", "conversation_id", "message_id")) id(n, k, true);
        if (!texto(n, "interlocutor", 20).matches("[0-9]{5,20}")) throw new ErrorIntegracion(422, "sujeto_invalido");
        if (!texto(n, "evidence_hash", 64).matches("[a-f0-9]{64}")) throw new ErrorIntegracion(422, "evidencia_invalida");
        texto(n, "provider_message_id", 4096);
        Instant fecha = fecha(n, "occurred_at");
        if (fecha.isAfter(Instant.now().plusSeconds(60))) throw new ErrorIntegracion(422, "evidencia_futura");
    }

    public String hash(JsonNode n) { return sha256(json.writeValueAsString(canonico(n, false))); }

    /**
     * Hash del {@code payload} de un sobre v1 tal como lo calcula el servicio de conversación:
     * claves ordenadas, sin espacios, UTF-8 sin escapar y <b>conservando los nulos</b>
     * ({@code json.dumps(sort_keys=True, separators=(",", ":"), ensure_ascii=False)}).
     */
    public String hashExacto(JsonNode n) { return sha256(json.writeValueAsString(canonico(n, true))); }

    private JsonNode canonico(JsonNode n, boolean nulos) {
        if (n.isObject()) {
            var r = json.createObjectNode();
            n.propertyNames().stream().sorted().filter(k -> nulos || !n.get(k).isNull())
                    .forEach(k -> r.set(k, canonico(n.get(k), nulos)));
            return r;
        }
        if (n.isArray()) {
            var r = json.createArrayNode();
            n.forEach(v -> r.add(canonico(v, nulos)));
            return r;
        }
        return n;
    }

    /**
     * Sobre de integración v1 común a observaciones y proyecciones. El receptor valida después su
     * {@code type}, {@code entity_type} y {@code payload}. Devuelve el {@code event_id}, que es
     * también la clave de idempotencia.
     */
    public UUID sobre(JsonNode n, String ambito, String clave) {
        campos(n, Set.of("schema_version", "event_id", "type", "origin", "occurred_at", "ambito", "entity_type",
                "entity_id", "entity_version", "correlation_id", "payload", "payload_hash"), Set.of());
        JsonNode version = n.path("schema_version");
        if (!version.isIntegralNumber() || version.asLong() != 1) throw new ErrorIntegracion(422, "schema_version_no_admitida");
        UUID evento = id(n, "event_id", true);
        id(n, "entity_id", true); id(n, "correlation_id", true);
        texto(n, "type", 4096); texto(n, "entity_type", 4096); revision(n, "entity_version");
        // El origen evita ecos: el CRM no reaplica lo que él mismo publicó.
        if (!texto(n, "origin", 4096).equals("conversation-service")) throw new ErrorIntegracion(422, "origen_no_admitido");
        if (!texto(n, "ambito", 4096).equals(ambito)) throw new ErrorIntegracion(403, "ambito_no_autorizado");
        if (fecha(n, "occurred_at").isAfter(Instant.now().plusSeconds(60))) throw new ErrorIntegracion(422, "evidencia_futura");
        if (!n.path("payload").isObject()) throw new ErrorIntegracion(422, "contrato_invalido");
        if (!texto(n, "payload_hash", 64).matches("[a-f0-9]{64}")
                || !hashExacto(n.path("payload")).equals(n.path("payload_hash").asString())) {
            throw new ErrorIntegracion(422, "payload_hash_invalido");
        }
        if (!evento.toString().equals(clave)) throw new ErrorIntegracion(409, "clave_evento_incoherente");
        return evento;
    }

    /** Teléfono E.164 del interlocutor atestado por el canal (solo dígitos en el contrato). */
    public String telefono(JsonNode n, String campo) {
        String digitos = texto(n, campo, 20);
        if (!digitos.matches("[0-9]{5,20}")) throw new ErrorIntegracion(422, "sujeto_invalido");
        return "+" + digitos;
    }

    /**
     * Id público del contacto: el mismo UUIDv3 que {@code api.IndiceContactos.idDe}. Se repite la
     * fórmula porque {@code api} ya depende de este módulo; {@code ObservacionesConversacionIT}
     * comprueba que ambas coinciden. Opaco: no se interpreta ni se convierte en UUIDv7.
     */
    public static UUID contactoPublico(String telefono) {
        return UUID.nameUUIDFromBytes(("renaser-contacto:" + telefono).getBytes(StandardCharsets.UTF_8));
    }

    public static String sha256(String s) {
        return sha256(s.getBytes(StandardCharsets.UTF_8));
    }

    public static String sha256(byte[] datos) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(datos));
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    public static OffsetDateTime jdbcFecha(Instant instante) {
        return instante.atOffset(java.time.ZoneOffset.UTC);
    }
}
