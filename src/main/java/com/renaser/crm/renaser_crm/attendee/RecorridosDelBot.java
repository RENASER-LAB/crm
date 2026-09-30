package com.renaser.crm.renaser_crm.attendee;

import com.renaser.crm.renaser_crm.shared.ports.RecorridoBot;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@link RecorridoBot} sobre {@code bot_recorrido} y {@code bot_sin_coincidencia} (V13).
 *
 * <p>Por SQL y cada apunte en su propia transacción (como {@link Interesados}): quien llama suele ir
 * después del commit del mensaje entrante, donde sin {@code REQUIRES_NEW} nada se confirmaría. Si
 * uno falla se loguea y se sigue: quien llama está contestando a alguien. Ninguno guarda texto de la
 * persona: solo teléfono, evento, respuesta y qué pasó.
 */
@Service
public class RecorridosDelBot implements RecorridoBot {

    private static final Logger log = LoggerFactory.getLogger(RecorridosDelBot.class);

    /** Una racha más vieja que la ventana de WhatsApp ya no es «seguida». */
    static final Duration RACHA = Duration.ofHours(24);

    private final JdbcClient jdbc;
    private final TransactionTemplate aparte;
    private final Clock reloj;

    public RecorridosDelBot(JdbcClient jdbc, PlatformTransactionManager transacciones, Clock reloj) {
        this.jdbc = jdbc;
        this.aparte = new TransactionTemplate(transacciones);
        this.aparte.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.reloj = reloj;
    }

    @Override
    public void anotar(String telefono, UUID eventoId, UUID respuestaId, Paso paso) {
        anotar(telefono, eventoId, respuestaId, paso, null, null);
    }

    /** Con campaña y variante (V17): sin FK, como el resto de la tabla, para que la historia sobreviva. */
    @Override
    public void anotar(String telefono, UUID eventoId, UUID respuestaId, Paso paso, UUID campanaId,
                       UUID varianteId) {
        if (telefono == null || paso == null) {
            return;
        }
        try {
            aparte.executeWithoutResult(t -> jdbc.sql("""
                    insert into crm.bot_recorrido (id, telefono_normalizado, evento_id, respuesta_id, paso, creado_en,
                                                   campana_id, variante_id)
                    values (?, ?, ?, ?, ?, ?, ?, ?)""")
                    .params(UUID.randomUUID(), telefono, eventoId, respuestaId, paso.name(),
                            Timestamp.from(reloj.instant()), campanaId, varianteId)
                    .update());
        } catch (RuntimeException e) {
            log.warn("bot.recorrido.fallo paso={} detalle={}", paso, e.getMessage());
        }
    }

    @Override
    public int sinCoincidencia(String telefono) {
        if (telefono == null) {
            return 0;
        }
        try {
            Integer seguidas = aparte.execute(t -> contar(telefono, t));
            return seguidas == null ? 0 : seguidas;
        } catch (RuntimeException e) {
            log.warn("bot.sin_coincidencia.fallo detalle={}", e.getMessage());
            return 0;
        }
    }

    private int contar(String telefono, org.springframework.transaction.TransactionStatus tx) {
        Instant ahora = reloj.instant();
        Timestamp desde = Timestamp.from(ahora.minus(RACHA));
        int actualizadas = jdbc.sql("""
                update crm.bot_sin_coincidencia
                   set seguidas = case when actualizado_en >= ? then seguidas + 1 else 1 end,
                       actualizado_en = ?
                 where telefono_normalizado = ?""")
                .params(desde, Timestamp.from(ahora), telefono)
                .update();
        if (actualizadas == 0) {
            try {
                jdbc.sql("insert into crm.bot_sin_coincidencia (telefono_normalizado, seguidas, actualizado_en) values (?, 1, ?)")
                        .params(telefono, Timestamp.from(ahora)).update();
            } catch (org.springframework.dao.DataIntegrityViolationException carrera) {
                // Otro mensaje del mismo número la creó a la vez: ese ya cuenta; este, como el primero.
                tx.setRollbackOnly();
                return 1;
            }
        }
        return jdbc.sql("select seguidas from crm.bot_sin_coincidencia where telefono_normalizado = ?")
                .param(telefono).query(Integer.class).optional().orElse(1);
    }

    @Override
    public void coincidio(String telefono) {
        if (telefono == null) {
            return;
        }
        try {
            aparte.executeWithoutResult(t ->
                    jdbc.sql("delete from crm.bot_sin_coincidencia where telefono_normalizado = ?").param(telefono).update());
        } catch (RuntimeException e) {
            log.warn("bot.sin_coincidencia.fallo detalle={}", e.getMessage());
        }
    }
}
