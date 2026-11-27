package com.renaser.crm.renaser_crm.leccion.infraestructura;

import com.renaser.crm.renaser_crm.shared.ports.AvanceDeLecciones;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** {@code crm.leccion_avance} por SQL (spec 044, G5, A-03). Cada escritura es idempotente: repetir un aviso no cambia lo ya anotado. */
@Repository
public class AvanceDeLeccionesJdbc implements AvanceDeLecciones {

    private final JdbcClient jdbc;

    public AvanceDeLeccionesJdbc(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void enviada(UUID asistenteId, int orden, Instant en) {
        jdbc.sql("""
                insert into crm.leccion_avance (asistente_id, orden, enviada_en) select ?, ?, ?
                where not exists (select 1 from crm.leccion_avance where asistente_id = ? and orden = ?)""")
                .params(asistenteId, orden, Timestamp.from(en), asistenteId, orden).update();
    }

    @Override
    public Optional<Avance> de(UUID asistenteId, int orden) {
        return jdbc.sql("select enviada_en, respondida_en, recordada_en from crm.leccion_avance where asistente_id = ? and orden = ?")
                .params(asistenteId, orden).query((rs, i) -> new Avance(instante(rs.getTimestamp(1)), instante(rs.getTimestamp(2)),
                        instante(rs.getTimestamp(3)))).optional();
    }

    @Override
    public void recordada(UUID asistenteId, int orden, Instant en) {
        jdbc.sql("update crm.leccion_avance set recordada_en = ? where asistente_id = ? and orden = ? and recordada_en is null")
                .params(Timestamp.from(en), asistenteId, orden).update();
    }

    @Override
    @Transactional
    public List<Respondida> responder(String telefonoE164, Instant en) {
        List<Respondida> respondidas = new ArrayList<>();
        for (UUID asistente : jdbc.sql("select id from crm.asistente where telefono_normalizado = ?").param(telefonoE164).query(UUID.class).list()) {
            // La última lección enviada y sin respuesta: la persona responde a la pregunta más reciente.
            jdbc.sql("select max(orden) from crm.leccion_avance where asistente_id = ? and respondida_en is null").param(asistente)
                    .query((rs, i) -> rs.getObject(1) == null ? null : rs.getInt(1)).optional().ifPresent(orden -> {
                        if (orden != null && jdbc.sql("update crm.leccion_avance set respondida_en = ? where asistente_id = ? and orden = ? and respondida_en is null")
                                .params(Timestamp.from(en), asistente, orden).update() == 1) {
                            respondidas.add(new Respondida(asistente, orden));
                        }
                    });
        }
        return respondidas;
    }

    private static Instant instante(Timestamp t) {
        return t == null ? null : t.toInstant();
    }
}
