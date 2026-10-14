package com.renaser.crm.renaser_crm.conversationclient;

import com.renaser.crm.renaser_crm.consent.SupresionGlobalRepository;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.CaptacionRedesSink;
import com.renaser.crm.renaser_crm.shared.ports.InteresadosSink;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Observaciones captadas en la conversación (nombre, ciudad, interés del interlocutor).
 *
 * <p><b>Una transacción.</b> Deduplicación por {@code event_id}, decisión, cambio del dato y
 * resultado se confirman juntos: si falla cualquiera, no queda nada. Por eso no se usa
 * {@code Interesados.registrar}, que abre su propia transacción y se traga los errores.
 *
 * <p><b>Quién manda.</b> El CRM decide. Por teléfono y campo guarda el valor vigente, su origen
 * (CRM o CONVERSACION), desde cuándo vale y su versión:
 * <ul>
 *   <li>Una corrección del equipo solo la reemplaza una observación posterior que declare haber
 *       visto esa versión ({@code version_base_crm}); si no, CONFLICTO y no se pisa.</li>
 *   <li>Una observación más antigua que el valor vigente no lo cambia (RECHAZADO).</li>
 *   <li>Un dato ambiguo, de un tercero o sin respaldo en la evidencia no se aplica.</li>
 * </ul>
 * Lo aplicado llega a la ficha por {@code CaptacionRedesSink} ({@code contactos.CaptacionEnContactos}):
 * la red (Facebook, Instagram o TikTok) deja un interesado REDES con su etiqueta, el nombre va a ese
 * interesado y la ciudad queda como etiqueta. Al asistente no se le toca la ficha.
 */
@Service
public class ObservacionesConversacion {
    static final Set<String> CAMPOS = Set.of("nombre", "ciudad", "interes");
    /** Por debajo de esto el dato va a revisión humana, no a la ficha. */
    static final double CONFIANZA_MINIMA = 0.7;
    /** Referentes que delatan a un tercero o una referencia sin resolver («mi hermana vive en…»). */
    private static final Pattern TERCERO = Pattern.compile(
            "\\b(ella|él|ellos|ellas|eso|esa|allí|alli|ahí|ahi|aquí|aqui|hermana|hermano|amigo|amiga|"
                    + "mamá|papá|madre|padre|hijo|hija|esposo|esposa|novio|novia|tío|tía|"
                    + "primo|prima|abuelo|abuela|su|sus|suyo|suya)\\b",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS);

    private final JdbcClient jdbc;
    private final JsonContrato c;
    private final CoordinacionCRM coordinacion;
    private final SupresionGlobalRepository supresiones;
    private final AuditoriaService auditoria;
    private final Clock reloj;
    private final InteresadosSink interesados;
    private final CaptacionRedesSink captados;

    /** La red tal como la nombra la captación («insta», «fb», «tik tok»…), o null si no es una red. */
    static String red(String valor) {
        String v = valor.toLowerCase(Locale.ROOT).replace(" ", "");
        if (v.startsWith("insta") || v.startsWith("intagram")) return "instagram";
        if (v.startsWith("face") || v.equals("fb")) return "facebook";
        if (v.startsWith("tiktok") || v.startsWith("tiktoc")) return "tiktok";
        return null;
    }

    public ObservacionesConversacion(JdbcClient jdbc, JsonContrato c, CoordinacionCRM coordinacion,
            SupresionGlobalRepository supresiones, AuditoriaService auditoria, Clock reloj,
            InteresadosSink interesados, CaptacionRedesSink captados) {
        this.jdbc = jdbc; this.c = c; this.coordinacion = coordinacion;
        this.supresiones = supresiones; this.auditoria = auditoria; this.reloj = reloj;
        this.interesados = interesados; this.captados = captados;
    }

    /** Dato vigente de un campo. */
    public record Dato(String valor, String origen, Instant vigenteDesde, long revision) { }

