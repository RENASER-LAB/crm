package com.renaser.crm.renaser_crm.api;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lee con SQL lo que la ficha de un contacto y el pipeline necesitan de varios módulos: asistentes
 * e interesados ({@code attendee}), consentimiento ({@code consent}), tickets y escaneos
 * ({@code ticketing}), supresión y auditoría.
 *
 * <p>Mismo motivo que {@link WhatsAppLector} y {@link TableroLector}: {@code EstructuraModulithTest}
 * no deja que {@code api} dependa de las entidades de esos módulos. El precio es quedar atado a
 * nombres de columna, así que están todos aquí, a la vista, y {@code ContactosIT} los ejerce contra
 * el esquema real.
 *
 * <p>Las fechas se leen con {@code getTimestamp}: es lo único que devuelven igual el driver de
 * Postgres y H2 para {@code timestamp with time zone}.
 */
@Component
public class ContactoLector {

    public record AsistenteFila(UUID id, UUID eventoId, String nombre, String telefono, String email,
                                String estado, Instant creadoEn, Instant actualizadoEn) {
    }

    public record InteresadoFila(UUID id, String telefono, String nombre, UUID eventoId, String origen,
                                 String temperatura, Instant primerContacto, Instant ultimoContacto,
                                 Instant convertidoEn, UUID asistenteId) {
    }

    public record ConsentimientoFila(UUID asistenteId, boolean aceptado, String textoVersion,
                                     String canalOrigen, Instant otorgadoEn, Instant revocadoEn) {
    }

    public record TicketFila(UUID id, UUID asistenteId, LocalDate fecha, Instant emitidoEn, Instant expiraEn,
                             Instant invalidadoEn, Instant escaneadoEn) {
    }

    public record EscaneoFila(UUID asistenteId, LocalDate fecha, Instant escaneadoEn, String modo) {
    }

    /** Un cambio de estado auditado ({@code accion = TRANSICION}); {@code detalle} trae «de» y «a». */
    public record TransicionFila(UUID asistenteId, Instant ocurridoEn, String actor, String detalle) {
    }

    public record DiaInscrito(UUID asistenteId, LocalDate fecha) {
    }

    private static final String ASISTENTES = """
            select id, evento_id, nombre, telefono_normalizado, email, estado, creado_en, actualizado_en
            from crm.asistente""";

    private static final String INTERESADOS = """
            select id, telefono_normalizado, nombre, evento_id, origen, temperatura,
                   primer_contacto, ultimo_contacto, convertido_en, asistente_id
            from crm.interesado""";

    private final JdbcClient jdbc;

