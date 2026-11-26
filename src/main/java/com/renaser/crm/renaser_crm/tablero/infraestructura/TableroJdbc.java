package com.renaser.crm.renaser_crm.tablero.infraestructura;

import static com.renaser.crm.renaser_crm.shared.JdbcFechas.instante;

import com.renaser.crm.renaser_crm.tablero.aplicacion.RepositorioDelTablero;
import com.renaser.crm.renaser_crm.tablero.dominio.Cifras;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Solo lecturas (spec 043, FR-33). Cada hecho es una consulta con nombre sobre las tablas de siempre, por teléfono y sobre los leads de la campaña;
 * el conteo lo hace {@code Cifras}, no el SQL. Se lee por SQL (como {@code EmbudoCampanas}) porque el módulo no puede importar las tripas de otros.
 * «Confirmados» y «asistentes» usan las mismas condiciones que el embudo de la campaña, así que coinciden con él.
 */
@Repository
class TableroJdbc implements RepositorioDelTablero {

    /** Quienes llegaron: se registraron en la landing con atribución a la campaña, o escribieron con su enlace (c:…). Pares (teléfono, anuncio). */
    private static final String LEADS = """
            select a.telefono_normalizado t, ca.variante_id v from crm.campana_atribucion ca join crm.asistente a on a.id = ca.asistente_id
              where ca.campana_id = :c and ca.creado_en >= :d and ca.creado_en < :h
            union
            select br.telefono_normalizado t, br.variante_id v from crm.bot_recorrido br
              where br.campana_id = :c and br.paso = 'CAMPANA_ENTRADA' and br.creado_en >= :d and br.creado_en < :h""";
    private static final String SOLO_TELEFONOS = "(select distinct t from (" + LEADS + ") x)";

    private final JdbcClient jdbc;

    TableroJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<Campana> campanas(UUID marcaId) {
        return jdbc.sql("select c.id, c.nombre, c.codigo from crm.campana c join crm.evento e on e.id = c.evento_id where e.marca_id = ?"
                + " order by c.estado, lower(c.nombre), c.id").param(marcaId).query((rs, n) -> new Campana(rs.getObject(1, UUID.class), rs.getString(2),
                rs.getString(3))).list();
    }

