package com.renaser.crm.renaser_crm.scheduling.application;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoEntity;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoRepository;

/**
 * El {@code INSERT} de una fila de agenda, en su propia transacción.
 *
 * <p>Separado de {@link ProgramacionEscritor} para que la violación de clave única haga
 * rollback <b>de esta transacción y sólo de esta</b>, y el {@code catch} de quien llama vea
 * la excepción en vez de un {@code UnexpectedRollbackException} en el commit.
 *
 * <p>Es también lo que permite programar cinco envíos de golpe sin que un duplicado tumbe los
 * otros cuatro.
 */
@Service
public class ProgramacionInsercion {

    private final EnvioProgramadoRepository agenda;

    public ProgramacionInsercion(EnvioProgramadoRepository agenda) {
        this.agenda = agenda;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public EnvioProgramadoEntity insertar(EnvioProgramadoEntity fila) {
        return agenda.saveAndFlush(fila);
    }
}
