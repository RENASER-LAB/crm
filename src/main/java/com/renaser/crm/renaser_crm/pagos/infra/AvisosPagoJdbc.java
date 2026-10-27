package com.renaser.crm.renaser_crm.pagos.infra;

import static com.renaser.crm.renaser_crm.pagos.infra.OrdenesPagoJdbc.ts;

import java.sql.SQLException;
import java.time.Instant;
import java.util.UUID;

import javax.sql.DataSource;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.renaser.crm.renaser_crm.pagos.aplicacion.AvisosPago;

@Repository
class AvisosPagoJdbc implements AvisosPago {

    private final JdbcClient jdbc;
    private final boolean postgres;

    AvisosPagoJdbc(JdbcClient jdbc, DataSource origen) throws SQLException {
        this.jdbc = jdbc;
        try (var con = origen.getConnection()) {
            postgres = con.getMetaData().getDatabaseProductName().equals("PostgreSQL");
        }
    }

    /**
     * {@code ON CONFLICT DO NOTHING}: un repetido no aborta la transacción (en PostgreSQL una violación sí lo haría).
     * H2 (las pruebas) no lo entiende: ahí se inserta solo si no existe, que basta sin concurrencia.
     */
    @Override
    public boolean registrar(String proveedor, UUID cuentaCobroId, String idAviso, String cuerpo, Instant ahora) {
        if (postgres) {
            return jdbc.sql("""
                            insert into crm.aviso_pago (id, proveedor, cuenta_cobro_id, id_aviso, cuerpo, recibido_en)
                            values (?, ?, ?, ?, ?, ?) on conflict (proveedor, id_aviso) do nothing""")
                    .params(UUID.randomUUID(), proveedor, cuentaCobroId, idAviso, cuerpo, ts(ahora))
                    .update() == 1;
        }
        return jdbc.sql("""
                        insert into crm.aviso_pago (id, proveedor, cuenta_cobro_id, id_aviso, cuerpo, recibido_en)
                        select ?, ?, ?, ?, ?, ? where not exists
                            (select 1 from crm.aviso_pago where proveedor = ? and id_aviso = ?)""")
                .params(UUID.randomUUID(), proveedor, cuentaCobroId, idAviso, cuerpo, ts(ahora), proveedor, idAviso)
                .update() == 1;
    }

    @Override
    public void anotarResultado(String proveedor, String idAviso, String resultado, UUID ordenId) {
        jdbc.sql("update crm.aviso_pago set resultado = ?, orden_id = ? where proveedor = ? and id_aviso = ?")
                .params(resultado, ordenId, proveedor, idAviso)
                .update();
    }
}
