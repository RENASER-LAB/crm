package com.renaser.crm.renaser_crm.conversationclient;

import com.renaser.crm.renaser_crm.shared.JdbcFechas;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Proyección de la conversación por campaña (spec 012): el bot informa en qué paso y estado va cada persona en cada
 * campaña (sobre {@code recorrido.cambio}, scope {@code crm:capture}) y el CRM lo guarda en
 * {@code crm.recorrido_persona} para la ficha y el conteo por estado de la campaña.
 *
 * <p><b>Sin autoridad</b>: la conversación es del bot. Aquí no se cambia ningún dato de negocio (ni inscripción, ni
 * pago, ni consentimiento) y un estado «duro» (pago confirmado, llegada) sigue saliendo de Hotmart y del check-in, que el
 * bot lee de {@code /registros} y {@code /asistencias}; esto solo muestra lo que el bot dice.
 *
 * <p>Deduplicación por {@code event_id} (último evento aplicado) y por {@code entity_version}: un sobre repetido o más
 * viejo que el ya aplicado (entrega fuera de orden) no pisa nada y responde lo mismo. Los datos de otra credencial o de
 * una campaña desconocida se rechazan sin efecto.
 */
@Service
public class RecorridosConversacion {
    static final Set<String> ESTADOS = Set.of("INTERES", "INSCRIPCION", "CONFIRMACION", "CHECKIN", "EXPERIENCIA", "SIGUIENTE_PASO",
            "CONDICIONES", "CHECKOUT", "PAGO_CONFIRMADO", "PREPARACION");
    static final Set<String> MOTIVOS = Set.of("CAMBIO_DE_CAMPANA", "TERMINADO", "BAJA", "CAMPANA_RETIRADA", "VENCIDO");

    /** Una fila de la ficha: la conversación de la persona en una campaña. */
    public record Fila(UUID campanaId, String campana, int version, String paso, String estadoCanonico, boolean abierto,
                       String motivoCierre, Instant actualizadoEn) {
    }