    public ContactoLector(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public List<AsistenteFila> asistentes() {
        return jdbc.sql(ASISTENTES).query(ContactoLector::asistente).list();
    }

    @Transactional(readOnly = true)
    public List<AsistenteFila> asistentesDe(String telefono) {
        return jdbc.sql(ASISTENTES + " where telefono_normalizado = ? order by creado_en")
                .param(telefono).query(ContactoLector::asistente).list();
    }

    @Transactional(readOnly = true)
    public List<InteresadoFila> interesados() {
        return jdbc.sql(INTERESADOS).query(ContactoLector::interesado).list();
    }

    @Transactional(readOnly = true)
    public List<InteresadoFila> interesadosDe(String telefono) {
        return jdbc.sql(INTERESADOS + " where telefono_normalizado = ? order by primer_contacto")
                .param(telefono).query(ContactoLector::interesado).list();
    }

    /** Teléfono → cuándo pidió no recibir más mensajes. */
    @Transactional(readOnly = true)
    public Map<String, Instant> suprimidos() {
        return jdbc.sql("select telefono_normalizado, creado_en from crm.supresion_global")
                .query((rs, n) -> Map.entry(rs.getString(1), instante(rs, 2))).list().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (a, b) -> a));
    }

    @Transactional(readOnly = true)
    public List<ConsentimientoFila> consentimientos(Collection<UUID> asistenteIds) {
        if (asistenteIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                        select asistente_id, aceptado, texto_version, canal_origen, otorgado_en, revocado_en
                        from crm.consentimiento where asistente_id in (:ids) order by otorgado_en""")
                .param("ids", asistenteIds)
                .query((rs, n) -> new ConsentimientoFila(uuid(rs, 1), rs.getBoolean(2), rs.getString(3),
                        rs.getString(4), instante(rs, 5), instante(rs, 6)))
                .list();
    }

    /** Cada ticket con su día y, si se usó, cuándo se escaneó. */
    @Transactional(readOnly = true)
    public List<TicketFila> tickets(Collection<UUID> asistenteIds) {
        if (asistenteIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                        select t.id, t.asistente_id, d.fecha, t.emitido_en, t.expira_en, t.invalidado_en, e.escaneado_en
                        from crm.ticket_checkin t
                        join crm.dia_evento d on d.id = t.dia_evento_id
                        left join crm.escaneo e on e.ticket_id = t.id
                        where t.asistente_id in (:ids) order by t.emitido_en""")
                .param("ids", asistenteIds)
                .query((rs, n) -> new TicketFila(uuid(rs, 1), uuid(rs, 2), rs.getObject(3, LocalDate.class),
                        instante(rs, 4), instante(rs, 5), instante(rs, 6), instante(rs, 7)))
                .list();
    }

    @Transactional(readOnly = true)
    public List<EscaneoFila> escaneos(Collection<UUID> asistenteIds) {
        if (asistenteIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                        select e.asistente_id, d.fecha, e.escaneado_en, e.modo
                        from crm.escaneo e join crm.dia_evento d on d.id = e.dia_evento_id
                        where e.asistente_id in (:ids) order by e.escaneado_en""")
                .param("ids", asistenteIds)
                .query((rs, n) -> new EscaneoFila(uuid(rs, 1), rs.getObject(2, LocalDate.class), instante(rs, 3),
                        rs.getString(4)))
                .list();
    }

    @Transactional(readOnly = true)
    public List<TransicionFila> transiciones(Collection<UUID> asistenteIds) {
        if (asistenteIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                        select entidad_id, ocurrido_en, actor, detalle from crm.auditoria
                        where accion = 'TRANSICION' and entidad = 'ASISTENTE' and entidad_id in (:ids)
                        order by ocurrido_en""")
                .param("ids", asistenteIds)
                .query((rs, n) -> new TransicionFila(uuid(rs, 1), instante(rs, 2), rs.getString(3),
                        rs.getString(4)))
                .list();
    }

    @Transactional(readOnly = true)
    public List<DiaInscrito> dias(Collection<UUID> asistenteIds) {
        if (asistenteIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                        select i.asistente_id, d.fecha from crm.inscripcion_dia i
                        join crm.dia_evento d on d.id = i.dia_evento_id
                        where i.asistente_id in (:ids) order by d.fecha""")
                .param("ids", asistenteIds)
                .query((rs, n) -> new DiaInscrito(uuid(rs, 1), rs.getObject(2, LocalDate.class)))
                .list();
    }

    // ------------------------------------------------------------------ mapeo

    private static AsistenteFila asistente(ResultSet rs, int n) throws SQLException {
        return new AsistenteFila(uuid(rs, 1), uuid(rs, 2), rs.getString(3), rs.getString(4), rs.getString(5),
                rs.getString(6), instante(rs, 7), instante(rs, 8));
    }

    private static InteresadoFila interesado(ResultSet rs, int n) throws SQLException {
        return new InteresadoFila(uuid(rs, 1), rs.getString(2), rs.getString(3), uuid(rs, 4), rs.getString(5),
                rs.getString(6), instante(rs, 7), instante(rs, 8), instante(rs, 9), uuid(rs, 10));
    }

    private static UUID uuid(ResultSet rs, int i) throws SQLException {
        return rs.getObject(i, UUID.class);
    }

    private static Instant instante(ResultSet rs, int i) throws SQLException {
        Timestamp ts = rs.getTimestamp(i);
        return ts == null ? null : ts.toInstant();
    }
}
