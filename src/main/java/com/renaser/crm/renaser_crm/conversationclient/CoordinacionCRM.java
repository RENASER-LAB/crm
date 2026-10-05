package com.renaser.crm.renaser_crm.conversationclient;

import javax.sql.DataSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Exclusión persistente durante la transacción de negocio; no espera HTTP ni IA. */
@Component
public class CoordinacionCRM {
    private final JdbcClient jdbc;
    private final boolean postgres;
    public CoordinacionCRM(JdbcClient jdbc, DataSource origen) throws java.sql.SQLException {
        this.jdbc = jdbc;
        try (var con = origen.getConnection()) {
            postgres = con.getMetaData().getDatabaseProductName().equals("PostgreSQL");
        }
    }
    public void bloquear(String ambito) {
        jdbc.sql(postgres ? "insert into crm.conversacion_cerrojo (ambito) values (?) on conflict do nothing"
                : "merge into crm.conversacion_cerrojo (ambito) key(ambito) values (?)").param(ambito).update();
        jdbc.sql("select ambito from crm.conversacion_cerrojo where ambito = ? for update")
                .param(ambito).query(String.class).single();
    }
}
