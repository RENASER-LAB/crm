package com.renaser.crm.renaser_crm.tablero.infraestructura;

import com.renaser.crm.renaser_crm.tablero.aplicacion.RepositorioDeGasto;
import com.renaser.crm.renaser_crm.tablero.aplicacion.RepositorioDelTablero;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** SQL de {@code anuncio_gasto} (V74). La clave natural {@code (campaña, variante_clave, día, origen)} impide contar dos veces el mismo día. */
@Repository
class GastoJdbc implements RepositorioDeGasto {

    static final UUID SIN_VARIANTE = new UUID(0, 0);
    private final JdbcClient jdbc;

    GastoJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static UUID clave(UUID varianteId) {
        return varianteId == null ? SIN_VARIANTE : varianteId;
    }

    @Override
    public void guardar(UUID marcaId, UUID campanaId, UUID varianteId, UUID cuentaId, LocalDate dia, BigDecimal monto, String moneda, String origen,
                        String por, Instant ahora) {
        int filas = jdbc.sql("update crm.anuncio_gasto set monto = ?, moneda = ?, cargado_por = ?, cargado_en = ?, cuenta_anuncios_id = ?"
                + " where campana_id = ? and variante_clave = ? and dia = ? and origen = ?")
                .params(monto, moneda, por, Timestamp.from(ahora), cuentaId, campanaId, clave(varianteId), Date.valueOf(dia), origen).update();
        if (filas == 0) {
            jdbc.sql("insert into crm.anuncio_gasto (id, marca_id, campana_id, variante_id, variante_clave, cuenta_anuncios_id, dia, monto, moneda, origen,"
                    + " cargado_por, cargado_en) values (?,?,?,?,?,?,?,?,?,?,?,?)")
                    .params(UUID.randomUUID(), marcaId, campanaId, varianteId, clave(varianteId), cuentaId, Date.valueOf(dia), monto, moneda, origen, por,
                            Timestamp.from(ahora)).update();
        }
    }

    @Override
    public boolean hayManual(UUID campanaId, UUID varianteId, LocalDate dia) {
        return jdbc.sql("select count(*) from crm.anuncio_gasto where campana_id = ? and variante_clave = ? and dia = ? and origen = 'MANUAL'")
                .params(campanaId, clave(varianteId), Date.valueOf(dia)).query(Long.class).single() > 0;
    }

    @Override
    public void quitarMeta(UUID campanaId, UUID varianteId, LocalDate dia) {
        jdbc.sql("delete from crm.anuncio_gasto where campana_id = ? and variante_clave = ? and dia = ? and origen = 'META'")
                .params(campanaId, clave(varianteId), Date.valueOf(dia)).update();
    }

    @Override
    public List<RepositorioDelTablero.Gasto> deLaCampana(UUID campanaId, LocalDate desde, LocalDate hasta) {
        return jdbc.sql("select variante_id, dia, monto, origen from crm.anuncio_gasto where campana_id = ? and dia >= ? and dia <= ? order by dia, id")
                .params(campanaId, Date.valueOf(desde), Date.valueOf(hasta)).query((rs, n) -> new RepositorioDelTablero.Gasto(
                        rs.getObject(1, UUID.class), rs.getObject(2, LocalDate.class), rs.getBigDecimal(3), rs.getString(4))).list();
    }

    @Override
    public List<Cuenta> cuentasDeAnuncios() {
        return jdbc.sql("select id, id_externo, marca_id from crm.cuenta_anuncios where marca_id is not null and estado = 'ACTIVA' order by id")
                .query((rs, n) -> new Cuenta(rs.getObject(1, UUID.class), rs.getString(2), rs.getObject(3, UUID.class))).list();
    }

    @Override
    public Optional<Destino> destinoDelCodigo(String codigo) {
        var variante = jdbc.sql("select e.marca_id, c.id, v.id from crm.campana_variante v join crm.campana c on c.id = v.campana_id"
                + " join crm.evento e on e.id = c.evento_id where v.codigo = ?").param(codigo)
                .query((rs, n) -> new Destino(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class))).optional();
        if (variante.isPresent()) return variante;
        return jdbc.sql("select e.marca_id, c.id from crm.campana c join crm.evento e on e.id = c.evento_id where c.codigo = ?").param(codigo)
                .query((rs, n) -> new Destino(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), null)).optional();
    }
}
