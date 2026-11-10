package com.renaser.crm.renaser_crm.agentes.aplicacion;

import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Descartar una propuesta pendiente (spec 032, FR-006). También sirve para las que el Validador bloqueó. */
@Service
public class DescartarPropuesta {

    private final RepositorioDePropuestas repositorio;
    private final Bitacora bitacora;
    private final Clock reloj;

    public DescartarPropuesta(RepositorioDePropuestas repositorio, Bitacora bitacora, Clock reloj) {
        this.repositorio = repositorio;
        this.bitacora = bitacora;
        this.reloj = reloj;
    }

    @Transactional
    public PropuestaDeMejoraVista descartar(UUID id, String quien) {
        repositorio.propuesta(id).orElseThrow(() -> new RecursoNoEncontradoException("No existe la propuesta " + id));
        if (!repositorio.descartar(id, quien, reloj.instant())) {
            throw new OperacionNoPermitidaException("La propuesta ya no está pendiente.");
        }
        bitacora.mejoraDecision(quien, id, "DESCARTADA");
        return repositorio.propuesta(id).orElseThrow();
    }
}
