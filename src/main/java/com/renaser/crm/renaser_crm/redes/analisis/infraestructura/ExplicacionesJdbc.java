package com.renaser.crm.renaser_crm.redes.analisis.infraestructura;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.AlmacenDeExplicaciones;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.EstadoExplicacion;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.FilaDeExplicacion;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Dias;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Formato;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Red;
import com.renaser.crm.renaser_crm.shared.JdbcFechas;

/** {@code analisis_explicacion} (V79). */
@Repository
class ExplicacionesJdbc implements AlmacenDeExplicaciones {

    private static final String COLUMNAS = "id, red, cuenta_id, formato, dias, estado, huella, resultado, motivo, publicaciones,"
            + " imagenes_vistas, pedido, proveedor, modelo, creada_en, generada_en";

    private final JdbcClient jdbc;

    ExplicacionesJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void crear(FilaDeExplicacion f) {
        jdbc.sql("insert into crm.analisis_explicacion (id, red, cuenta_id, formato, dias, estado, huella, publicaciones,"
                + " imagenes_vistas, pedido, creada_en) values (:id, :red, :cuenta, :formato, :dias, :estado, :huella,"
                + " :publicaciones, 0, :pedido, :creada)")
                .param("id", f.id()).param("red", f.red().name()).param("cuenta", f.cuentaId()).param("formato", f.formato().name())
                .param("dias", f.dias().valor()).param("estado", f.estado().name()).param("huella", f.huella())
                .param("publicaciones", f.publicaciones()).param("pedido", f.pedido()).param("creada", Timestamp.from(f.creadaEn()))
                .update();
    }

    @Override
    public Optional<FilaDeExplicacion> ultima(Red red, String cuentaId, Formato formato, Dias dias) {
        return jdbc.sql("select " + COLUMNAS + " from crm.analisis_explicacion where red = :red and cuenta_id = :c"
                + " and formato = :f and dias = :d order by creada_en desc, id desc limit 1")
                .param("red", red.name()).param("c", cuentaId).param("f", formato.name()).param("d", dias.valor())
                .query((rs, n) -> fila(rs)).optional();
    }

    @Override
    public Optional<FilaDeExplicacion> vigenteConHuella(Red red, String cuentaId, Formato formato, Dias dias, String huella) {
        return jdbc.sql("select " + COLUMNAS + " from crm.analisis_explicacion where red = :red and cuenta_id = :c"
                + " and formato = :f and dias = :d and huella = :h and estado in ('LISTA', 'PENDIENTE', 'EN_CURSO')"
                + " order by creada_en desc, id desc limit 1")
                .param("red", red.name()).param("c", cuentaId).param("f", formato.name()).param("d", dias.valor()).param("h", huella)
                .query((rs, n) -> fila(rs)).optional();
    }

    @Override
    public Optional<FilaDeExplicacion> tomarSiguiente(Instant ahora) {
        for (int intento = 0; intento < 3; intento++) {
            Optional<FilaDeExplicacion> candidata = jdbc.sql("select " + COLUMNAS + " from crm.analisis_explicacion"
                    + " where estado = 'PENDIENTE' order by creada_en, id limit 1").query((rs, n) -> fila(rs)).optional();
            if (candidata.isEmpty()) return Optional.empty();
            // Solo gana quien la pase de PENDIENTE a EN_CURSO: dos trabajos no toman la misma.
            int tomada = jdbc.sql("update crm.analisis_explicacion set estado = 'EN_CURSO', iniciada_en = :ahora"
                    + " where id = :id and estado = 'PENDIENTE'").param("ahora", Timestamp.from(ahora))
                    .param("id", candidata.get().id()).update();
            if (tomada == 1) return candidata;
        }
        return Optional.empty();
    }

    @Override
    public void terminar(UUID id, EstadoExplicacion estado, String resultado, String motivo, int imagenesVistas, String proveedor,
                         String modelo, Instant ahora) {
        jdbc.sql("update crm.analisis_explicacion set estado = :estado, resultado = :resultado, motivo = :motivo,"
                + " imagenes_vistas = :imagenes, proveedor = :proveedor, modelo = :modelo, generada_en = :ahora where id = :id")
                .param("estado", estado.name()).param("resultado", resultado, java.sql.Types.VARCHAR)
                .param("motivo", motivo, java.sql.Types.VARCHAR).param("imagenes", imagenesVistas)
                .param("proveedor", proveedor, java.sql.Types.VARCHAR).param("modelo", modelo, java.sql.Types.VARCHAR)
                .param("ahora", Timestamp.from(ahora)).param("id", id).update();
    }

    @Override
    public int interrumpirEnCursoDesde(Instant limite, String motivo, Instant ahora) {
        return jdbc.sql("update crm.analisis_explicacion set estado = 'FALLIDA', motivo = :motivo, generada_en = :ahora"
                + " where estado = 'EN_CURSO' and iniciada_en < :limite")
                .param("motivo", motivo).param("ahora", Timestamp.from(ahora)).param("limite", Timestamp.from(limite)).update();
    }

    private static FilaDeExplicacion fila(ResultSet rs) throws SQLException {
        return new FilaDeExplicacion(rs.getObject("id", UUID.class), Red.valueOf(rs.getString("red")), rs.getString("cuenta_id"),
                Formato.valueOf(rs.getString("formato")), Dias.de(rs.getInt("dias")), EstadoExplicacion.valueOf(rs.getString("estado")),
                rs.getString("huella"), rs.getString("resultado"), rs.getString("motivo"), rs.getInt("publicaciones"),
                rs.getInt("imagenes_vistas"), rs.getString("pedido"), rs.getString("proveedor"), rs.getString("modelo"),
                JdbcFechas.instante(rs, "creada_en"), JdbcFechas.instante(rs, "generada_en"));
    }
}
