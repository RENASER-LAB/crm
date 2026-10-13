package com.renaser.crm.renaser_crm.conversationclient;

import com.renaser.crm.renaser_crm.consent.SupresionGlobalRepository;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Proyección auditada de hechos de la conversación hacia el CRM: estado de atención, tareas,
 * notas, etiquetas y señales de interés del bot.
 *
 * <p><b>Reflejo, no dueño.</b> Se guarda aparte ({@code conversacion_proyeccion}) y con contrato
 * estricto: no trae nombre, ciudad ni temperatura, y no escribe en la ficha, en
 * {@code interesado}, en las etiquetas/notas del equipo ni en el chat heredado
 * ({@code conversacion}/{@code mensaje}). El dueño de la conversación sigue siendo el servicio
 * nuevo; el de la ficha y el interés comercial, el CRM.
 *
 * <p>Idempotente por {@code event_id} y ordenada por {@code entity_version}: deduplicación,
 * cambio y resultado se confirman en la misma transacción. Una versión vieja no pisa la nueva y
 * repetir la misma versión con el mismo contenido es un eco sin efecto.
 */
@Service
public class ProyeccionesConversacion {
    static final Set<String> COMUNES = Set.of("account_id", "conversation_id", "interlocutor");
    /** Campos de cada tipo de entidad, además de los comunes: requeridos y opcionales. */
    static final Map<String, Set<String>> REQUERIDOS = Map.of(
            "conversacion", Set.of("atencion"),
            "tarea", Set.of("estado", "descripcion", "source_operation_id"),
            "nota", Set.of("texto"),
            "etiqueta", Set.of("etiqueta"),
            "senal_interes", Set.of("nivel", "evidencia"));
    static final Map<String, Set<String>> OPCIONALES = Map.of(
            "conversacion", Set.of("responsable", "ultimo_entrante_en", "ultimo_saliente_en", "resumen"),
            "tarea", Set.of("responsable", "vence_en"),
            "nota", Set.of(),
            "etiqueta", Set.of(),
            "senal_interes", Set.of("evento_id", "campana_id"));

    private final JdbcClient jdbc;
    private final JsonContrato c;
    private final CoordinacionCRM coordinacion;
    private final SupresionGlobalRepository supresiones;
    private final ObservacionesConversacion observaciones;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public ProyeccionesConversacion(JdbcClient jdbc, JsonContrato c, CoordinacionCRM coordinacion,
            SupresionGlobalRepository supresiones, ObservacionesConversacion observaciones, AuditoriaService auditoria, Clock reloj) {
        this.jdbc = jdbc; this.c = c; this.coordinacion = coordinacion; this.supresiones = supresiones;
        this.observaciones = observaciones; this.auditoria = auditoria; this.reloj = reloj;
    }

    private record Actual(long version, UUID conversacion, String telefono, String hash, long revision) { }

