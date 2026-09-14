package com.renaser.crm.renaser_crm.ticketing;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Inserta la fila de {@code escaneo} en <b>transacción propia</b>.
 *
 * <p>La UNIQUE de {@code escaneo.ticket_id} es la que decide si es el primer escaneo: no se
 * consulta antes (dos escáneres a la vez se pisarían). Como una violación de unicidad marca la
 * transacción para rollback, el insert vive aislado y {@link CheckinService} atrapa el fallo sin
 * perder lo demás.
 */
@Component
public class EscaneoRegistrar {

    private final EscaneoRepository escaneos;

    public EscaneoRegistrar(EscaneoRepository escaneos) {
        this.escaneos = escaneos;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Escaneo registrar(Escaneo escaneo) {
        return escaneos.saveAndFlush(escaneo);
    }
}
