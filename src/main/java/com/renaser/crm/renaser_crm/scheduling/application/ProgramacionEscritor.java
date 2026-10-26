package com.renaser.crm.renaser_crm.scheduling.application;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.observabilidad.CanalMetricas;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoEntity;

/**
 * Alta de una fila de agenda, con las dos reglas que no pueden fallar.
 *
 * <p><b>Envío tardío.</b> Si la hora calculada ya pasó —alguien se registra 20 minutos antes
 * del evento— el envío <i>no se descarta</i>: se programa para ahora. Es la diferencia entre
 * que esa persona reciba su QR o se quede fuera en la puerta.
 *
 * <p><b>Idempotencia.</b> La clave única de la tabla es la garantía; el {@code catch} de la
 * violación es cómo se traduce en «ya estaba, no pasa nada». Procesar el mismo evento dos
 * veces no crea dos envíos.
 *
 * <p>Esta clase <b>no es transaccional</b> a propósito. Capturar una violación de clave dentro
 * de la misma transacción que luego se va a confirmar no sirve: la transacción ya quedó marcada
 * para rollback y el commit revienta igual con {@code UnexpectedRollbackException}. El
 * {@code catch} tiene que estar fuera del límite transaccional, y por eso el {@code INSERT}
 * vive en {@link ProgramacionInsercion}.
 */
@Service
public class ProgramacionEscritor {

    private static final Logger log = LoggerFactory.getLogger(ProgramacionEscritor.class);

    private final ProgramacionInsercion insercion;
    private final CanalMetricas metricas;
    private final Clock reloj;

    public ProgramacionEscritor(ProgramacionInsercion insercion, CanalMetricas metricas, Clock reloj) {
        this.insercion = insercion;
        this.metricas = metricas;
        this.reloj = reloj;
    }

    /**
     * @param sendAtDeseado momento calculado a partir de los offsets del evento
     * @return la fila creada, o {@code empty} si ya existía una equivalente
     */
    public Optional<EnvioProgramadoEntity> programar(UUID asistenteId, UUID diaEventoId, UUID eventoId,
                                                     String plantilla, int offsetMin,
                                                     Instant sendAtDeseado, UUID ticketId) {
        Instant ahora = Instant.now(reloj);
        boolean tarde = sendAtDeseado.isBefore(ahora);
        EnvioProgramadoEntity fila = new EnvioProgramadoEntity(UUID.randomUUID(), asistenteId, diaEventoId,
                eventoId, plantilla, offsetMin, tarde ? ahora : sendAtDeseado, tarde);
        fila.setTicketId(ticketId);
        return guardar(fila, sendAtDeseado);
    }

    /**
     * Como {@link #programar}, pero lo que ya venció <b>no</b> se manda tarde: se omite. Para los recordatorios
     * de quien no confirmó, que son un extra: un «falta un día» que llega el mismo día confunde y es un mensaje
     * más que alguien puede reportar.
     */
    public Optional<EnvioProgramadoEntity> programarSiNoVencio(UUID asistenteId, UUID diaEventoId, UUID eventoId,
                                                               String plantilla, int offsetMin, Instant sendAt) {
        if (sendAt.isBefore(Instant.now(reloj))) {
            log.debug("schedule.vencido_omitido asistenteId={} plantilla={} offsetMin={}", asistenteId, plantilla,
                    offsetMin);
            return Optional.empty();
        }
        return programar(asistenteId, diaEventoId, eventoId, plantilla, offsetMin, sendAt, null);
    }

    /**
     * Para enviar ya, no porque la hora prevista pasara: una confirmación recién hecha o una entrada
     * reemitida. No cuenta como envío tardío, porque no lo es.
     */
    public Optional<EnvioProgramadoEntity> programarYa(UUID asistenteId, UUID diaEventoId, UUID eventoId,
                                                       String plantilla, int offsetMin, UUID ticketId) {
        Instant ahora = Instant.now(reloj);
        EnvioProgramadoEntity fila = new EnvioProgramadoEntity(UUID.randomUUID(), asistenteId, diaEventoId,
                eventoId, plantilla, offsetMin, ahora, false);
        fila.setTicketId(ticketId);
        return guardar(fila, ahora);
    }

    /**
     * Como {@link #programarYa}, para algo que la persona pidió: su entrada otra vez. Sale como
     * respuesta a ella y no gasta el tope diario de lo que iniciamos nosotros.
     */
    public Optional<EnvioProgramadoEntity> programarAPedido(UUID asistenteId, UUID diaEventoId, UUID eventoId,
                                                            String plantilla, int offsetMin, UUID ticketId) {
        Instant ahora = Instant.now(reloj);
        EnvioProgramadoEntity fila = new EnvioProgramadoEntity(UUID.randomUUID(), asistenteId, diaEventoId,
                eventoId, plantilla, offsetMin, ahora, false);
        fila.setTicketId(ticketId);
        fila.marcarAPedido();
        return guardar(fila, ahora);
    }

    private Optional<EnvioProgramadoEntity> guardar(EnvioProgramadoEntity fila, Instant sendAtDeseado) {
        try {
            EnvioProgramadoEntity guardada = insercion.insertar(fila);
            if (fila.isTarde()) {
                metricas.envioTardio();
                log.info("schedule.late_send asistenteId={} plantilla={} previsto={} enviado_a={}",
                        fila.getAsistenteId(), fila.getPlantilla(), sendAtDeseado, fila.getSendAt());
            }
            log.info("schedule.created asistenteId={} plantilla={} offsetMin={} sendAt={}",
                    fila.getAsistenteId(), fila.getPlantilla(), fila.getOffsetMin(), fila.getSendAt());
            return Optional.of(guardada);
        } catch (DataIntegrityViolationException e) {
            log.debug("schedule.duplicado asistenteId={} plantilla={} offsetMin={}",
                    fila.getAsistenteId(), fila.getPlantilla(), fila.getOffsetMin());
            return Optional.empty();
        }
    }
}