    private final JdbcClient jdbc;
    private final JsonContrato c;
    private final CoordinacionCRM coordinacion;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public RecorridosConversacion(JdbcClient jdbc, JsonContrato c, CoordinacionCRM coordinacion, AuditoriaService auditoria,
                                  Clock reloj) {
        this.jdbc = jdbc;
        this.c = c;
        this.coordinacion = coordinacion;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    @Transactional
    public JsonNode registrar(IntegracionCredenciales.Permiso p, JsonNode n, String clave) {
        UUID evento = c.sobre(n, p.ambito(), clave);
        if (!n.path("type").asString().equals("recorrido.cambio") || !n.path("entity_type").asString().equals("recorrido")) {
            throw new ErrorIntegracion(422, "sobre_no_admitido");
        }
        JsonNode d = n.path("payload");
        c.campos(d, Set.of("subject_ref", "recorrido_id", "campana_id", "version", "paso", "estado_canonico", "abierto"),
                Set.of("motivo_cierre"));
        JsonNode s = d.path("subject_ref"); c.sujeto(s);
        UUID cuenta = c.id(s, "account_id", true); p.cuenta(cuenta);
        UUID recorrido = c.id(d, "recorrido_id", true);
        if (!recorrido.equals(c.id(n, "entity_id", true))) throw new ErrorIntegracion(422, "entidad_incoherente");
        UUID campana = c.id(d, "campana_id", true);
        long version = c.revision(d, "version");
        if (version > Integer.MAX_VALUE) throw new ErrorIntegracion(422, "revision_invalida");
        String paso = c.texto(d, "paso", 32);
        String estado = c.texto(d, "estado_canonico", 32);
        if (!ESTADOS.contains(estado)) throw new ErrorIntegracion(422, "estado_invalido");
        if (!d.path("abierto").isBoolean()) throw new ErrorIntegracion(422, "contrato_invalido");
        boolean abierto = d.path("abierto").asBoolean();
        String motivo = d.hasNonNull("motivo_cierre") ? c.texto(d, "motivo_cierre", 32) : null;
        if (motivo != null && !MOTIVOS.contains(motivo)) throw new ErrorIntegracion(422, "motivo_invalido");
        if (abierto == (motivo != null)) throw new ErrorIntegracion(422, "cierre_incoherente");
        long entidadVersion = c.revision(n, "entity_version");

        coordinacion.bloquear(p.ambito());
        ObjectNode r = c.json.createObjectNode().put("event_id", evento.toString()).put("revision", entidadVersion);
        String telefono = c.telefono(s, "interlocutor");
        UUID eventoDeLaCampana = jdbc.sql("select evento_id from crm.campana where id = ?").param(campana).query(UUID.class)
                .optional().orElse(null);
        String razon = null;
        if (eventoDeLaCampana == null) razon = "campana_desconocida";
        else if (!p.eventos().contains(eventoDeLaCampana)) razon = "evento_no_autorizado";
        if (razon != null) {
            r.put("estado", "RECHAZADO").put("reason", razon);
        } else {
            r.put("estado", "APLICADO");
            aplicar(recorrido, campana, evento, telefono, c.id(s, "conversation_id", true), (int) version, paso, estado, abierto,
                    motivo, entidadVersion);
        }
        // Auditoría sin el teléfono: basta el id del recorrido para rastrearlo.
        auditoria.registrar(p.actor(), "CONVERSACION_RECORRIDO", "RECORRIDO", recorrido, r.path("estado").asString(),
                "event_id=" + evento + ";campana=" + campana + ";paso=" + paso + ";estado=" + estado + ";abierto=" + abierto
                        + ";reason=" + (razon == null ? "" : razon) + ";correlation_id=" + n.path("correlation_id").asString());
        return r;
    }

    private void aplicar(UUID recorrido, UUID campana, UUID evento, String telefono, UUID conversacion, int version, String paso,
                         String estado, boolean abierto, String motivo, long entidadVersion) {
        var previa = jdbc.sql("select entidad_version, ultimo_evento_id from crm.recorrido_persona where recorrido_id = ?")
                .param(recorrido).query((rs, i) -> new Object[] {rs.getLong(1), rs.getObject(2, UUID.class)}).optional();
        var ahora = JsonContrato.jdbcFecha(reloj.instant());
        if (previa.isEmpty()) {
            jdbc.sql("""
                    insert into crm.recorrido_persona (recorrido_id, campana_id, contacto_id, conversacion_id, telefono_normalizado,
                    version, paso, estado_canonico, abierto, motivo_cierre, actualizado_en, entidad_version, ultimo_evento_id)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """).params(recorrido, campana, JsonContrato.contactoPublico(telefono), conversacion, telefono, version, paso, estado,
                    abierto, motivo, ahora, entidadVersion, evento).update();
            return;
        }
        // Reenvío del mismo sobre, o uno más viejo que el ya aplicado: no pisa nada.
        if (evento.equals(previa.get()[1]) || entidadVersion <= (Long) previa.get()[0]) return;
        jdbc.sql("""
                update crm.recorrido_persona set campana_id = ?, contacto_id = ?, conversacion_id = ?, telefono_normalizado = ?,
                version = ?, paso = ?, estado_canonico = ?, abierto = ?, motivo_cierre = ?, actualizado_en = ?, entidad_version = ?,
                ultimo_evento_id = ? where recorrido_id = ?
                """).params(campana, JsonContrato.contactoPublico(telefono), conversacion, telefono, version, paso, estado, abierto,
                motivo, ahora, entidadVersion, evento, recorrido).update();
    }

    /**
     * Reconciliación del bot: ¿se aplicó este {@code event_id}? Solo se guarda el último evento de cada recorrido (la
     * proyección no tiene autoridad), así que un evento ya superado por otro más nuevo responde 404 y el bot reenvía el
     * estado actual, que es idempotente por {@code entity_version}. Un evento de otra cuenta o de una campaña cuyo evento
     * la credencial no tiene también responde 404, sin revelar nada.
     */
    @Transactional(readOnly = true)
    public JsonNode consultar(IntegracionCredenciales.Permiso p, UUID evento, UUID cuenta) {
        p.cuenta(cuenta);
        return jdbc.sql("""
                select r.entidad_version, c.evento_id from crm.recorrido_persona r join crm.campana c on c.id = r.campana_id
                where r.ultimo_evento_id = ?
                """).param(evento).query((rs, i) -> new Object[] {rs.getLong(1), rs.getObject(2, UUID.class)}).optional()
                .filter(f -> p.eventos().contains((UUID) f[1]))
                .map(f -> (JsonNode) c.json.createObjectNode().put("event_id", evento.toString()).put("revision", (Long) f[0])
                        .put("estado", "APLICADO"))
                .orElseThrow(() -> new ErrorIntegracion(404, "recorrido_no_visible"));
    }

    /**
     * Las conversaciones de una persona por campaña, las más recientes primero (la ficha). {@code telefono} es el E.164
     * que ya resolvió {@code ContactosService}.
     */
    @Transactional(readOnly = true)
    public List<Fila> deLaPersona(String telefono) {
        return jdbc.sql("""
                select r.campana_id, c.nombre, r.version, r.paso, r.estado_canonico, r.abierto, r.motivo_cierre, r.actualizado_en
                from crm.recorrido_persona r join crm.campana c on c.id = r.campana_id
                where r.telefono_normalizado = ? order by r.actualizado_en desc, r.recorrido_id
                """).param(telefono).query((rs, i) -> new Fila(rs.getObject("campana_id", UUID.class), rs.getString("nombre"),
                rs.getInt("version"), rs.getString("paso"), rs.getString("estado_canonico"), rs.getBoolean("abierto"),
                rs.getString("motivo_cierre"), JdbcFechas.instante(rs, "actualizado_en"))).list();
    }
}