    @Override
    public List<Anuncio> anuncios(UUID campanaId) {
        return jdbc.sql("select id, campana_id, nombre, codigo from crm.campana_variante where campana_id = ? order by creado_en, lower(nombre), id").param(campanaId)
                .query((rs, n) -> new Anuncio(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3), rs.getString(4))).list();
    }

    @Override
    public Optional<Contexto> contexto(UUID campanaId) {
        return jdbc.sql("select c.id, c.evento_id, e.marca_id from crm.campana c join crm.evento e on e.id = c.evento_id where c.id = ?").param(campanaId)
                .query((rs, n) -> new Contexto(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class))).optional();
    }

    private JdbcClient.StatementSpec rango(String sql, Contexto x, Instant desde, Instant hasta) {
        return jdbc.sql(sql).param("c", x.campanaId()).param("d", Timestamp.from(desde)).param("h", Timestamp.from(hasta));
    }

    @Override
    public List<Lead> leads(UUID campanaId, Instant desde, Instant hasta) {
        return jdbc.sql(LEADS).param("c", campanaId).param("d", Timestamp.from(desde)).param("h", Timestamp.from(hasta))
                .query((rs, n) -> new Lead(rs.getString("t"), rs.getObject("v", UUID.class))).list();
    }

    private Set<String> telefonos(String sql, Contexto x, Instant desde, Instant hasta) {
        return new HashSet<>(rango(sql, x, desde, hasta).param("e", x.eventoId()).param("m", x.marcaId()).query(String.class).list());
    }

    @Override
    public Cifras.Hechos hechos(Contexto x, Instant desde, Instant hasta) {
        String l = SOLO_TELEFONOS;
        Set<String> respondieron = telefonos("select distinct l.t from " + l + " l join crm.conversacion cv on cv.telefono_normalizado = l.t"
                + " join crm.mensaje m on m.conversacion_id = cv.id where m.direccion = 'ENTRANTE'", x, desde, hasta);
        Set<String> confirmados = telefonos("select distinct l.t from " + l + " l join crm.asistente a on a.telefono_normalizado = l.t"
                + " where a.evento_id = :e and a.estado in ('CONFIRMADO', 'ASISTIO', 'RESPONDIO')", x, desde, hasta);
        Set<String> asistentes = telefonos("select distinct l.t from " + l + " l join crm.asistente a on a.telefono_normalizado = l.t"
                + " where a.evento_id = :e and exists (select 1 from crm.escaneo s where s.asistente_id = a.id)", x, desde, hasta);
        Set<String> citas = telefonos("select distinct l.t from " + l + " l join crm.cita ci on ci.telefono_normalizado = l.t"
                + " join crm.agenda ag on ag.id = ci.agenda_id where ag.marca_id = :m and ci.estado in ('AGENDADA', 'ASISTIO')", x, desde, hasta);
        Set<String> clientes = telefonos("select distinct l.t from " + l + " l join crm.oportunidad_etapa oe on oe.telefono_normalizado = l.t"
                + " where oe.evento_id = :e and oe.etapa = 'CLIENTE'"
                + " union select distinct l.t from " + l + " l join crm.cliente_marca cm on cm.telefono_normalizado = l.t"
                + " where cm.marca_id = :m and cm.origen = 'PAGO' and cm.campana_id = :c", x, desde, hasta);
        Set<String> vip = new HashSet<>();
        Map<String, BigDecimal> ingresos = new HashMap<>();
        rango("select l.t, op.monto from " + l + " l join crm.asistente a on a.telefono_normalizado = l.t join crm.orden_pago op on op.asistente_id = a.id"
                + " where op.campana_id = :c and op.estado = 'PAGADA'", x, desde, hasta).query((rs, n) -> {
            vip.add(rs.getString(1));
            ingresos.merge(rs.getString(1), rs.getBigDecimal(2), BigDecimal::add);
            return 0;
        }).list();
        return new Cifras.Hechos(respondieron, calientes(x, desde, hasta), vip, confirmados, asistentes, citas, clientes, ingresos);
    }

    /** CALIENTE según la señal más reciente entre la calificación del agente y el interés del evento (Q-D2). */
    private Set<String> calientes(Contexto x, Instant desde, Instant hasta) {
        record Senal(String temperatura, Instant cuando) {
        }
        Map<String, Senal> ultima = new HashMap<>();
        var consumidor = new Object() {
            void ver(String t, String temperatura, Instant cuando) {
                if (temperatura == null || cuando == null) return;
                Senal previa = ultima.get(t);
                if (previa == null || cuando.isAfter(previa.cuando())) ultima.put(t, new Senal(temperatura, cuando));
            }
        };
        rango("select l.t, lc.temperatura, lc.actualizada_en from " + SOLO_TELEFONOS + " l join crm.lead_calificacion lc"
                + " on lc.telefono_normalizado = l.t where lc.marca_id = :m", x, desde, hasta).param("m", x.marcaId()).query((rs, n) -> {
            consumidor.ver(rs.getString(1), rs.getString(2), instante(rs, 3));
            return 0;
        }).list();
        rango("select l.t, i.temperatura, i.ultimo_contacto from " + SOLO_TELEFONOS + " l join crm.interesado i"
                + " on i.telefono_normalizado = l.t where i.evento_id = :e", x, desde, hasta).param("e", x.eventoId()).query((rs, n) -> {
            consumidor.ver(rs.getString(1), rs.getString(2), instante(rs, 3));
            return 0;
        }).list();
        Set<String> calientes = new HashSet<>();
        ultima.forEach((t, s) -> {
            if ("CALIENTE".equals(s.temperatura())) calientes.add(t);
        });
        return calientes;
    }

    @Override
    public List<Gasto> gasto(UUID campanaId, LocalDate desde, LocalDate hasta) {
        return jdbc.sql("select variante_id, dia, monto, origen from crm.anuncio_gasto where campana_id = ? and dia >= ? and dia <= ? order by dia, id")
                .params(campanaId, Date.valueOf(desde), Date.valueOf(hasta)).query((rs, n) -> new Gasto(rs.getObject(1, UUID.class),
                        rs.getObject(2, LocalDate.class), rs.getBigDecimal(3), rs.getString(4))).list();
    }
}
