package com.renaser.crm.renaser_crm.pagos.infra;

import static com.renaser.crm.renaser_crm.pagos.infra.OrdenesPagoJdbc.instante;
import static com.renaser.crm.renaser_crm.pagos.infra.OrdenesPagoJdbc.ts;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.renaser.crm.renaser_crm.pagos.aplicacion.CuentasCobro;
import com.renaser.crm.renaser_crm.pagos.dominio.CuentaCobro;
import com.renaser.crm.renaser_crm.pagos.dominio.MetodoPago;

@Repository
class CuentasCobroJdbc implements CuentasCobro {

    private static final String COLUMNAS =
            "id, proveedor, alias, referencia_credenciales, datos_abono, vigente_desde, vigente_hasta, metodos";

    private final JdbcClient jdbc;

    CuentasCobroJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<CuentaCobro> activa() {
        return jdbc.sql("select " + COLUMNAS + " from crm.cuenta_cobro where unica_activa = 1")
                .query(CuentasCobroJdbc::cuenta).optional();
    }

    @Override
    public Optional<CuentaCobro> porId(UUID id) {
        return jdbc.sql("select " + COLUMNAS + " from crm.cuenta_cobro where id = ?")
                .param(id).query(CuentasCobroJdbc::cuenta).optional();
    }

    @Override
    public void insertar(CuentaCobro c) {
        jdbc.sql("insert into crm.cuenta_cobro (" + COLUMNAS + ", unica_activa) values (?, ?, ?, ?, ?, ?, ?, ?, ?)")
                .params(c.id(), c.proveedor(), c.alias(), c.referenciaCredenciales(), c.datosAbono(),
                        ts(c.vigenteDesde()), ts(c.vigenteHasta()), MetodoPago.escribir(c.metodos()), c.activa() ? 1 : null)
                .update();
    }

    @Override
    public void retirar(CuentaCobro retirada) {
        jdbc.sql("update crm.cuenta_cobro set vigente_hasta = ?, unica_activa = null where id = ?")
                .params(ts(retirada.vigenteHasta()), retirada.id())
                .update();
    }

    @Override
    public List<CuentaCobro> historial() {
        return jdbc.sql("select " + COLUMNAS + " from crm.cuenta_cobro order by unica_activa nulls last, vigente_desde desc")
                .query(CuentasCobroJdbc::cuenta).list();
    }

    private static CuentaCobro cuenta(ResultSet rs, int fila) throws SQLException {
        return new CuentaCobro(rs.getObject("id", UUID.class), rs.getString("proveedor"), rs.getString("alias"),
                rs.getString("referencia_credenciales"), rs.getString("datos_abono"), instante(rs, "vigente_desde"),
                instante(rs, "vigente_hasta"), MetodoPago.leer(rs.getString("metodos")));
    }
}
