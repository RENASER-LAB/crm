package com.renaser.crm.renaser_crm.agente.infraestructura;

import static com.renaser.crm.renaser_crm.shared.JdbcFechas.instante;

import com.renaser.crm.renaser_crm.agente.aplicacion.HechosDeLaPersona;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Lectura por SQL de lo que el CRM ya sabe de una persona ({@code asistente}, {@code cita}, {@code orden_pago}, {@code campana}, {@code cupo}).
 * Solo lee y no importa los módulos dueños de esas tablas.
 */
@Repository
public class HechosDeLaPersonaJdbc implements HechosDeLaPersona {

    private final JdbcClient jdbc;

    public HechosDeLaPersonaJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private long contar(String sql, Object... params) {
        return jdbc.sql(sql).params(params).query(Long.class).single();
    }

    @Override
    public boolean asistio(UUID marcaId, String telefono) {
        return contar("select count(*) from crm.asistente a join crm.evento e on e.id = a.evento_id where a.telefono_normalizado = ?"
                + " and e.marca_id = ? and a.estado in ('ASISTIO','RESPONDIO')", telefono, marcaId) > 0;
    }

    @Override
    public boolean tieneCita(UUID marcaId, String telefono, Instant ahora) {
        return contar("select count(*) from crm.cita c join crm.agenda g on g.id = c.agenda_id where c.telefono_normalizado = ?"
                + " and g.marca_id = ? and c.estado = 'AGENDADA' and c.fin > ?", telefono, marcaId, Timestamp.from(ahora)) > 0;
    }

    @Override
    public boolean pagoValidado(UUID marcaId, String telefono) {
        return contar("select count(*) from crm.orden_pago o join crm.asistente a on a.id = o.asistente_id join crm.evento e on e.id = o.evento_id"
                + " where a.telefono_normalizado = ? and e.marca_id = ? and o.estado = 'PAGADA'", telefono, marcaId) > 0;
    }

    @Override
    public boolean inscrita(UUID marcaId, String telefono, UUID eventoId) {
        String base = "select count(*) from crm.asistente a join crm.evento e on e.id = a.evento_id where a.telefono_normalizado = ?"
                + " and e.marca_id = ? and a.estado not in ('CANCELADO','BAJA')";
        return eventoId == null ? contar(base, telefono, marcaId) > 0 : contar(base + " and a.evento_id = ?", telefono, marcaId, eventoId) > 0;
    }

    @Override
    public boolean eventoEsDeLaMarca(UUID eventoId, UUID marcaId) {
        return contar("select count(*) from crm.evento where id = ? and marca_id = ?", eventoId, marcaId) > 0;
    }

    @Override
    public Optional<Instant> citaAgendadaEn(UUID marcaId, UUID eventoId, String telefono) {
        return jdbc.sql("select max(c.creada_en) from crm.cita c join crm.agenda g on g.id = c.agenda_id where c.telefono_normalizado = ?"
                + " and g.marca_id = ? and g.evento_id = ? and c.estado = 'AGENDADA'").params(telefono, marcaId, eventoId)
                .query((rs, n) -> rs.getTimestamp(1) == null ? null : instante(rs, 1)).optional();
    }

    private record Campana(UUID id, boolean pago, BigDecimal precio, Integer cupos) {
    }

    @Override
    public Optional<EntradaDelEvento> entrada(UUID eventoId, String telefono) {
        List<Campana> campanas = jdbc.sql("select id, acceso, precio, cupos from crm.campana where evento_id = ? and estado = 'ACTIVA'"
                + " order by creado_en, id").param(eventoId).query((rs, n) -> {
            int cupos = rs.getInt("cupos");
            return new Campana(rs.getObject("id", UUID.class), "PAGO".equals(rs.getString("acceso")), rs.getBigDecimal("precio"),
                    rs.wasNull() ? null : cupos);
        }).list();
        if (campanas.isEmpty()) return Optional.empty();
        // Las campañas donde la persona ya tiene una reserva o una orden de la entrada.
        List<UUID> suyas = jdbc.sql("select cu.campana_id from crm.cupo cu join crm.asistente a on a.id = cu.asistente_id"
                + " where a.telefono_normalizado = ? and a.evento_id = ? and cu.estado in ('RESERVADO','OCUPADO')"
                + " union select o.campana_id from crm.orden_pago o join crm.asistente a on a.id = o.asistente_id"
                + " where a.telefono_normalizado = ? and o.evento_id = ? and o.estado in ('PENDIENTE','PAGADA')")
                .params(telefono, eventoId, telefono, eventoId).query(UUID.class).list();
        Campana elegida = campanas.stream().filter(c -> suyas.contains(c.id())).findFirst()
                .orElseGet(() -> campanas.stream().filter(Campana::pago).findFirst().orElse(campanas.get(0)));
        BigDecimal monto = campanas.stream().filter(Campana::pago).map(Campana::precio).filter(p -> p != null).min(BigDecimal::compareTo).orElse(null);
        Integer cupos = null;
        if (elegida.cupos() != null) {
            long usados = contar("select count(*) from crm.cupo where campana_id = ? and estado in ('RESERVADO','OCUPADO')", elegida.id());
            cupos = (int) Math.max(0, elegida.cupos() - usados);
        }
        return Optional.of(new EntradaDelEvento(campanas.stream().noneMatch(Campana::pago), monto, cupos, !suyas.isEmpty()));
    }
}
