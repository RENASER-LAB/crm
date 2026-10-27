package com.renaser.crm.renaser_crm.pagos.infra;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.renaser.crm.renaser_crm.pagos.aplicacion.OrdenesPago;
import com.renaser.crm.renaser_crm.pagos.dominio.CodigoOrden;
import com.renaser.crm.renaser_crm.pagos.dominio.DatosFiscales;
import com.renaser.crm.renaser_crm.pagos.dominio.Dinero;
import com.renaser.crm.renaser_crm.pagos.dominio.EstadoOrden;
import com.renaser.crm.renaser_crm.pagos.dominio.Instruccion;
import com.renaser.crm.renaser_crm.pagos.dominio.MetodoPago;
import com.renaser.crm.renaser_crm.pagos.dominio.OrdenPago;

/** {@link OrdenesPago} sobre {@code crm.orden_pago}, con SQL a la vista: el dominio no lleva anotaciones de JPA. */
@Repository
class OrdenesPagoJdbc implements OrdenesPago {

    private static final String COLUMNAS = """
            id, codigo, asistente_id, campana_id, evento_id, cuenta_cobro_id, proveedor, monto, moneda, estado,
            clave_idempotencia, creada_en, vence_en, referencia_proveedor, instruccion_tipo, instruccion_valor,
            instruccion_texto, pagada_en, medio, numero_operacion, doc_tipo, doc_numero, razon_social, metodo, referencia_cip,
            cip_texto, cip_vence_en, intentos_yape, yape_compra, yape_estado, yape_desde""";

    private final JdbcClient jdbc;

    OrdenesPagoJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insertar(OrdenPago o) {
        DatosFiscales f = o.datosFiscales();
        Instruccion i = o.instruccion();
        jdbc.sql("insert into crm.orden_pago (" + COLUMNAS + ", pendiente_clave, actualizada_en) values "
                        + "(:id, :codigo, :asistente, :campana, :evento, :cuenta, :proveedor, :monto, :moneda, :estado, "
                        + ":clave, :creada, :vence, :referencia, :itipo, :ivalor, :itexto, :pagada, :medio, :operacion, "
                        + ":doctipo, :docnumero, :razon, :metodo, :cip, :ciptexto, :cipvence, :intentos, :ycompra, :yestado, :ydesde, :pendiente, :actualizada)")
                .param("id", o.id()).param("codigo", o.codigo().valor()).param("asistente", o.asistenteId())
                .param("campana", o.campanaId()).param("evento", o.eventoId()).param("cuenta", o.cuentaCobroId())
                .param("proveedor", o.proveedor()).param("monto", o.importe().monto())
                .param("moneda", o.importe().moneda().getCurrencyCode()).param("estado", o.estado().name())
                .param("clave", o.claveIdempotencia()).param("creada", ts(o.creadaEn())).param("vence", ts(o.venceEn()))
                .param("referencia", o.referenciaProveedor())
                .param("itipo", i == null ? null : i.tipo().name()).param("ivalor", i == null ? null : i.valor())
                .param("itexto", i == null ? null : i.textoParaPersona())
                .param("pagada", ts(o.pagadaEn())).param("medio", o.medio()).param("operacion", o.numeroOperacion())
                .param("doctipo", f == null ? null : f.tipo().name()).param("docnumero", f == null ? null : f.numero())
                .param("razon", f == null ? null : f.razonSocial())
                .param("metodo", o.metodo() == null ? null : o.metodo().name()).param("cip", o.referenciaCip())
                .param("ciptexto", o.instruccionCip() == null ? null : o.instruccionCip().textoParaPersona())
                .param("cipvence", o.instruccionCip() == null ? null : ts(o.instruccionCip().venceEn()))
                .param("intentos", o.intentosYape()).param("ycompra", o.yapeCompra())
                .param("yestado", o.yapeEstado()).param("ydesde", ts(o.yapeDesde()))
                .param("pendiente", pendienteClave(o)).param("actualizada", ts(Instant.now()))
                .update();
    }

    @Override
    public void actualizar(OrdenPago o) {
        Instruccion i = o.instruccion();
        jdbc.sql("""
                        update crm.orden_pago set estado = :estado, vence_en = :vence, referencia_proveedor = :referencia,
                          instruccion_tipo = :itipo, instruccion_valor = :ivalor, instruccion_texto = :itexto,
                          pagada_en = :pagada, medio = :medio, numero_operacion = :operacion, metodo = :metodo,
                          referencia_cip = :cip, cip_texto = :ciptexto, cip_vence_en = :cipvence, intentos_yape = :intentos, yape_compra = :ycompra, yape_estado = :yestado,
                          yape_desde = :ydesde, pendiente_clave = :pendiente, actualizada_en = :actualizada
                        where id = :id""")
                .param("id", o.id()).param("estado", o.estado().name()).param("vence", ts(o.venceEn()))
                .param("referencia", o.referenciaProveedor())
                .param("itipo", i == null ? null : i.tipo().name()).param("ivalor", i == null ? null : i.valor())
                .param("itexto", i == null ? null : i.textoParaPersona())
                .param("pagada", ts(o.pagadaEn())).param("medio", o.medio()).param("operacion", o.numeroOperacion())
                .param("metodo", o.metodo() == null ? null : o.metodo().name()).param("cip", o.referenciaCip())
                .param("ciptexto", o.instruccionCip() == null ? null : o.instruccionCip().textoParaPersona())
                .param("cipvence", o.instruccionCip() == null ? null : ts(o.instruccionCip().venceEn()))
                .param("intentos", o.intentosYape()).param("ycompra", o.yapeCompra())
                .param("yestado", o.yapeEstado()).param("ydesde", ts(o.yapeDesde()))
                .param("pendiente", pendienteClave(o)).param("actualizada", ts(Instant.now()))
                .update();
    }

