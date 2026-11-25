package com.renaser.crm.renaser_crm.agente.infraestructura;

import com.renaser.crm.renaser_crm.agente.aplicacion.RepositorioDeCalificaciones;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** SQL de {@code lead_calificacion} (V72). Sin reglas de negocio. */
@Repository
public class CalificacionesJdbc implements RepositorioDeCalificaciones {

    private final JdbcClient jdbc;

    public CalificacionesJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Fila> de(UUID marcaId, String telefono) {
        return jdbc.sql("select nombre, negocio, temperatura, dolor_principal, notas, origen from crm.lead_calificacion"
                + " where marca_id = ? and telefono_normalizado = ?").params(marcaId, telefono)
                .query((rs, n) -> new Fila(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6)))
                .optional();
    }

    @Override
    public void guardar(UUID marcaId, String telefono, Fila f, Instant ahora) {
        int n = jdbc.sql("update crm.lead_calificacion set nombre = ?, negocio = ?, temperatura = ?, dolor_principal = ?, notas = ?, origen = ?,"
                + " actualizada_en = ? where marca_id = ? and telefono_normalizado = ?")
                .params(f.nombre(), f.negocio(), f.temperatura(), f.dolor(), f.notas(), f.origen(), Timestamp.from(ahora), marcaId, telefono).update();
        if (n == 0) {
            jdbc.sql("insert into crm.lead_calificacion (marca_id, telefono_normalizado, nombre, negocio, temperatura, dolor_principal, notas,"
                    + " origen, actualizada_en) values (?,?,?,?,?,?,?,?,?)")
                    .params(marcaId, telefono, f.nombre(), f.negocio(), f.temperatura(), f.dolor(), f.notas(), f.origen(), Timestamp.from(ahora))
                    .update();
        }
    }
}
