package com.renaser.crm.renaser_crm.grupos;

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

/** {@code crm.grupo_whatsapp} por SQL. Las listas son {@code text ARRAY}, que también acepta H2. */
@Repository
public class GruposRepository {

    private static final String COLUMNAS = """
            id, nombre, enlace, ciudades, ciudades_texto, fuera_del_peru, activo, revision, creado_por, creado_en,
            actualizado_en""";

    private final JdbcClient jdbc;

    public GruposRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Los activos primero, por nombre; luego los apagados. */
    public List<GrupoWhatsapp> todos() {
        return jdbc.sql("select " + COLUMNAS + " from crm.grupo_whatsapp order by activo desc, lower(nombre), id")
                .query((rs, i) -> leer(rs)).list();
    }

    public Optional<GrupoWhatsapp> buscar(UUID id) {
        return jdbc.sql("select " + COLUMNAS + " from crm.grupo_whatsapp where id = ?").param(id)
                .query((rs, i) -> leer(rs)).optional();
    }

    /** Bloquea toda la tabla (son pocas filas): dos cambios a la vez no se pisan ni rompen la unicidad. */
    public List<GrupoWhatsapp> bloquearTodos() {
        return jdbc.sql("select " + COLUMNAS + " from crm.grupo_whatsapp for update").query((rs, i) -> leer(rs)).list();
    }

    public void insertar(GrupoWhatsapp g) {
        jdbc.sql("insert into crm.grupo_whatsapp (" + COLUMNAS + ") values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")
                .params(g.id(), g.nombre(), g.enlace(), g.ciudades().toArray(String[]::new),
                        g.ciudadesTexto().toArray(String[]::new), g.fueraDelPeru(), g.activo(), g.revision(),
                        g.creadoPor(), fecha(g.creadoEn()), fecha(g.actualizadoEn()))
                .update();
    }

    public boolean actualizar(GrupoWhatsapp g, long revisionVista) {
        return jdbc.sql("""
                update crm.grupo_whatsapp set nombre = ?, enlace = ?, ciudades = ?, ciudades_texto = ?, fuera_del_peru = ?,
                activo = ?, revision = ?, actualizado_en = ? where id = ? and revision = ?
                """)
                .params(g.nombre(), g.enlace(), g.ciudades().toArray(String[]::new), g.ciudadesTexto().toArray(String[]::new),
                        g.fueraDelPeru(), g.activo(), g.revision(), fecha(g.actualizadoEn()), g.id(), revisionVista)
                .update() == 1;
    }

    public void borrar(UUID id) {
        jdbc.sql("delete from crm.grupo_whatsapp where id = ?").param(id).update();
    }

    /** Cuántas campañas y eventos lo tienen asignado. */
    public EnUso enUso(UUID id) {
        long campanas = jdbc.sql("select count(*) from crm.campana where grupo_whatsapp_id = ?").param(id)
                .query(Long.class).single();
        long eventos = jdbc.sql("select count(*) from crm.evento where grupo_whatsapp_id = ?").param(id)
                .query(Long.class).single();
        return new EnUso(campanas, eventos);
    }

    public record EnUso(long campanas, long eventos) {
        public boolean alguno() {
            return campanas + eventos > 0;
        }
    }

    private static GrupoWhatsapp leer(ResultSet rs) throws SQLException {
        return new GrupoWhatsapp(rs.getObject("id", UUID.class), rs.getString("nombre"), rs.getString("enlace"),
                lista(rs.getArray("ciudades")), lista(rs.getArray("ciudades_texto")), rs.getBoolean("fuera_del_peru"),
                rs.getBoolean("activo"), rs.getLong("revision"), rs.getString("creado_por"),
                JdbcFechas.instante(rs, "creado_en"), JdbcFechas.instante(rs, "actualizado_en"));
    }

    private static List<String> lista(Array arreglo) throws SQLException {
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
