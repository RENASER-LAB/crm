package com.renaser.crm.renaser_crm.whatsapp.application;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.renaser.crm.renaser_crm.observabilidad.CanalMetricas;
import com.renaser.crm.renaser_crm.whatsapp.config.InboxProperties;

/**
 * Worker que consume {@code whatsapp_inbox} <b>después</b> del ACK.
 *
 * <p>{@code RECIBIDO → PROCESANDO → PROCESADO}. Es lo que hace durable la recepción: si el
 * proceso muere tras responder 200 a Meta, la entrada sigue ahí y se procesa al arrancar.
 *
 * <p>Una entrada que falla queda en {@code ERROR} y <b>no se reintenta sola</b>. Reintentar
 * después de haber publicado la mitad de los eventos rompería la garantía de «el mismo
 * entrante dos veces = un efecto». Las filas en {@code ERROR} se revisan a mano.
 */
@Component
public class InboxProcesador {

    private static final Logger log = LoggerFactory.getLogger(InboxProcesador.class);

    private final InboxTransaccion transaccion;
    private final CanalMetricas metricas;
    private final InboxProperties propiedades;

    public InboxProcesador(InboxTransaccion transaccion, CanalMetricas metricas, InboxProperties propiedades) {
        this.transaccion = transaccion;
        this.metricas = metricas;
        this.propiedades = propiedades;
    }

    /**
     * {@code initialDelayString} igual al intervalo, y no cero, por dos motivos. Uno: la
     * aplicación termina de arrancar antes de que el worker empiece a golpear la base. Dos, y es
     * el que se notó: sin él, una prueba que fija el intervalo en una hora <b>igual</b> sufre un
     * disparo inmediato, y el worker se come las filas que esa prueba acababa de insertar para
     * otra cosa. En producción son dos segundos de diferencia.
     */
    @Scheduled(fixedDelayString = "${renaser.agenda.inbox-intervalo-ms}",
               initialDelayString = "${renaser.agenda.inbox-intervalo-ms}")
    public void procesarPendientes() {
        List<UUID> ids = transaccion.reclamar(propiedades.loteInbox());
        for (UUID id : ids) {
            procesarUna(id);
        }
    }

    /** Devuelve a la cola lo que dejó reclamado un proceso que murió a mitad. */
    @Scheduled(fixedDelayString = "${renaser.agenda.reaper-intervalo-ms}",
               initialDelayString = "${renaser.agenda.reaper-intervalo-ms}")
    public void liberarAbandonados() {
        Instant limite = Instant.now().minus(Duration.ofMinutes(propiedades.reclamoCaducaMin()));
        int liberados = transaccion.liberarAbandonados(limite);
        if (liberados > 0) {
            log.warn("whatsapp.inbox.liberados cantidad={}", liberados);
        }
    }

    private void procesarUna(UUID id) {
        try {
            String clave = transaccion.procesar(id);
            metricas.procesado();
            log.info("whatsapp.inbound.processed clave={}", clave);
        } catch (RuntimeException e) {
            log.error("whatsapp.inbound.error inboxId={} tipo={}", id, e.getClass().getSimpleName(), e);
            transaccion.marcarError(id, e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }
}
