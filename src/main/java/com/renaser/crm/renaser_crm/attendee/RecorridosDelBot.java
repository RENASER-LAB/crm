package com.renaser.crm.renaser_crm.attendee;

import com.renaser.crm.renaser_crm.shared.ports.RecorridoBot;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@link RecorridoBot} sobre {@code bot_recorrido} (V13). La racha de {@code bot_sin_coincidencia}
 * era del rescate del bot de Spring y se quitó con él; la tabla queda como historia.
 *
 * <p>Por SQL y cada apunte en su propia transacción (como {@link Interesados}): quien llama suele ir
 * después del commit del mensaje entrante, donde sin {@code REQUIRES_NEW} nada se confirmaría. Si
 * uno falla se loguea y se sigue: quien llama está contestando a alguien. Ninguno guarda texto de la
 * persona: solo teléfono, evento, respuesta y qué pasó.
 */
@Service
public class RecorridosDelBot implements RecorridoBot {

    private static final Logger log = LoggerFactory.getLogger(RecorridosDelBot.class);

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
}
