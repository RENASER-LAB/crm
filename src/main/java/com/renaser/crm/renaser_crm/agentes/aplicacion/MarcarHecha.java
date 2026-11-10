package com.renaser.crm.renaser_crm.agentes.aplicacion;

import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** El equipo marca la tarea como hecha: desde ese momento corre la medición a los 7 y 14 días (spec 032, D-04). */
@Service
public class MarcarHecha {

    private final RepositorioDePropuestas repositorio;
    private final Bitacora bitacora;
    private final Clock reloj;

    public MarcarHecha(RepositorioDePropuestas repositorio, Bitacora bitacora, Clock reloj) {
        this.repositorio = repositorio;
        this.bitacora = bitacora;
        this.reloj = reloj;
    }

    @Transactional
    public PropuestaDeMejoraVista marcar(UUID id, String quien) {
        repositorio.propuesta(id).orElseThrow(() -> new RecursoNoEncontradoException("No existe la propuesta " + id));
        if (!repositorio.marcarHecha(id, reloj.instant())) {
            throw new OperacionNoPermitidaException("Solo se puede marcar hecha una tarea aprobada que todavía no se hizo.");
        }
        bitacora.mejoraDecision(quien, id, "HECHA");
        return repositorio.propuesta(id).orElseThrow();
    }
}
