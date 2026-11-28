package com.renaser.crm.renaser_crm.clientes.infraestructura;

import static com.renaser.crm.renaser_crm.shared.JdbcFechas.instante;

import com.renaser.crm.renaser_crm.clientes.aplicacion.RepositorioDeClientes;
import com.renaser.crm.renaser_crm.clientes.dominio.ClienteDeMarca;
import com.renaser.crm.renaser_crm.clientes.dominio.OrigenDeCliente;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** SQL de {@code cliente_marca} y {@code cliente_sync} (V70). Sin reglas de negocio. */
@Repository
public class ClientesJdbc implements RepositorioDeClientes {

    private static final String COLUMNAS = "id, marca_id, telefono_normalizado, programa, comprado_en, nota, origen, campana_id, creado_por,"
            + " creada_en, actualizada_en";

    private final JdbcClient jdbc;

    public ClientesJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static ClienteDeMarca cliente(ResultSet rs, int n) throws SQLException {
        Date compra = rs.getDate("comprado_en");
        return new ClienteDeMarca(rs.getObject("id", UUID.class), rs.getObject("marca_id", UUID.class), rs.getString("telefono_normalizado"),
                rs.getString("programa"), compra == null ? null : compra.toLocalDate(), rs.getString("nota"),
                OrigenDeCliente.valueOf(rs.getString("origen")), rs.getObject("campana_id", UUID.class), rs.getString("creado_por"),
                instante(rs, "creada_en"), instante(rs, "actualizada_en"));
    }

    private static Timestamp ts(Instant i) {
        return i == null ? null : Timestamp.from(i);
    }

    private static Date fecha(LocalDate f) {
        return f == null ? null : Date.valueOf(f);
    }

    @Override
    public Optional<ClienteDeMarca> cliente(UUID marcaId, String telefono, String programa) {
        return jdbc.sql("select " + COLUMNAS + " from crm.cliente_marca where marca_id = ? and telefono_normalizado = ? and programa = ?")
                .params(marcaId, telefono, programa).query(ClientesJdbc::cliente).optional();
    }

    @Override
    public Optional<ClienteDeMarca> cliente(UUID id) {
        return jdbc.sql("select " + COLUMNAS + " from crm.cliente_marca where id = ?").param(id).query(ClientesJdbc::cliente).optional();
    }

    @Override
    public void insertar(ClienteDeMarca c) {
        jdbc.sql("insert into crm.cliente_marca (" + COLUMNAS + ") values (?,?,?,?,?,?,?,?,?,?,?)")
                .params(c.id(), c.marcaId(), c.telefono(), c.programa(), fecha(c.compradoEn()), c.nota(), c.origen().name(), c.campanaId(),
                        c.creadoPor(), ts(c.creadaEn()), ts(c.actualizadaEn())).update();
    }

    @Override
    public void actualizar(ClienteDeMarca c) {
        jdbc.sql("update crm.cliente_marca set comprado_en = ?, nota = ?, actualizada_en = ? where id = ?")
                .params(fecha(c.compradoEn()), c.nota(), ts(c.actualizadaEn()), c.id()).update();
    }

    @Override
    public void borrar(UUID id) {
        jdbc.sql("delete from crm.cliente_marca where id = ?").param(id).update();
    }

    private static String filtro(String q) {
        return q == null || q.isBlank() ? "" : " and (lower(programa) like :q or telefono_normalizado like :t)";
    }

    /** Un patrón para buscar por teléfono; sin dígitos en la búsqueda no calza con nada (no con todo). */
    private static String digitos(String q) {
        String d = q.replaceAll("\\D", "");
        return d.isEmpty() ? "sin-coincidencia" : "%" + d + "%";
    }

    @Override
    public List<ClienteDeMarca> deLaMarca(UUID marcaId, String q, int desde, int cantidad) {
        var consulta = jdbc.sql("select " + COLUMNAS + " from crm.cliente_marca where marca_id = :marca" + filtro(q)
                + " order by lower(programa), telefono_normalizado, id limit " + cantidad + " offset " + desde).param("marca", marcaId);
        if (q != null && !q.isBlank()) consulta = consulta.param("q", "%" + q.strip().toLowerCase() + "%").param("t", digitos(q));
        return consulta.query(ClientesJdbc::cliente).list();
    }

    @Override
    public long contarDeLaMarca(UUID marcaId, String q) {
        var consulta = jdbc.sql("select count(*) from crm.cliente_marca where marca_id = :marca" + filtro(q)).param("marca", marcaId);
        if (q != null && !q.isBlank()) consulta = consulta.param("q", "%" + q.strip().toLowerCase() + "%").param("t", digitos(q));
        return consulta.query(Long.class).single();
    }

    @Override
    public List<ClienteDeMarca> dePersona(String telefono) {
        return jdbc.sql("select " + COLUMNAS + " from crm.cliente_marca where telefono_normalizado = ? order by programa").param(telefono)
                .query(ClientesJdbc::cliente).list();
    }

    @Override
    public List<ClienteDeMarca> todosDeLaMarca(UUID marcaId) {
        return jdbc.sql("select " + COLUMNAS + " from crm.cliente_marca where marca_id = ? order by id").param(marcaId)
                .query(ClientesJdbc::cliente).list();
    }

    @Override
    public void encolar(UUID marcaId, String telefono, String programa, String accion, LocalDate compradoEn, Instant ahora) {
        jdbc.sql("insert into crm.cliente_sync (id, marca_id, telefono_normalizado, programa, accion, comprado_en, creada_en) values (?,?,?,?,?,?,?)")
                .params(Uuid7.nuevo(), marcaId, telefono, programa, accion, fecha(compradoEn), ts(ahora)).update();
    }

    @Override
    public List<Pendiente> pendientes(int limite) {
        return jdbc.sql("select id, marca_id, telefono_normalizado, programa, accion, comprado_en, intentos from crm.cliente_sync"
                + " where enviada_en is null order by creada_en, id limit " + limite).query((rs, n) -> {
            Date c = rs.getDate("comprado_en");
            return new Pendiente(rs.getObject("id", UUID.class), rs.getObject("marca_id", UUID.class), rs.getString("telefono_normalizado"),
                    rs.getString("programa"), rs.getString("accion"), c == null ? null : c.toLocalDate(), rs.getInt("intentos"));
        }).list();
    }

    @Override
    public void marcarEnviadas(List<UUID> ids, Instant ahora) {
        for (UUID id : ids) jdbc.sql("update crm.cliente_sync set enviada_en = ? where id = ?").params(ts(ahora), id).update();
    }

    @Override
    public void sumarIntento(List<UUID> ids) {
        for (UUID id : ids) jdbc.sql("update crm.cliente_sync set intentos = intentos + 1 where id = ?").param(id).update();
    }
}
