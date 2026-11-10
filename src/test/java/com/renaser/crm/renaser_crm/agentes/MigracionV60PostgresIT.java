package com.renaser.crm.renaser_crm.agentes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/**
 * V60 en un PostgreSQL real (spec 032, FR-001): las pruebas de siempre corren sobre H2, que le pone otro nombre al CHECK sin
 * nombre de V56; aquí se comprueba con el motor de producción. Migra hasta V59, deja una tarea con alcance {@code PROYECTO},
 * migra V60 en adelante y verifica que quedó {@code MARCA} y que el CHECK nuevo rechaza {@code PROYECTO}.
 *
 * <p>Solo corre con {@code TEST_V60_JDBC_URL} (una base <b>vacía y propia</b>, por ejemplo {@code renaser_crm_032v60} en el
 * contenedor de ensayo 15435), {@code TEST_V60_USUARIO} y {@code TEST_V60_CLAVE}. Sin ellas se omite. La base se borra a
 * mano al terminar.
 */
@EnabledIfEnvironmentVariable(named = "TEST_V60_JDBC_URL", matches = ".+")
class MigracionV60PostgresIT {

    @Test
    @DisplayName("V60 en PostgreSQL: PROYECTO pasa a MARCA y el CHECK nuevo rechaza PROYECTO")
    void alcanceMarca() throws Exception {
        String url = System.getenv("TEST_V60_JDBC_URL");
        String usuario = System.getenv().getOrDefault("TEST_V60_USUARIO", "conversation_crm");
        String clave = System.getenv().getOrDefault("TEST_V60_CLAVE", "solo-desarrollo");
        var configuracion = Flyway.configure().dataSource(url, usuario, clave).schemas("crm").defaultSchema("crm")
                .locations("classpath:db/migration").cleanDisabled(false);

        configuracion.target("59").load().migrate();
        UUID tarea = UUID.randomUUID();
        try (Connection c = DriverManager.getConnection(url, usuario, clave); Statement s = c.createStatement()) {
            s.execute("SET statement_timeout='30s'");
            s.execute("INSERT INTO crm.agente_tarea (id, tipo, alcance_tipo, alcance_id, desde, hasta, estado, intentos,"
                    + " regenerar, creada_en, actualizada_en) VALUES ('" + tarea + "', 'PROYECTO', 'PROYECTO', '"
                    + UUID.randomUUID() + "', '2026-11-02', '2026-11-08', 'LISTA', 0, false, now(), now())");
        }

        configuracion.target("latest").load().migrate();

        try (Connection c = DriverManager.getConnection(url, usuario, clave); Statement s = c.createStatement()) {
            s.execute("SET statement_timeout='30s'");
            try (var rs = s.executeQuery("SELECT alcance_tipo FROM crm.agente_tarea WHERE id = '" + tarea + "'")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString(1)).isEqualTo("MARCA");
            }
            assertThatThrownBy(() -> s.execute("INSERT INTO crm.agente_tarea (id, tipo, alcance_tipo, alcance_id, desde, hasta,"
                    + " estado, intentos, regenerar, creada_en, actualizada_en) VALUES ('" + UUID.randomUUID()
                    + "', 'PROYECTO', 'PROYECTO', '" + UUID.randomUUID() + "', '2026-11-09', '2026-11-15', 'LISTA', 0,"
                    + " false, now(), now())")).isInstanceOf(SQLException.class).hasMessageContaining("ck_agente_tarea_alcance");
            // EVENTO y MARCA siguen valiendo.
            for (String alcance : new String[] {"EVENTO", "MARCA", "CUENTA"}) {
                s.execute("INSERT INTO crm.agente_tarea (id, tipo, alcance_tipo, alcance_id, desde, hasta, estado, intentos,"
                        + " regenerar, creada_en, actualizada_en) VALUES ('" + UUID.randomUUID() + "', 'PROYECTO', '" + alcance
                        + "', '" + UUID.randomUUID() + "', '2026-12-07', '2026-12-13', 'LISTA', 0, false, now(), now())");
            }
            try (var rs = s.executeQuery("SELECT count(*) FROM crm.agente_mejora")) {
                assertThat(rs.next()).isTrue(); // V61 existe
            }
        }
    }
}
