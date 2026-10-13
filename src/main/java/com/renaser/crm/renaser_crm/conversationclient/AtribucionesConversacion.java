package com.renaser.crm.renaser_crm.conversationclient;

import com.renaser.crm.renaser_crm.consent.SupresionGlobalRepository;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.InteresadosSink;
import com.renaser.crm.renaser_crm.shared.ports.OrigenDelContacto;
import com.renaser.crm.renaser_crm.shared.ports.OrigenDelContacto.Origen;
import com.renaser.crm.renaser_crm.shared.ports.RecorridoBot;
import java.time.Clock;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Atribución de campaña en el recorrido nuevo (PAR-06): la persona escribió al bot independiente
 * con el enlace {@code (c:…)} de una campaña o variante.
 *
 * <p>Hace lo mismo que {@code EntradaPorCampana} del bot heredado, sin contestar (contesta el
 * servicio de conversación): anota a la persona como interesada <i>tibia</i> con su campaña y
 * variante, y el paso {@code CAMPANA_ENTRADA} del recorrido. La inscripción posterior por el
 * servicio recupera esa campaña ({@link #codigoPara}) y el intake la atribuye con canal WhatsApp,
 * como la inscripción por chat de siempre.
 *
 * <p>El código se resuelve con {@link OrigenDelContacto}, así que respeta su interruptor
 * ({@code renaser.campanas.bot}): apagado, ningún código se reconoce, igual que en el bot heredado.
 * Un código desconocido no es un error: queda RECHAZADO y el servicio no reintenta.
 *
 * <p>Deduplicación por {@code event_id} y resultado en la misma transacción, como las observaciones.
 */
@Service
public class AtribucionesConversacion {
    private static final Pattern CODIGO = Pattern.compile("[0-9a-hjkmnp-tv-z]{8}");

    private final JdbcClient jdbc;
    private final JsonContrato c;
    private final CoordinacionCRM coordinacion;
    private final SupresionGlobalRepository supresiones;
    private final OrigenDelContacto origenes;
    private final InteresadosSink interesados;
    private final RecorridoBot recorrido;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public AtribucionesConversacion(JdbcClient jdbc, JsonContrato c, CoordinacionCRM coordinacion,
            SupresionGlobalRepository supresiones, OrigenDelContacto origenes, InteresadosSink interesados,
            ObjectProvider<RecorridoBot> recorrido, AuditoriaService auditoria, Clock reloj) {
        this.jdbc = jdbc; this.c = c; this.coordinacion = coordinacion; this.supresiones = supresiones;
        this.origenes = origenes; this.interesados = interesados;
        this.recorrido = recorrido.getIfAvailable(() -> RecorridoBot.NINGUNO);
        this.auditoria = auditoria; this.reloj = reloj;
    }

    @Transactional
    public JsonNode registrar(IntegracionCredenciales.Permiso p, JsonNode n, String clave) {
        UUID evento = c.sobre(n, p.ambito(), clave);
        if (!n.path("type").asString().equals("atribucion.campana") || !n.path("entity_type").asString().equals("atribucion")) {
            throw new ErrorIntegracion(422, "sobre_no_admitido");
        }
        JsonNode d = n.path("payload");
        c.campos(d, Set.of("subject_ref", "atribucion_id", "codigo", "canal"), Set.of());
        JsonNode s = d.path("subject_ref"); c.sujeto(s);
        UUID cuenta = c.id(s, "account_id", true); p.cuenta(cuenta);
        UUID atribucion = c.id(d, "atribucion_id", true);
        if (!atribucion.equals(c.id(n, "entity_id", true))) throw new ErrorIntegracion(422, "entidad_incoherente");
        String codigo = c.texto(d, "codigo", 8);
        if (!CODIGO.matcher(codigo).matches()) throw new ErrorIntegracion(422, "codigo_invalido");
        if (!c.texto(d, "canal", 16).equals("WHATSAPP")) throw new ErrorIntegracion(422, "canal_no_admitido");

        coordinacion.bloquear(p.ambito());
        String hash = c.hash(n);
        var guardado = jdbc.sql("select request_hash, resultado_json, account_id from crm.conversacion_atribucion where ambito = ? and event_id = ?")
                .params(p.ambito(), evento).query((rs, i) -> {
                    if (!hash.equals(rs.getString("request_hash")) || !cuenta.equals(rs.getObject("account_id", UUID.class))) {
                        throw new ErrorIntegracion(409, "idempotencia_conflicto");
                    }
                    return c.json.readTree(rs.getString("resultado_json"));
                }).optional();
        if (guardado.isPresent()) return guardado.get();

        String telefono = c.telefono(s, "interlocutor");
        ObjectNode r = c.json.createObjectNode().put("event_id", evento.toString());
        Origen o = null;
        if (supresiones.existsByTelefonoNormalizado(telefono)) {
            rechazo(r, "sujeto_suprimido");
        } else {
            o = porCodigo(telefono, codigo).orElse(null);
            if (o == null) {
                rechazo(r, "codigo_desconocido");
            } else if (!p.eventos().contains(o.eventoId())) {
                // Campaña de un evento fuera del alcance de esta credencial: no se anota nada.
                rechazo(r, "evento_no_autorizado");
                o = null;
            } else {
                // Tocó el enlace de una campaña de este evento: tan tibio como elegirlo en el menú.
                interesados.registrar(telefono, o.eventoId(), InteresadosSink.ORIGEN_MENU,
                        InteresadosSink.Temperatura.TIBIO, null, o.campanaId(), o.varianteId());
                recorrido.anotar(telefono, o.eventoId(), null, RecorridoBot.Paso.CAMPANA_ENTRADA,
                        o.campanaId(), o.varianteId());
                r.put("estado", "APLICADO").put("revision", 1L);
            }
        }

        String razon = r.hasNonNull("reason") ? r.get("reason").asString() : null;
        jdbc.sql("""
                insert into crm.conversacion_atribucion (ambito, event_id, account_id, request_hash, atribucion_id,
                telefono_normalizado, codigo, message_id, evento_id, campana_id, variante_id, estado, reason, resultado_json, creado_en)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """).params(p.ambito(), evento, cuenta, hash, atribucion, telefono, codigo, c.id(s, "message_id", true),
                        o == null ? null : o.eventoId(), o == null ? null : o.campanaId(), o == null ? null : o.varianteId(),
                        r.path("estado").asString(), razon, c.json.writeValueAsString(r),
                        JsonContrato.jdbcFecha(reloj.instant())).update();
        // Auditoría sin el teléfono: basta el id de la atribución para rastrearla.
        auditoria.registrar(p.actor(), "CONVERSACION_ATRIBUCION", "ATRIBUCION", atribucion, r.path("estado").asString(),
                "event_id=" + evento + ";codigo=" + codigo + ";reason=" + (razon == null ? "" : razon)
                        + ";correlation_id=" + n.path("correlation_id").asString());
        return r;
    }

    @Transactional(readOnly = true)
    public JsonNode consultar(IntegracionCredenciales.Permiso p, UUID evento, UUID cuenta) {
        p.cuenta(cuenta);
        return jdbc.sql("select resultado_json from crm.conversacion_atribucion where ambito = ? and event_id = ? and account_id = ?")
                .params(p.ambito(), evento, cuenta).query((rs, i) -> c.json.readTree(rs.getString(1)))
                .optional().orElseThrow(() -> new ErrorIntegracion(404, "atribucion_no_visible"));
    }

    /**
     * Código de la campaña (o variante) por la que llegó esta persona a este evento, para que el
     * intake atribuya la inscripción. Mismo criterio que {@code InscripcionPorWhatsApp}: solo cuenta
     * un origen con campaña del mismo evento. Vacío si no hay o no se pudo leer: un registro no se
     * pierde por un problema de atribución.
     */
    public Optional<String> codigoPara(String telefono, UUID eventoId) {
        try {
            Optional<Origen> o = origenes.resolver(telefono, null)
                    .filter(x -> x.campanaId() != null && eventoId.equals(x.eventoId()));
            if (o.isEmpty()) return Optional.empty();
            if (o.get().varianteId() != null) {
                Optional<String> variante = jdbc.sql("select codigo from crm.campana_variante where id = ?")
                        .param(o.get().varianteId()).query(String.class).optional();
                if (variante.isPresent()) return variante;
            }
            return jdbc.sql("select codigo from crm.campana where id = ?").param(o.get().campanaId())
                    .query(String.class).optional();
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    private Optional<Origen> porCodigo(String telefono, String codigo) {
        return origenes.resolver(telefono, "(c:" + codigo + ")").filter(x -> x.fuente() == OrigenDelContacto.Fuente.CODIGO);
    }

    private static void rechazo(ObjectNode r, String razon) {
        r.put("estado", "RECHAZADO").put("revision", 1L).put("reason", razon);
    }
}
