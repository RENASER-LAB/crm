package com.renaser.crm.renaser_crm.seguimiento.aplicacion;

import com.renaser.crm.renaser_crm.shared.events.AsistenteEstadoCambiado;
import com.renaser.crm.renaser_crm.shared.events.AsistenteRegistrado;
import com.renaser.crm.renaser_crm.shared.events.AsistenteSolicitoBaja;
import com.renaser.crm.renaser_crm.shared.events.RespuestaDeInteresRegistrada;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * El puntaje base se recalcula <b>al instante</b> cuando cambia una señal (spec 031, D-06): la persona respondió, se
 * inscribió, cambió su estado o pidió la baja. Corre cuando la transacción de quien publicó el evento ya terminó y en la
 * suya propia: un fallo aquí no deshace lo que causó el cambio (el diario lo corrige).
 */
@Component
@ConditionalOnProperty(name = "renaser.seguimiento.habilitado", havingValue = "true")
public class RecalcularAlCambiarUnaSenal {

    private static final Logger log = LoggerFactory.getLogger(RecalcularAlCambiarUnaSenal.class);

    private final RecalcularPuntajes recalcular;
    private final RepositorioDeSeguimiento repositorio;

    public RecalcularAlCambiarUnaSenal(RecalcularPuntajes recalcular, RepositorioDeSeguimiento repositorio) {
        this.recalcular = recalcular;
        this.repositorio = repositorio;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void alResponder(RespuestaDeInteresRegistrada e) {
        intentar(e.telefonoNormalizado());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void alRegistrarse(AsistenteRegistrado e) {
        repositorio.telefonoDelAsistente(e.asistenteId()).ifPresent(this::intentar);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void alCambiarElEstado(AsistenteEstadoCambiado e) {
        repositorio.telefonoDelAsistente(e.asistenteId()).ifPresent(this::intentar);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void alPedirLaBaja(AsistenteSolicitoBaja e) {
        intentar(e.telefono());
    }

    private void intentar(String telefono) {
        try {
            recalcular.delTelefono(telefono);
        } catch (RuntimeException ex) {
            log.warn("seguimiento.recalculo_fallo tipo={}", ex.getClass().getSimpleName());
        }
    }
}
