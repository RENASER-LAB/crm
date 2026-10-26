package com.renaser.crm.renaser_crm.pagos.infra;

import static com.renaser.crm.renaser_crm.pagos.infra.OrdenesPagoJdbc.ts;

import java.time.Instant;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.renaser.crm.renaser_crm.pagos.aplicacion.AvisosPago;

@Repository
class AvisosPagoJdbc implements AvisosPago {

    private final JdbcClient jdbc;

    AvisosPagoJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** {@code ON CONFLICT DO NOTHING}: un repetido no aborta la transacción (en PostgreSQL una violación sí lo haría). */
    @Override
    public boolean registrar(String proveedor, UUID cuentaCobroId, String idAviso, String cuerpo, Instant ahora) {
        return jdbc.sql("""
                        insert into crm.aviso_pago (id, proveedor, cuenta_cobro_id, id_aviso, cuerpo, recibido_en)
                        values (?, ?, ?, ?, ?, ?) on conflict (proveedor, id_aviso) do nothing""")
                .params(UUID.randomUUID(), proveedor, cuentaCobroId, idAviso, cuerpo, ts(ahora))
                .update() == 1;
    }

    @Override
    public void anotarResultado(String proveedor, String idAviso, String resultado, UUID ordenId) {
        jdbc.sql("update crm.aviso_pago set resultado = ?, orden_id = ? where proveedor = ? and id_aviso = ?")
                .params(resultado, ordenId, proveedor, idAviso)
                .update();
    }
}
