package db.migration;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/**
 * Agentes por marca (specs/032-agentes-por-marca, FR-001): el valor de alcance {@code PROYECTO} de la spec 028 pasa a
 * {@code MARCA}. El CHECK de {@code agente_tarea.alcance_tipo} de V56 no tiene nombre (PostgreSQL y H2 le ponen uno
 * distinto cada uno), así que esta migración lo busca por lo que dice, lo reemplaza por uno con nombre y pasa las filas
 * que hubiera. Es Java solo por eso: el resto de la spec es SQL aditivo en V61. Sirve igual en PostgreSQL y en H2.
 */
public class V60__AlcanceDeAgentesMarca extends BaseJavaMigration {

    @Override
    public void migrate(Context contexto) throws Exception {
        Connection c = contexto.getConnection();
        List<String> viejos = checksDelAlcance(c);
        try (Statement s = c.createStatement()) {
            for (String nombre : viejos) {
                s.execute("ALTER TABLE agente_tarea DROP CONSTRAINT \"" + nombre.replace("\"", "\"\"") + "\"");
            }
            s.execute("UPDATE agente_tarea SET alcance_tipo = 'MARCA' WHERE alcance_tipo = 'PROYECTO'");
            s.execute("ALTER TABLE agente_tarea ADD CONSTRAINT ck_agente_tarea_alcance "
                    + "CHECK (alcance_tipo IN ('EVENTO', 'MARCA', 'CUENTA'))");
        }
    }

    /** Los CHECK de {@code agente_tarea} que nombran {@code alcance_tipo} y todavía aceptan {@code PROYECTO}. */
    private static List<String> checksDelAlcance(Connection c) throws SQLException {
        String sql = """
                SELECT tc.constraint_name, cc.check_clause
                FROM information_schema.table_constraints tc
                JOIN information_schema.check_constraints cc
                  ON cc.constraint_schema = tc.constraint_schema AND cc.constraint_name = tc.constraint_name
                WHERE lower(tc.table_schema) = lower(?) AND lower(tc.table_name) = 'agente_tarea'
                  AND tc.constraint_type = 'CHECK'""";
        List<String> nombres = new ArrayList<>();
        try (PreparedStatement p = c.prepareStatement(sql)) {
            p.setString(1, c.getSchema());
            try (ResultSet rs = p.executeQuery()) {
                while (rs.next()) {
                    String clausula = rs.getString(2).toLowerCase(Locale.ROOT);
                    if (clausula.contains("alcance_tipo") && clausula.contains("proyecto")) {
                        nombres.add(rs.getString(1));
                    }
                }
            }
        }
        return nombres;
    }
}