    @Transactional
    public JsonNode proyectar(IntegracionCredenciales.Permiso p, JsonNode n, String clave) {
        UUID evento = c.sobre(n, p.ambito(), clave);
        String tipo = n.path("type").asString(), entidad = n.path("entity_type").asString();
        if (!REQUERIDOS.containsKey(entidad) || !Set.of("proyeccion.actualizada", "proyeccion.retirada").contains(tipo)) {
            throw new ErrorIntegracion(422, "sobre_no_admitido");
        }
        boolean retirada = tipo.equals("proyeccion.retirada");
        JsonNode d = n.path("payload");
        validar(p, entidad, retirada, d);
        UUID cuenta = c.id(d, "account_id", true); p.cuenta(cuenta);
        UUID conversacion = c.id(d, "conversation_id", true);
        String telefono = c.telefono(d, "interlocutor");
        UUID entidadId = c.id(n, "entity_id", true);
        long version = c.revision(n, "entity_version");

        coordinacion.bloquear(p.ambito());
        String hash = c.hash(n);
        var guardado = jdbc.sql("select request_hash, resultado_json, account_id from crm.conversacion_proyeccion_evento where ambito = ? and event_id = ?")
                .params(p.ambito(), evento).query((rs, i) -> {
                    if (!hash.equals(rs.getString("request_hash")) || !cuenta.equals(rs.getObject("account_id", UUID.class))) {
                        throw new ErrorIntegracion(409, "idempotencia_conflicto");
                    }
                    return c.json.readTree(rs.getString("resultado_json"));
                }).optional();
        if (guardado.isPresent()) return guardado.get();

        String payloadHash = n.path("payload_hash").asString();
        var actual = jdbc.sql("""
                select entity_version, conversation_id, telefono_normalizado, payload_hash, revision from crm.conversacion_proyeccion
                where ambito = ? and entity_type = ? and entity_id = ?
                """).params(p.ambito(), entidad, entidadId).query((rs, i) -> new Actual(rs.getLong(1), rs.getObject(2, UUID.class),
                        rs.getString(3), rs.getString(4), rs.getLong(5))).optional();
        ObjectNode r = c.json.createObjectNode().put("event_id", evento.toString());
        Instant ahora = reloj.instant();
        if (supresiones.existsByTelefonoNormalizado(telefono)) {
            resultado(r, "RECHAZADO", actual.map(Actual::revision).orElse(1L), "sujeto_suprimido");
        } else if (actual.isPresent() && (!actual.get().conversacion().equals(conversacion) || !actual.get().telefono().equals(telefono))) {
            resultado(r, "CONFLICTO", actual.get().revision(), "entidad_de_otro_sujeto");
        } else if (actual.isPresent() && version < actual.get().version()) {
            resultado(r, "RECHAZADO", actual.get().revision(), "version_antigua");
        } else if (actual.isPresent() && version == actual.get().version()) {
            if (payloadHash.equals(actual.get().hash())) resultado(r, "APLICADO", actual.get().revision(), "ya_aplicada");
            else resultado(r, "CONFLICTO", actual.get().revision(), "version_repetida_con_otro_contenido");
        } else if (actual.isEmpty()) {
            jdbc.sql("""
                    insert into crm.conversacion_proyeccion (ambito, entity_type, entity_id, entity_version, account_id, conversation_id,
                    telefono_normalizado, crm_contact_id, datos_json, payload_hash, retirada, event_id, revision, creado_en, actualizado_en)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?, ?)
                    """).params(p.ambito(), entidad, entidadId, version, cuenta, conversacion, telefono,
                            observaciones.contactoCrm(telefono).orElse(null), c.json.writeValueAsString(d), payloadHash, retirada,
                            evento, JsonContrato.jdbcFecha(ahora), JsonContrato.jdbcFecha(ahora)).update();
            r.put("estado", "APLICADO").put("revision", 1L);
        } else {
            jdbc.sql("""
                    update crm.conversacion_proyeccion set entity_version = ?, datos_json = ?, payload_hash = ?, retirada = ?, event_id = ?,
                    crm_contact_id = ?, revision = revision + 1, actualizado_en = ?
                    where ambito = ? and entity_type = ? and entity_id = ? and revision = ?
                    """).params(version, c.json.writeValueAsString(d), payloadHash, retirada, evento,
                            observaciones.contactoCrm(telefono).orElse(null), JsonContrato.jdbcFecha(ahora),
                            p.ambito(), entidad, entidadId, actual.get().revision()).update();
            r.put("estado", "APLICADO").put("revision", actual.get().revision() + 1);
        }
        jdbc.sql("""
                insert into crm.conversacion_proyeccion_evento (ambito, event_id, account_id, request_hash, entity_type, entity_id,
                entity_version, resultado_json, creado_en) values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """).params(p.ambito(), evento, cuenta, hash, entidad, entidadId, version, c.json.writeValueAsString(r),
                        JsonContrato.jdbcFecha(ahora)).update();
        auditoria.registrar(p.actor(), "CONVERSACION_PROYECCION", entidad.toUpperCase(java.util.Locale.ROOT), entidadId,
                r.path("estado").asString(), "event_id=" + evento + ";entity_version=" + version + ";type=" + tipo
                        + (r.hasNonNull("reason") ? ";reason=" + r.get("reason").asString() : "")
                        + ";correlation_id=" + n.path("correlation_id").asString());
        return r;
    }

    private void validar(IntegracionCredenciales.Permiso p, String entidad, boolean retirada, JsonNode d) {
        if (retirada) { c.campos(d, COMUNES, Set.of()); }
        else {
            var requeridos = new java.util.HashSet<>(COMUNES); requeridos.addAll(REQUERIDOS.get(entidad));
            c.campos(d, requeridos, OPCIONALES.get(entidad));
        }
        c.id(d, "account_id", true); c.id(d, "conversation_id", true); c.telefono(d, "interlocutor");
        if (retirada) return;
        switch (entidad) {
            case "conversacion" -> {
                enumerado(d, "atencion", Set.of("AUTOMATICA", "PENDIENTE_HUMANO", "TOMADA", "CERRADA"));
                if (d.hasNonNull("responsable")) c.texto(d, "responsable", 128);
                if (d.hasNonNull("ultimo_entrante_en")) c.fecha(d, "ultimo_entrante_en");
                if (d.hasNonNull("ultimo_saliente_en")) c.fecha(d, "ultimo_saliente_en");
                if (d.hasNonNull("resumen")) c.texto(d, "resumen", 4096);
            }
            case "tarea" -> {
                enumerado(d, "estado", Set.of("PENDIENTE", "ASIGNADA", "RESUELTA", "CANCELADA"));
                c.texto(d, "descripcion", 4096); c.id(d, "source_operation_id", true);
                if (d.hasNonNull("responsable")) c.texto(d, "responsable", 128);
                if (d.hasNonNull("vence_en")) c.fecha(d, "vence_en");
            }
            case "nota" -> c.texto(d, "texto", 2000);
            case "etiqueta" -> c.texto(d, "etiqueta", 64);
            case "senal_interes" -> {
                enumerado(d, "nivel", Set.of("BAJO", "MEDIO", "ALTO"));
                c.texto(d, "evidencia", 4096);
                if (d.hasNonNull("evento_id")) p.evento(c.id(d, "evento_id", false));
                if (d.hasNonNull("campana_id")) c.id(d, "campana_id", false);
            }
            default -> throw new ErrorIntegracion(422, "sobre_no_admitido");
        }
    }

    private void enumerado(JsonNode d, String campo, Set<String> valores) {
        if (!valores.contains(c.texto(d, campo, 32))) throw new ErrorIntegracion(422, "contrato_invalido");
    }

    private static void resultado(ObjectNode r, String estado, long revision, String razon) {
        r.put("estado", estado).put("revision", revision).put("reason", razon);
    }
}