    @Transactional
    public JsonNode registrar(IntegracionCredenciales.Permiso p, JsonNode n, String clave) {
        UUID evento = c.sobre(n, p.ambito(), clave);
        if (!n.path("type").asString().equals("observacion.captada") || !n.path("entity_type").asString().equals("observacion")) {
            throw new ErrorIntegracion(422, "sobre_no_admitido");
        }
        JsonNode d = n.path("payload");
        c.campos(d, Set.of("subject_ref", "observacion_id", "sujeto", "campo", "valor", "evidencia", "confianza"),
                Set.of("version_base_crm"));
        JsonNode s = d.path("subject_ref"); c.sujeto(s);
        UUID cuenta = c.id(s, "account_id", true); p.cuenta(cuenta);
        if (!c.id(d, "observacion_id", true).equals(c.id(n, "entity_id", true))) throw new ErrorIntegracion(422, "entidad_incoherente");
        if (!c.texto(d, "sujeto", 32).equals("interlocutor")) throw new ErrorIntegracion(422, "sujeto_no_admitido");
        String campo = c.texto(d, "campo", 16);
        if (!CAMPOS.contains(campo)) throw new ErrorIntegracion(422, "campo_no_admitido");
        String valor = c.texto(d, "valor", 256).strip();
        String evidencia = c.texto(d, "evidencia", 4096);
        JsonNode conf = d.path("confianza");
        if (!conf.isNumber() || !Double.isFinite(conf.asDouble()) || conf.asDouble() < 0 || conf.asDouble() > 1) {
            throw new ErrorIntegracion(422, "confianza_invalida");
        }
        Long base = d.hasNonNull("version_base_crm") ? c.revision(d, "version_base_crm") : null;

        coordinacion.bloquear(p.ambito());
        String hash = c.hash(n);
        var guardado = jdbc.sql("select request_hash, resultado_json, account_id from crm.conversacion_observacion where ambito = ? and event_id = ?")
                .params(p.ambito(), evento).query((rs, i) -> {
                    if (!hash.equals(rs.getString("request_hash")) || !cuenta.equals(rs.getObject("account_id", UUID.class))) {
                        throw new ErrorIntegracion(409, "idempotencia_conflicto");
                    }
                    return c.json.readTree(rs.getString("resultado_json"));
                }).optional();
        if (guardado.isPresent()) return guardado.get();

        String telefono = c.telefono(s, "interlocutor");
        UUID observacion = c.id(d, "observacion_id", true);
        long version = c.revision(n, "entity_version");
        Instant observadoEn = c.fecha(s, "occurred_at");
        ObjectNode r = c.json.createObjectNode().put("event_id", evento.toString());
        Optional<Dato> vigente = vigente(p.ambito(), telefono, campo);
        Long ultimaVersion = jdbc.sql("select max(entity_version) from crm.conversacion_observacion where ambito = ? and observacion_id = ?")
                .params(p.ambito(), observacion).query(Long.class).optional().orElse(null);

        if (supresiones.existsByTelefonoNormalizado(telefono)) {
            resultado(r, "RECHAZADO", vigente, "sujeto_suprimido");
        } else if (ultimaVersion != null && version <= ultimaVersion) {
            // Evento viejo de una observación ya procesada: no reabre lo decidido.
            resultado(r, "RECHAZADO", vigente, "version_entidad_antigua");
        } else if (!respalda(evidencia, valor)) {
            resultado(r, "RECHAZADO", vigente, "evidencia_no_respalda_valor");
        } else if (ambiguo(campo, valor, evidencia)) {
            resultado(r, "INTERVENCION", vigente, "dato_ambiguo");
        } else if (conf.asDouble() < CONFIANZA_MINIMA) {
            resultado(r, "INTERVENCION", vigente, "confianza_insuficiente");
        } else {
            decidir(p, telefono, campo, valor, observadoEn, base, evento, vigente, r);
            // Solo si el dato cambió: repetir lo mismo («sin_cambios») no duplica notas ni etiquetas.
            if ("APLICADO".equals(r.path("estado").asString()) && !r.hasNonNull("reason")) aLaFicha(telefono, campo, valor);
        }

        Instant ahora = reloj.instant();
        String razon = r.hasNonNull("reason") ? r.get("reason").asString() : null;
        jdbc.sql("""
                insert into crm.conversacion_observacion (ambito, event_id, account_id, request_hash, observacion_id, entity_version,
                telefono_normalizado, crm_contact_id, campo, valor_propuesto, evidencia, evidence_hash, message_id, confianza,
                version_base_crm, estado, reason, resultado_json, creado_en)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """).params(p.ambito(), evento, cuenta, hash, observacion, version, telefono, contactoCrm(telefono).orElse(null),
                        campo, valor, evidencia, s.path("evidence_hash").asString(), c.id(s, "message_id", true), conf.asDouble(),
                        base, r.path("estado").asString(), razon,
                        c.json.writeValueAsString(r), JsonContrato.jdbcFecha(ahora)).update();
        // Auditoría sin el valor ni el teléfono: basta el id de la observación para rastrearla.
        auditoria.registrar(p.actor(), "CONVERSACION_OBSERVACION", "OBSERVACION", observacion, r.path("estado").asString(),
                "event_id=" + evento + ";campo=" + campo + ";reason=" + (razon == null ? "" : razon)
                        + ";correlation_id=" + n.path("correlation_id").asString());
        return r;
    }

