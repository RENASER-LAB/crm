package com.renaser.crm.renaser_crm.conversationclient;

import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.consent.SupresionGlobalRepository;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.events.FlowRespondido;
import java.time.Clock;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Respuestas de WhatsApp Flows en el recorrido nuevo (PAR-04): la encuesta {@code feedback_evento}
 * y la elección {@code seleccion_dias}, que el servicio de conversación recibe por su webhook.
 *
 * <p>El efecto es el del bot heredado: se publica {@link FlowRespondido} y lo aplica
 * {@code EventosDeP1Listener.alResponderFlow} (feedback o días). Antes se comprueba lo que el
 * heredado obtenía del teléfono: que el asistente del {@code flow_token} sea de ese interlocutor,
 * esté vivo y su evento entre en la credencial. Si no, RECHAZADO sin efecto.
 *
 * <p><b>Sin transacción alrededor del efecto.</b> El listener es
 * {@code @TransactionalEventListener(fallbackExecution = true)} con {@code REQUIRES_NEW}: publicado
 * dentro de una transacción correría después del commit y su fallo no llegaría a quien llama (el
 * resultado ya diría APLICADO). Publicado fuera, corre en el acto, en su propia transacción, y un
 * fallo sube como error: el servicio reintenta y el efecto (upsert del feedback, días) es idempotente.
 * El resultado se guarda después; dos entregas simultáneas del mismo evento aplican el mismo efecto
 * y la segunda devuelve el resultado guardado de la primera.
 */
@Service
public class FlujosConversacion {
    static final Set<String> FLUJOS = Set.of("seleccion_dias", "feedback_evento");
    private static final Pattern TOKEN = Pattern.compile("([a-z0-9_]{1,64}):([0-9a-f-]{36})");
    private static final int MAX_DATOS = 50, MAX_TEXTO = 2048, MAX_LISTA = 30;

    private final JdbcClient jdbc;
    private final JsonContrato c;
    private final SupresionGlobalRepository supresiones;
    private final AsistenteRepository asistentes;
    private final ApplicationEventPublisher eventos;
    private final AuditoriaService auditoria;
    private final TransactionTemplate tx;
    private final Clock reloj;

    public FlujosConversacion(JdbcClient jdbc, JsonContrato c, SupresionGlobalRepository supresiones,
            AsistenteRepository asistentes, ApplicationEventPublisher eventos, AuditoriaService auditoria,
            PlatformTransactionManager transacciones, Clock reloj) {
        this.jdbc = jdbc; this.c = c; this.supresiones = supresiones; this.asistentes = asistentes;
        this.eventos = eventos; this.auditoria = auditoria; this.tx = new TransactionTemplate(transacciones);
        this.reloj = reloj;
    }

