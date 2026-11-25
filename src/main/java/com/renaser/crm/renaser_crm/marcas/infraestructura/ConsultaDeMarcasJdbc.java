package com.renaser.crm.renaser_crm.marcas.infraestructura;

import com.renaser.crm.renaser_crm.shared.ports.ConsultaDeMarcas;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** El puerto {@link ConsultaDeMarcas} por SQL: lee {@code marca} y {@code cuenta_marca}, y escribe solo {@code mensaje_cliente}. */
@Repository
public class ConsultaDeMarcasJdbc implements ConsultaDeMarcas {

    private final JdbcClient jdbc;

    public ConsultaDeMarcasJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Datos> marca(UUID marcaId) {
        return jdbc.sql("select id, nombre, archivada_en from crm.marca where id = ?").param(marcaId)
                .query((rs, n) -> new Datos(rs.getObject("id", UUID.class), rs.getString("nombre"), rs.getTimestamp("archivada_en") != null))
                .optional();
    }

    @Override
    public List<UUID> cuentasDe(UUID marcaId) {
        return jdbc.sql("select cuenta_id from crm.cuenta_marca where marca_id = ? order by cuenta_id").param(marcaId)
                .query(UUID.class).list();
    }

    @Override
    public Optional<UUID> marcaDeCuenta(UUID cuentaId) {
        return jdbc.sql("select marca_id from crm.cuenta_marca where cuenta_id = ?").param(cuentaId).query(UUID.class).optional();
    }

    @Override
    public Optional<String> mensajeCliente(UUID marcaId) {
        return jdbc.sql("select mensaje_cliente from crm.marca where id = ?").param(marcaId).query(String.class).optional()
                .filter(m -> !m.isBlank());
    }

    @Override
    public void guardarMensajeCliente(UUID marcaId, String mensaje, Instant ahora) {
        jdbc.sql("update crm.marca set mensaje_cliente = ?, actualizada_en = ? where id = ?")
                .params(mensaje == null || mensaje.isBlank() ? null : mensaje.strip(), Timestamp.from(ahora), marcaId).update();
    }
}