    private void decidir(IntegracionCredenciales.Permiso p, String telefono, String campo, String valor, Instant observadoEn,
            Long base, UUID evento, Optional<Dato> vigente, ObjectNode r) {
        Instant ahora = reloj.instant();
        if (vigente.isEmpty()) {
            if (base != null) { resultado(r, "CONFLICTO", vigente, "version_base_desconocida"); return; }
            jdbc.sql("""
                    insert into crm.conversacion_dato_contacto (ambito, telefono_normalizado, campo, valor, origen, vigente_desde,
                    event_id, autor, revision, creado_en, actualizado_en) values (?, ?, ?, ?, 'CONVERSACION', ?, ?, ?, 1, ?, ?)
                    """).params(p.ambito(), telefono, campo, valor, JsonContrato.jdbcFecha(observadoEn), evento, p.actor(),
                            JsonContrato.jdbcFecha(ahora), JsonContrato.jdbcFecha(ahora)).update();
            r.put("estado", "APLICADO").put("revision", 1L);
            return;
        }
        Dato actual = vigente.get();
        if (base != null && base != actual.revision()) { resultado(r, "CONFLICTO", vigente, "version_crm_cambio"); return; }
        if (actual.origen().equals("CRM")) {
            // La corrección del equipo gana salvo que la observación sea posterior y la haya visto.
            if (!observadoEn.isAfter(actual.vigenteDesde())) { resultado(r, "CONFLICTO", vigente, "correccion_crm_mas_reciente"); return; }
            if (base == null) { resultado(r, "CONFLICTO", vigente, "correccion_crm_sin_version_base"); return; }
        } else if (observadoEn.isBefore(actual.vigenteDesde())) {
            resultado(r, "RECHAZADO", vigente, "observacion_antigua"); return;
        }
        if (actual.valor().equals(valor)) { resultado(r, "APLICADO", vigente, "sin_cambios"); return; }
        jdbc.sql("""
                update crm.conversacion_dato_contacto set valor = ?, origen = 'CONVERSACION', vigente_desde = ?, event_id = ?, autor = ?,
                revision = revision + 1, actualizado_en = ? where ambito = ? and telefono_normalizado = ? and campo = ? and revision = ?
                """).params(valor, JsonContrato.jdbcFecha(observadoEn), evento, p.actor(), JsonContrato.jdbcFecha(ahora),
                        p.ambito(), telefono, campo, actual.revision()).update();
        r.put("estado", "APLICADO").put("revision", actual.revision() + 1);
    }

    /**
     * Corrección manual del equipo (origen CRM). Gana sobre cualquier observación anterior a este
     * momento. La consola todavía no la expone; la usan las pruebas y quedará tras su endpoint.
     */
    @Transactional
    public Dato corregir(String ambito, String telefono, String campo, String valor, String autor) {
        if (!CAMPOS.contains(campo) || valor == null || valor.isBlank() || valor.length() > 256) {
            throw new IllegalArgumentException("Campo o valor no admitido");
        }
        coordinacion.bloquear(ambito);
        Instant ahora = reloj.instant();
        Optional<Dato> actual = vigente(ambito, telefono, campo);
        if (actual.isEmpty()) {
            jdbc.sql("""
                    insert into crm.conversacion_dato_contacto (ambito, telefono_normalizado, campo, valor, origen, vigente_desde,
                    event_id, autor, revision, creado_en, actualizado_en) values (?, ?, ?, ?, 'CRM', ?, null, ?, 1, ?, ?)
                    """).params(ambito, telefono, campo, valor.strip(), JsonContrato.jdbcFecha(ahora), autor,
                            JsonContrato.jdbcFecha(ahora), JsonContrato.jdbcFecha(ahora)).update();
        } else {
            jdbc.sql("""
                    update crm.conversacion_dato_contacto set valor = ?, origen = 'CRM', vigente_desde = ?, event_id = null, autor = ?,
                    revision = revision + 1, actualizado_en = ? where ambito = ? and telefono_normalizado = ? and campo = ?
                    """).params(valor.strip(), JsonContrato.jdbcFecha(ahora), autor, JsonContrato.jdbcFecha(ahora),
                            ambito, telefono, campo).update();
        }
        auditoria.registrar(autor, "CONTACTO_DATO_CORREGIDO", "CONTACTO", JsonContrato.contactoPublico(telefono), campo, null);
        return vigente(ambito, telefono, campo).orElseThrow();
    }

