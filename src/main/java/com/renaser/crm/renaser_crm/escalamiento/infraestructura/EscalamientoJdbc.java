package com.renaser.crm.renaser_crm.escalamiento.infraestructura;

import com.renaser.crm.renaser_crm.escalamiento.aplicacion.RepositorioDeEscalamiento;
import com.renaser.crm.renaser_crm.escalamiento.dominio.ReglaDeEscalamiento;
import com.renaser.crm.renaser_crm.escalamiento.dominio.Responsable;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** SQL de {@code escalamiento_regla} y {@code escalamiento_responsable} (V73). Sin reglas de negocio. */
@Repository
public class EscalamientoJdbc implements RepositorioDeEscalamiento {

    private final JdbcClient jdbc;

    public EscalamientoJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<ReglaDeEscalamiento> leer(UUID marcaId) {
        List<Responsable> gente = jdbc.sql("""
                select id, cuenta_id, orden, nombre, telefono, rol, silencio_desde, silencio_hasta, activo
                from crm.escalamiento_responsable where marca_id = ? order by cuenta_id, orden""").param(marcaId)
                .query((rs, i) -> new Responsable(rs.getObject("id", UUID.class), rs.getInt("orden"), rs.getObject("cuenta_id", UUID.class), rs.getString("nombre"),
                        rs.getString("telefono"), Responsable.Rol.valueOf(rs.getString("rol")), hora(rs.getString("silencio_desde")),
                        hora(rs.getString("silencio_hasta")), rs.getBoolean("activo"))).list();
        return jdbc.sql("select activo, minutos_siguiente, minutos_jefe from crm.escalamiento_regla where marca_id = ?").param(marcaId)
                .query((rs, i) -> new ReglaDeEscalamiento(rs.getBoolean("activo"), rs.getInt("minutos_siguiente"), rs.getInt("minutos_jefe"), gente))
                .optional();
    }

    @Override
    public void guardar(UUID marcaId, ReglaDeEscalamiento regla, String actor, Instant ahora) {
        Timestamp cuando = Timestamp.from(ahora);
        int cambiadas = jdbc.sql("""
                update crm.escalamiento_regla set activo = ?, minutos_siguiente = ?, minutos_jefe = ?, actualizada_en = ?, actualizada_por = ?
                where marca_id = ?""").params(regla.activo(), regla.minutosSiguiente(), regla.minutosJefe(), cuando, actor, marcaId).update();
        if (cambiadas == 0) {
            jdbc.sql("""
                    insert into crm.escalamiento_regla (marca_id, activo, minutos_siguiente, minutos_jefe, actualizada_en, actualizada_por)
                    values (?, ?, ?, ?, ?, ?)""").params(marcaId, regla.activo(), regla.minutosSiguiente(), regla.minutosJefe(), cuando, actor)
                    .update();
        }
        jdbc.sql("delete from crm.escalamiento_responsable where marca_id = ?").param(marcaId).update();
        for (Responsable r : regla.responsables()) {
            jdbc.sql("""
                    insert into crm.escalamiento_responsable
                    (id, marca_id, cuenta_id, orden, nombre, telefono, rol, silencio_desde, silencio_hasta, activo)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                    .params(r.id(), marcaId, r.cuentaId(), r.orden(), r.nombre(), r.telefono(), r.rol().name(),
                            texto(r.silencioDesde()), texto(r.silencioHasta()), r.activo()).update();
        }
    }

    private static String texto(LocalTime hora) {
        return hora == null ? null : hora.toString();
    }

    private static LocalTime hora(String texto) {
        return texto == null ? null : LocalTime.parse(texto);
    }
}
