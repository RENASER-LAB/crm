package com.renaser.crm.renaser_crm.contactos;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Las etapas del pipeline que pone una persona: «Perdido», «Cita» y «Cliente», por teléfono y evento
 * (V14 y V67, {@code oportunidad_etapa}).
 *
 * <p>Todo lo demás del pipeline se deriva de lo que ya pasa (escribió, se inscribió, confirmó,
 * asistió, pidió la baja). Guardar solo esta decisión mantiene el tablero honesto: nadie puede
 * «mover a Confirmado» a alguien que no confirmó, y «volver» es borrar la fila para que la etapa
 * calculada mande otra vez.
 */
@Service
public class EtapasManuales {

    /**
     * Lo que alguien del equipo puso a mano en una oportunidad: {@code PERDIDO}, {@code CITA} o
     * {@code CLIENTE}. {@code motivo} es la nota que dejó.
     */
    public record Manual(String telefono, UUID eventoId, String etapa, String motivo, String autor,
                         Instant creadoEn) {
    }

    public static final String PERDIDO = "PERDIDO";
    public static final String CITA = "CITA";
    public static final String CLIENTE = "CLIENTE";

    private static final int MOTIVO_MAXIMO = 200;

    private final JdbcClient jdbc;
    private final Clock reloj;

    public EtapasManuales(JdbcClient jdbc, Clock reloj) {
        this.jdbc = jdbc;
        this.reloj = reloj;
    }

    @Transactional(readOnly = true)
    public List<Manual> todas() {
        return jdbc.sql("select telefono_normalizado, evento_id, etapa, motivo, autor, creado_en from crm.oportunidad_etapa")
                .query((rs, n) -> new Manual(rs.getString(1), rs.getObject(2, UUID.class),
                        rs.getString(3), rs.getString(4),
                        rs.getString(5), com.renaser.crm.renaser_crm.shared.JdbcFechas.instante(rs, 6)))
                .list();
    }

    /** Idempotente: marcarla otra vez actualiza el motivo. */
    @Transactional
    public Manual marcarPerdida(String telefono, UUID eventoId, String motivo, String autor) {
        return marcar(telefono, eventoId, PERDIDO, motivo, autor);
    }

    /**
     * Pone a mano {@code PERDIDO}, {@code CITA} o {@code CLIENTE}. Una sola fila por teléfono y
     * evento: la marca nueva reemplaza a la anterior. Idempotente.
     */
    @Transactional
    public Manual marcar(String telefono, UUID eventoId, String etapa, String motivo, String autor) {
        if (!PERDIDO.equals(etapa) && !CITA.equals(etapa) && !CLIENTE.equals(etapa)) {
            throw new IllegalArgumentException("A mano solo se marca PERDIDO, CITA o CLIENTE");
        }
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
                        values (?, ?, ?, ?, ?, ?)""")
                .param(telefono).param(eventoId).param(etapa).param(limpio).param(quien).param(java.sql.Timestamp.from(ahora))
                .update();
        return new Manual(telefono, eventoId, etapa, limpio, quien, ahora);
    }

    /** «Volver»: la etapa deja de estar puesta a mano. Sin fila, no pasa nada. */
    @Transactional
    public void volver(String telefono, UUID eventoId) {
        jdbc.sql("delete from crm.oportunidad_etapa where telefono_normalizado = ? and evento_id = ?")
                .param(telefono).param(eventoId).update();
    }
}