    @Transactional(readOnly = true)
    public Optional<Dato> vigente(String ambito, String telefono, String campo) {
        return jdbc.sql("""
                select valor, origen, vigente_desde, revision from crm.conversacion_dato_contacto
                where ambito = ? and telefono_normalizado = ? and campo = ?
                """).params(ambito, telefono, campo)
                .query((rs, i) -> new Dato(rs.getString("valor"), rs.getString("origen"),
                        com.renaser.crm.renaser_crm.shared.JdbcFechas.instante(rs, "vigente_desde"), rs.getLong("revision")))
                .optional();
    }

    /**
     * La ficha que ve el equipo, como la deja la captación de Spring. Solo para quien no es asistente:
     * a un inscrito no se le crea un interesado. Un nombre sin red conocida entra como CONSULTA
     * (alguien que escribió), igual que el menú con un número desconocido.
     */
    void aLaFicha(String telefono, String campo, String valor) {
        long asistente = jdbc.sql("select count(*) from crm.asistente where telefono_normalizado = ?")
                .params(telefono).query(Long.class).single();
        if (asistente > 0) return;
        String red = red(valor);
        if (campo.equals("interes") && red != null) {
            captados.red(telefono, red);
            interesados.registrar(telefono, null, InteresadosSink.ORIGEN_REDES, InteresadosSink.Temperatura.TIBIO);
            return;
        }
        boolean desdeRedes = jdbc.sql("""
                select count(*) from crm.conversacion_dato_contacto
                where telefono_normalizado = ? and campo = 'interes' and (lower(valor) like 'insta%' or lower(valor) like 'face%' or lower(valor) = 'fb' or lower(replace(valor, ' ', '')) like 'tiktok%')
                """).params(telefono).query(Long.class).single() > 0;
        String origen = desdeRedes ? InteresadosSink.ORIGEN_REDES : InteresadosSink.ORIGEN_CONSULTA;
        if (campo.equals("nombre")) {
            interesados.registrar(telefono, null, origen, InteresadosSink.Temperatura.TIBIO, valor);
        } else if (campo.equals("ciudad")) {
            // Como en Spring: la ciudad es etiqueta y nota; no crea ni cambia el interesado.
            captados.ciudad(telefono, valor);
        }
    }

    @Transactional(readOnly = true)
    public JsonNode consultar(IntegracionCredenciales.Permiso p, UUID evento, UUID cuenta) {
        p.cuenta(cuenta);
        return jdbc.sql("select resultado_json from crm.conversacion_observacion where ambito = ? and event_id = ? and account_id = ?")
                .params(p.ambito(), evento, cuenta).query((rs, i) -> c.json.readTree(rs.getString(1)))
                .optional().orElseThrow(() -> new ErrorIntegracion(404, "observacion_no_visible"));
    }

    /** El id público solo si el CRM ya conoce ese teléfono; si no, la observación queda sin contacto. */
    Optional<UUID> contactoCrm(String telefono) {
        long conocido = jdbc.sql("""
                select (select count(*) from crm.asistente where telefono_normalizado = ?)
                     + (select count(*) from crm.interesado where telefono_normalizado = ?)
                """).params(telefono, telefono).query(Long.class).single();
        return conocido > 0 ? Optional.of(JsonContrato.contactoPublico(telefono)) : Optional.empty();
    }

    private static void resultado(ObjectNode r, String estado, Optional<Dato> vigente, String razon) {
        r.put("estado", estado).put("revision", vigente.map(Dato::revision).orElse(1L)).put("reason", razon);
    }

    /** La evidencia es el mensaje del interlocutor: el valor tiene que estar escrito en ella. */
    static boolean respalda(String evidencia, String valor) {
        return normalizar(evidencia).contains(normalizar(valor));
    }

    static boolean ambiguo(String campo, String valor, String evidencia) {
        if (TERCERO.matcher(valor).find() || TERCERO.matcher(evidencia).find()) return true;
        if (campo.equals("interes")) return false;
        String v = valor.toLowerCase(Locale.ROOT);
        return v.contains(" y ") || !v.codePoints().allMatch(cp -> Character.isLetter(cp) || " '-,.".indexOf(cp) >= 0);
    }

    private static String normalizar(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").strip();
    }
}