    @Override
    public Optional<OrdenPago> porId(UUID id) {
        return jdbc.sql("select " + COLUMNAS + " from crm.orden_pago where id = ?")
                .param(id).query(OrdenesPagoJdbc::orden).optional();
    }

    @Override
    public Optional<OrdenPago> paraActualizar(UUID id) {
        return jdbc.sql("select " + COLUMNAS + " from crm.orden_pago where id = ? for update")
                .param(id).query(OrdenesPagoJdbc::orden).optional();
    }

    @Override
    public Optional<OrdenPago> porCodigo(String codigo) {
        return jdbc.sql("select " + COLUMNAS + " from crm.orden_pago where codigo = ?")
                .param(codigo).query(OrdenesPagoJdbc::orden).optional();
    }

    @Override
    public Optional<OrdenPago> porReferencia(String proveedor, String referencia) {
        return jdbc.sql("select " + COLUMNAS + " from crm.orden_pago where proveedor = ? and (referencia_proveedor = ? or referencia_cip = ?)")
                .params(proveedor, referencia, referencia).query(OrdenesPagoJdbc::orden).optional();
    }

    @Override
    public Optional<OrdenPago> pendienteDe(UUID asistenteId, UUID campanaId) {
        return jdbc.sql("select " + COLUMNAS + " from crm.orden_pago where pendiente_clave = ?")
                .param(asistenteId + ":" + campanaId).query(OrdenesPagoJdbc::orden).optional();
    }

    @Override
    public List<OrdenPago> pendientesCreadasEntre(Instant desde, Instant hasta, int limite) {
        return jdbc.sql("select " + COLUMNAS + " from crm.orden_pago where estado = 'PENDIENTE'"
                        + " and creada_en >= ? and creada_en < ? order by creada_en limit ?")
                .params(ts(desde), ts(hasta), limite).query(OrdenesPagoJdbc::orden).list();
    }

    @Override
    public List<OrdenPago> vencidasSinMarcar(Instant ahora, int limite) {
        return jdbc.sql("select " + COLUMNAS + " from crm.orden_pago where estado = 'PENDIENTE' and vence_en <= ?"
                        + " order by vence_en limit ?")
                .params(ts(ahora), limite).query(OrdenesPagoJdbc::orden).list();
    }

    @Override
    public boolean tienePagada(UUID asistenteId) {
        return jdbc.sql("select count(*) from crm.orden_pago where asistente_id = ? and estado = 'PAGADA'")
                .param(asistenteId).query(Long.class).single() > 0;
    }

    @Override
    public List<OrdenPago> deAsistente(UUID asistenteId) {
        return jdbc.sql("select " + COLUMNAS + " from crm.orden_pago where asistente_id = ? order by creada_en desc")
                .param(asistenteId).query(OrdenesPagoJdbc::orden).list();
    }

    /** Solo una pendiente por persona y campaña: la marca existe mientras está pendiente. */
    private static String pendienteClave(OrdenPago o) {
        return o.estado() == EstadoOrden.PENDIENTE ? o.asistenteId() + ":" + o.campanaId() : null;
    }

    private static OrdenPago orden(ResultSet rs, int fila) throws SQLException {
        String docTipo = rs.getString("doc_tipo");
        String itipo = rs.getString("instruccion_tipo");
        Instant vence = instante(rs, "vence_en");
        return new OrdenPago(
                rs.getObject("id", UUID.class), new CodigoOrden(rs.getString("codigo")),
                rs.getObject("asistente_id", UUID.class), rs.getObject("campana_id", UUID.class),
                rs.getObject("evento_id", UUID.class), rs.getObject("cuenta_cobro_id", UUID.class),
                rs.getString("proveedor"),
                new Dinero(rs.getBigDecimal("monto"), Currency.getInstance(rs.getString("moneda").trim())),
                rs.getString("clave_idempotencia"), instante(rs, "creada_en"), vence,
                docTipo == null ? null : new DatosFiscales(DatosFiscales.TipoDocumento.valueOf(docTipo),
                        rs.getString("doc_numero"), rs.getString("razon_social")),
                EstadoOrden.valueOf(rs.getString("estado")), rs.getString("referencia_proveedor"),
                itipo == null ? null : new Instruccion(Instruccion.Tipo.valueOf(itipo), rs.getString("instruccion_valor"),
                        rs.getString("instruccion_texto"), vence),
                instante(rs, "pagada_en"), rs.getString("medio"), rs.getString("numero_operacion"),
                rs.getString("metodo") == null ? null : MetodoPago.valueOf(rs.getString("metodo")),
                rs.getString("referencia_cip"),
                rs.getString("cip_texto") == null ? null : new Instruccion(Instruccion.Tipo.CODIGO, rs.getString("referencia_cip"),
                        rs.getString("cip_texto"), instante(rs, "cip_vence_en")),
                rs.getInt("intentos_yape"))
                .conYape(rs.getString("yape_compra"), rs.getString("yape_estado"), instante(rs, "yape_desde"));
    }

    static Instant instante(ResultSet rs, String columna) throws SQLException {
        Timestamp t = rs.getTimestamp(columna);
        return t == null ? null : t.toInstant();
    }

    static Timestamp ts(Instant instante) {
        return instante == null ? null : Timestamp.from(instante);
    }
}
