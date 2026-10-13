package com.renaser.crm.renaser_crm.contactos;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * La única etapa del pipeline que pone una persona: «Perdido», por teléfono y evento (V14,
 * {@code oportunidad_etapa}).
 *
 * <p>Todo lo demás del pipeline se deriva de lo que ya pasa (escribió, se inscribió, confirmó,
 * asistió, pidió la baja). Guardar solo esta decisión mantiene el tablero honesto: nadie puede
 * «mover a Confirmado» a alguien que no confirmó, y «volver» es borrar la fila para que la etapa
 * calculada mande otra vez.
 */
@Service
public class EtapasManuales {

    /** Una oportunidad que alguien del equipo dio por perdida. */
    public record Perdida(String telefono, UUID eventoId, String motivo, String autor, Instant creadoEn) {
    }

    private static final int MOTIVO_MAXIMO = 200;

    private final JdbcClient jdbc;
    private final Clock reloj;

    public EtapasManuales(JdbcClient jdbc, Clock reloj) {
        this.jdbc = jdbc;
        this.reloj = reloj;
    }

    @Transactional(readOnly = true)
    public List<Perdida> todas() {
        return jdbc.sql("select telefono_normalizado, evento_id, motivo, autor, creado_en from crm.oportunidad_etapa")
                .query((rs, n) -> new Perdida(rs.getString(1), rs.getObject(2, UUID.class), rs.getString(3),
                        rs.getString(4), com.renaser.crm.renaser_crm.shared.JdbcFechas.instante(rs, 5)))
                .list();
    }

    /** Idempotente: marcarla otra vez actualiza el motivo. */
    @Transactional
    public Perdida marcarPerdida(String telefono, UUID eventoId, String motivo, String autor) {
        String limpio = motivo == null || motivo.isBlank() ? null : motivo.strip();
        if (limpio != null && limpio.length() > MOTIVO_MAXIMO) {
            throw new IllegalArgumentException("El motivo puede tener hasta " + MOTIVO_MAXIMO + " caracteres");
        }
        String quien = autor == null || autor.isBlank() ? EtiquetasYNotas.AUTOR_POR_DEFECTO : autor.strip();
        Instant ahora = reloj.instant();
        jdbc.sql("delete from crm.oportunidad_etapa where telefono_normalizado = ? and evento_id = ?")
                .param(telefono).param(eventoId).update();
        jdbc.sql("""
                        insert into crm.oportunidad_etapa (telefono_normalizado, evento_id, etapa, motivo, autor, creado_en)
                        values (?, ?, 'PERDIDO', ?, ?, ?)""")
                .param(telefono).param(eventoId).param(limpio).param(quien).param(java.sql.Timestamp.from(ahora))
                .update();
        return new Perdida(telefono, eventoId, limpio, quien, ahora);
    }

    /** «Volver»: la etapa deja de estar puesta a mano. Sin fila, no pasa nada. */
    @Transactional
    public void volver(String telefono, UUID eventoId) {
        jdbc.sql("delete from crm.oportunidad_etapa where telefono_normalizado = ? and evento_id = ?")
                .param(telefono).param(eventoId).update();
    }
}
