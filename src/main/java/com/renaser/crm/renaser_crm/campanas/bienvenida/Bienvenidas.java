package com.renaser.crm.renaser_crm.campanas.bienvenida;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Dónde viven las bienvenidas (specs/019). Guardar reemplaza la del mismo dueño entera: nunca queda a medias. */
@Repository
public class Bienvenidas {

    private final JdbcClient jdbc;

    public Bienvenidas(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Bienvenida> de(Bienvenida.Dueno dueno, UUID duenoId) {
        return jdbc.sql("select id, orden from crm.bienvenida where dueno = ? and dueno_id = ?")
                .params(dueno.name(), duenoId)
                .query((rs, i) -> new Object[] {rs.getObject("id", UUID.class), rs.getString("orden")})
                .optional()
                .map(f -> new Bienvenida((UUID) f[0], dueno, duenoId, Bienvenida.Orden.valueOf((String) f[1]),
                        pasos((UUID) f[0])));
    }

    /** Debe correr en una transacción: borra la anterior del mismo dueño y escribe la nueva. */
    public void guardar(Bienvenida b, Instant ahora) {
        borrar(b.dueno(), b.duenoId());
        jdbc.sql("insert into crm.bienvenida (id, dueno, dueno_id, orden, actualizada_en) values (?, ?, ?, ?, ?)")
                .params(b.id(), b.dueno().name(), b.duenoId(), b.orden().name(), Timestamp.from(ahora)).update();
        for (PasoBienvenida p : b.pasos()) {
            PasoBienvenida.Archivo a = p.archivo();
            jdbc.sql("""
                            insert into crm.bienvenida_paso (bienvenida_id, posicion, tipo, texto, archivo_clave, archivo_nombre,
                              archivo_mime, archivo_bytes, plantilla_respaldo, redacciones_extra) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                    .params(b.id(), p.posicion(), p.tipo().name(), p.texto(), a == null ? null : a.clave(),
                            a == null ? null : a.nombre(), a == null ? null : a.mime(), a == null ? null : a.bytes(),
                            p.plantillaRespaldo(), p.extras().toArray(String[]::new))
                    .update();
        }
    }

    public void borrar(Bienvenida.Dueno dueno, UUID duenoId) {
        jdbc.sql("delete from crm.bienvenida where dueno = ? and dueno_id = ?").params(dueno.name(), duenoId).update();
    }

    private List<PasoBienvenida> pasos(UUID bienvenidaId) {
        return new ArrayList<>(jdbc.sql("select * from crm.bienvenida_paso where bienvenida_id = ? order by posicion")
                .param(bienvenidaId).query(Bienvenidas::paso).list());
    }

    private static PasoBienvenida paso(ResultSet rs, int i) throws SQLException {
        String clave = rs.getString("archivo_clave");
        PasoBienvenida.Archivo archivo = clave == null ? null : new PasoBienvenida.Archivo(clave,
                rs.getString("archivo_nombre"), rs.getString("archivo_mime"), rs.getLong("archivo_bytes"));
        return new PasoBienvenida(rs.getInt("posicion"), PasoBienvenida.Tipo.valueOf(rs.getString("tipo")),
                rs.getString("texto"), archivo, rs.getString("plantilla_respaldo"), extras(rs.getArray("redacciones_extra")));
    }

    private static List<String> extras(java.sql.Array arreglo) throws SQLException {
        if (arreglo == null) {
            return List.of();
        }
        List<String> lista = new ArrayList<>();
        for (Object o : (Object[]) arreglo.getArray()) {
            if (o != null) lista.add(o.toString());
        }
        return lista;
    }
}
