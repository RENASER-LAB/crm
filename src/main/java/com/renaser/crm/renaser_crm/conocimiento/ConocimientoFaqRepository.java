package com.renaser.crm.renaser_crm.conocimiento;

import com.renaser.crm.renaser_crm.shared.JdbcFechas;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * {@code crm.conocimiento_faq} por SQL. {@code palabras} es {@code text ARRAY} (lo que también acepta
 * H2): se escribe como {@code String[]} y se lee con {@link java.sql.Array}.
 */
@Repository
public class ConocimientoFaqRepository {

    private static final String COLUMNAS = """
            id, pregunta, palabras, respuesta, revision, retirada, aprobada_por, aprobada_en, importada_de, publico, marca_id""";

    private final JdbcClient jdbc;

    public ConocimientoFaqRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Las generales (sin marca). Las vigentes primero, de la más reciente a la más antigua; luego las retiradas. */
    public List<ConocimientoFaq> todas() {
        return jdbc.sql("select " + COLUMNAS + " from crm.conocimiento_faq where marca_id is null"
                + " order by retirada, aprobada_en desc, id desc").query((rs, i) -> leer(rs)).list();
    }

    /** El cerebro de una marca, en el mismo orden. Nunca mezcla las generales ni las de otra marca. */
    public List<ConocimientoFaq> deLaMarca(UUID marcaId) {
        return jdbc.sql("select " + COLUMNAS + " from crm.conocimiento_faq where marca_id = ?"
                + " order by retirada, aprobada_en desc, id desc").param(marcaId).query((rs, i) -> leer(rs)).list();
    }

    /**
     * Si la marca existe y si está archivada. Se lee con SQL propio para no importar el módulo de marcas.
     *
     * @return vacío si no existe; {@code true} si está archivada
     */
    public Optional<Boolean> marcaArchivada(UUID marcaId) {
        return jdbc.sql("select archivada_en is not null from crm.marca where id = ?").param(marcaId)
                .query(Boolean.class).optional();
    }

    public Optional<ConocimientoFaq> buscar(UUID id) {
        return jdbc.sql("select " + COLUMNAS + " from crm.conocimiento_faq where id = ?").param(id)
                .query((rs, i) -> leer(rs)).optional();
    }

    /** La fila bloqueada hasta el final de la transacción: dos cambios a la vez no se pisan. */
    public Optional<ConocimientoFaq> bloquear(UUID id) {
        return jdbc.sql("select " + COLUMNAS + " from crm.conocimiento_faq where id = ? for update").param(id)
                .query((rs, i) -> leer(rs)).optional();
    }

    public void insertar(ConocimientoFaq f) {
        jdbc.sql("insert into crm.conocimiento_faq (" + COLUMNAS + ") values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")
                .params(f.id(), f.pregunta(), f.palabras().toArray(String[]::new), f.respuesta(), f.revision(), f.retirada(),
                        f.aprobadaPor(), fecha(f.aprobadaEn()), f.importadaDe(), f.publico(), f.marcaId())
                .update();
    }

    /** Guarda el cambio solo si nadie se adelantó: devuelve {@code false} si la revisión ya no es la vista. */
    public boolean actualizar(ConocimientoFaq f, long revisionVista) {
        return jdbc.sql("""
                        update crm.conocimiento_faq set pregunta = ?, palabras = ?, respuesta = ?, revision = ?, retirada = ?,
                        aprobada_por = ?, aprobada_en = ?, publico = ? where id = ? and revision = ?
                        """)
                .params(f.pregunta(), f.palabras().toArray(String[]::new), f.respuesta(), f.revision(), f.retirada(),
                        f.aprobadaPor(), fecha(f.aprobadaEn()), f.publico(), f.id(), revisionVista)
                .update() == 1;
    }

    private static ConocimientoFaq leer(ResultSet rs) throws SQLException {
        return new ConocimientoFaq(rs.getObject("id", UUID.class), rs.getString("pregunta"), palabras(rs.getArray("palabras")),
                rs.getString("respuesta"), rs.getLong("revision"), rs.getBoolean("retirada"), rs.getString("aprobada_por"),
                JdbcFechas.instante(rs, "aprobada_en"), rs.getString("importada_de"), rs.getString("publico"),
                rs.getObject("marca_id", UUID.class));
    }

    private static List<String> palabras(Array arreglo) throws SQLException {
        if (arreglo == null) return List.of();
        Object[] valores = (Object[]) arreglo.getArray();
        List<String> lista = new ArrayList<>(valores.length);
        for (Object v : valores) if (v != null) lista.add(v.toString());
        return lista;
    }

    private static OffsetDateTime fecha(Instant instante) {
        return instante == null ? null : OffsetDateTime.ofInstant(instante, ZoneOffset.UTC);
    }
}
