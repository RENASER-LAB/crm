package com.renaser.crm.renaser_crm.scheduling.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.scheduling.config.SchedulingProperties;
import com.renaser.crm.renaser_crm.scheduling.domain.EstadoEnvio;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoEntity;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoRepository;

/**
 * Las transacciones del worker de agenda, separadas de la parte que llama por red.
 *
 * <p>El patrón es deliberado: <b>reclamar y soltar</b>. Se seleccionan las filas vencidas con
 * {@code FOR UPDATE SKIP LOCKED}, se marcan {@code PROCESANDO} y se cierra la transacción. Sólo
 * entonces se llama al gate y al proveedor. Mantener el bloqueo de fila abierto durante una
 * llamada HTTP lenta es como se bloquea la tabla entera con un timeout de red.
 */
@Service
public class EnvioTransaccion {

    private final EnvioProgramadoRepository agenda;
    private final SchedulingProperties propiedades;
    private final Clock reloj;

    public EnvioTransaccion(EnvioProgramadoRepository agenda, SchedulingProperties propiedades, Clock reloj) {
        this.agenda = agenda;
        this.propiedades = propiedades;
        this.reloj = reloj;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public List<UUID> reclamarVencidos(int limite, String worker) {
        List<UUID> ids = agenda.idsVencidos(Instant.now(reloj), limite);
        if (!ids.isEmpty()) {
            agenda.reclamar(ids, Instant.now(reloj), worker);
        }
        return ids;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int liberarAbandonados(Instant limite) {
        return agenda.liberarAbandonados(limite);
    }

    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public Optional<EnvioProgramadoEntity> cargar(UUID id) {
        return agenda.findById(id);
    }

    /**
     * Cierra la fila con su estado final. {@code DIFERIDO} es el único que la devuelve a la
     * cola: el tier no alcanzaba, no es un fallo del mensaje.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void resolver(UUID id, EstadoEnvio estado, String motivo, UUID outboxId,
                         String providerMessageId) {
        resolver(id, estado, motivo, outboxId, providerMessageId, null);
    }

    /** Con {@code reintentarEn}, un {@code DIFERIDO} duerme hasta esa hora exacta y no cuenta como intento. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void resolver(UUID id, EstadoEnvio estado, String motivo, UUID outboxId,
                         String providerMessageId, Instant reintentarEn) {
        agenda.findById(id).ifPresent(fila -> {
            if (providerMessageId != null) {
                fila.marcarEnviado(providerMessageId);
            }
            if (estado == EstadoEnvio.DIFERIDO && reintentarEn != null) {
                fila.esperarHasta(motivo, reintentarEn);
            } else if (estado == EstadoEnvio.DIFERIDO) {
                fila.diferir(motivo, Instant.now(reloj).plus(Duration.ofMinutes(propiedades.diferirMin())));
            } else {
                fila.resolver(estado, motivo, outboxId);
            }
        });
    }
}