    public JsonNode registrar(IntegracionCredenciales.Permiso p, JsonNode n, String clave) {
        UUID evento = c.sobre(n, p.ambito(), clave);
        if (!n.path("type").asString().equals("flujo.respondido") || !n.path("entity_type").asString().equals("flujo")) {
            throw new ErrorIntegracion(422, "sobre_no_admitido");
        }
        JsonNode d = n.path("payload");
        c.campos(d, Set.of("subject_ref", "flujo_id", "flow_token", "datos"), Set.of());
        JsonNode s = d.path("subject_ref"); c.sujeto(s);
        UUID cuenta = c.id(s, "account_id", true); p.cuenta(cuenta);
        UUID flujo = c.id(d, "flujo_id", true);
        if (!flujo.equals(c.id(n, "entity_id", true))) throw new ErrorIntegracion(422, "entidad_incoherente");
        Matcher token = TOKEN.matcher(c.texto(d, "flow_token", 101));
        if (!token.matches()) throw new ErrorIntegracion(422, "flow_token_invalido");
        UUID asistenteId;
        try { asistenteId = UUID.fromString(token.group(2)); }
        catch (IllegalArgumentException e) { throw new ErrorIntegracion(422, "flow_token_invalido"); }
        String nombre = token.group(1);
        Map<String, Object> datos = datos(d.path("datos"));

        String hash = c.hash(n);
        Optional<JsonNode> guardado = guardado(p.ambito(), evento, hash, cuenta);
        if (guardado.isPresent()) return guardado.get();

        String telefono = c.telefono(s, "interlocutor");
        ObjectNode r = c.json.createObjectNode().put("event_id", evento.toString()).put("revision", 1L);
        Asistente a = asistentes.findById(asistenteId).orElse(null);
        String razon = null;
        if (supresiones.existsByTelefonoNormalizado(telefono)) razon = "sujeto_suprimido";
        else if (!FLUJOS.contains(nombre)) razon = "flujo_desconocido";
        // Un asistente que no existe y uno de otra persona responden igual: no se revela cuál es.
        else if (a == null || !telefono.equals(a.getTelefonoNormalizado())) razon = "asistente_ajeno";
        else if (a.getEstado().esTerminal()) razon = "asistente_terminal";
        else if (!p.eventos().contains(a.getEventoId())) razon = "evento_no_autorizado";
        if (razon == null) {
            // Fuera de toda transacción: el listener corre ahora, en la suya (ver la clase).
            eventos.publishEvent(new FlowRespondido(asistenteId, nombre, datos));
            r.put("estado", "APLICADO");
        } else {
            r.put("estado", "RECHAZADO").put("reason", razon);
        }

        String motivo = razon;
        try {
            tx.executeWithoutResult(t -> {
                jdbc.sql("""
                        insert into crm.conversacion_flujo (ambito, event_id, account_id, request_hash, flujo_id,
                        telefono_normalizado, flow_name, asistente_id, message_id, estado, reason, resultado_json, creado_en)
                        values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """).params(p.ambito(), evento, cuenta, hash, flujo, telefono, nombre, asistenteId,
                                c.id(s, "message_id", true), r.path("estado").asString(), motivo,
                                c.json.writeValueAsString(r), JsonContrato.jdbcFecha(reloj.instant())).update();
                // Auditoría sin el teléfono ni las respuestas: basta el id del flujo para rastrearlo.
                auditoria.registrar(p.actor(), "CONVERSACION_FLUJO", "FLUJO", flujo, r.path("estado").asString(),
                        "event_id=" + evento + ";flow=" + nombre + ";reason=" + (motivo == null ? "" : motivo)
                                + ";correlation_id=" + n.path("correlation_id").asString());
            });
        } catch (DuplicateKeyException carrera) {
            return guardado(p.ambito(), evento, hash, cuenta).orElseThrow(() -> carrera);
        }
        return r;
    }

    public JsonNode consultar(IntegracionCredenciales.Permiso p, UUID evento, UUID cuenta) {
        p.cuenta(cuenta);
        return jdbc.sql("select resultado_json from crm.conversacion_flujo where ambito = ? and event_id = ? and account_id = ?")
                .params(p.ambito(), evento, cuenta).query((rs, i) -> c.json.readTree(rs.getString(1)))
                .optional().orElseThrow(() -> new ErrorIntegracion(404, "flujo_no_visible"));
    }

    private Optional<JsonNode> guardado(String ambito, UUID evento, String hash, UUID cuenta) {
        return jdbc.sql("select request_hash, resultado_json, account_id from crm.conversacion_flujo where ambito = ? and event_id = ?")
                .params(ambito, evento).query((rs, i) -> {
                    if (!hash.equals(rs.getString("request_hash")) || !cuenta.equals(rs.getObject("account_id", UUID.class))) {
                        throw new ErrorIntegracion(409, "idempotencia_conflicto");
                    }
                    return c.json.readTree(rs.getString("resultado_json"));
                }).optional();
    }

    /** Datos planos y acotados, como los valida el servicio (FlujoCRM): nunca objetos anidados. */
    private Map<String, Object> datos(JsonNode d) {
        if (!d.isObject() || d.size() > MAX_DATOS) throw new ErrorIntegracion(422, "datos_invalidos");
        for (var campo : d.properties()) {
            JsonNode v = campo.getValue();
            boolean valido = campo.getKey().length() <= 64 && (v.isNull() || v.isNumber() || v.isBoolean()
                    || (v.isString() && v.asString().length() <= MAX_TEXTO)
                    || (v.isArray() && v.size() <= MAX_LISTA && v.valueStream().allMatch(x -> x.isNumber()
                            || (x.isString() && x.asString().length() <= 256))));
            if (!valido) throw new ErrorIntegracion(422, "datos_invalidos");
        }
        // FlowRespondido copia el mapa con Map.copyOf, que no admite nulos: un campo nulo es un campo ausente.
        Map<String, Object> mapa = new java.util.LinkedHashMap<>();
        for (var campo : d.properties()) {
            if (!campo.getValue().isNull()) mapa.put(campo.getKey(), c.json.convertValue(campo.getValue(), Object.class));
        }
        return mapa;
    }
}
