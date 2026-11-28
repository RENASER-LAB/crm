package com.renaser.crm.renaser_crm.scheduling.application;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.renaser.crm.renaser_crm.scheduling.domain.EstadoEnvio;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoEntity;
import com.renaser.crm.renaser_crm.scheduling.config.EnvioProperties;

/**
 * El worker de la agenda. Cada ~30 s: reclama lo vencido y lo envía.
 *
 * <pre>
 *   1. SELECT ... WHERE estado='PENDIENTE' AND send_at &lt;= now() FOR UPDATE SKIP LOCKED
 *   2. UPDATE a PROCESANDO, commit            <- aquí se suelta el bloqueo
 *   3. PolicyGate  (dentro de MensajeriaSaliente)
 *   4. proveedor
 *   5. persistir el resultado
 * </pre>
 *
 * <p>Dos instancias del backend nunca envían la misma fila: la garantía es de PostgreSQL, no
 * de un candado en memoria.
 */
@Component
public class EnvioWorker {

    private static final Logger log = LoggerFactory.getLogger(EnvioWorker.class);

    private final EnvioTransaccion transaccion;
    private final EnvioEjecutor ejecutor;
    private final EnvioProperties propiedades;
    private final String identificador;

    public EnvioWorker(EnvioTransaccion transaccion, EnvioEjecutor ejecutor, EnvioProperties propiedades) {
        this.transaccion = transaccion;
        this.ejecutor = ejecutor;
        this.propiedades = propiedades;
        this.identificador = nombreDeWorker();
    }

    @Scheduled(fixedDelayString = "${renaser.agenda.envio-intervalo-ms}",
               initialDelayString = "${renaser.agenda.envio-intervalo-ms}")
    public void despachar() {
        List<UUID> ids = transaccion.reclamarVencidos(propiedades.loteEnvio(), identificador);
        for (UUID id : ids) {
            procesar(id);
        }
    }

    /** Devuelve a PENDIENTE lo que dejó reclamado un proceso que murió. */
    @Scheduled(fixedDelayString = "${renaser.agenda.reaper-intervalo-ms}",
               initialDelayString = "${renaser.agenda.reaper-intervalo-ms}")
    public void liberarAbandonados() {
        Instant limite = Instant.now().minus(Duration.ofMinutes(propiedades.reclamoCaducaMin()));
        int liberados = transaccion.liberarAbandonados(limite);
        if (liberados > 0) {
            log.warn("schedule.liberados cantidad={}", liberados);
        }
    }

    private void procesar(UUID id) {
        EnvioProgramadoEntity fila = transaccion.cargar(id).orElse(null);
        if (fila == null) {
            return;
        }
        try {
            EnvioEjecutor.Resultado resultado = ejecutor.ejecutar(fila);
            transaccion.resolver(id, resultado.estado(), resultado.motivo(), resultado.outboxId(),
                    resultado.providerMessageId(), resultado.reintentarEn());
        } catch (RuntimeException e) {
            // La fila no se queda colgada en PROCESANDO: se cierra como FALLIDA con motivo.
            log.error("schedule.envio_fallido id={} plantilla={} tipo={}",
                    id, fila.getPlantilla(), e.getClass().getSimpleName(), e);
            transaccion.resolver(id, EstadoEnvio.FALLIDO,
                    e.getClass().getSimpleName() + ": " + e.getMessage(), null, null);
        }
    }

    /** Sirve para saber, mirando la tabla, qué instancia reclamó cada fila. */
    private static String nombreDeWorker() {
        String host;
        try {
            host = java.net.InetAddress.getLocalHost().getHostName();
        } catch (java.net.UnknownHostException e) {
            host = "desconocido";
        }
        return host + "#" + ProcessHandle.current().pid();
    }
}
