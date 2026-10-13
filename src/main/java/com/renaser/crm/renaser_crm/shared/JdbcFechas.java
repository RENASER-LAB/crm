package com.renaser.crm.renaser_crm.shared;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;

/** PostgreSQL JDBC no implementa getObject(..., Instant.class); conservar el instante UTC. */
public final class JdbcFechas {
    private JdbcFechas() { }
    public static Instant instante(ResultSet rs, int columna) throws SQLException {
        Timestamp t = rs.getTimestamp(columna);
        return t == null ? null : t.toInstant();
    }
    public static Instant instante(ResultSet rs, String columna) throws SQLException {
        Timestamp t = rs.getTimestamp(columna);
        return t == null ? null : t.toInstant();
    }
}
