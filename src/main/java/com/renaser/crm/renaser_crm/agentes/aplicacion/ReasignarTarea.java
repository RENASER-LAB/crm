package com.renaser.crm.renaser_crm.agentes.aplicacion;

import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Cambiar quién hace una tarea aprobada o hasta cuándo, mientras no se haya marcado hecha (spec 032, D-04). */
@Service
public class ReasignarTarea {

    private final RepositorioDePropuestas repositorio;
    private final Bitacora bitacora;
    private final Clock reloj;
    private final ZoneId zona;

    public ReasignarTarea(RepositorioDePropuestas repositorio, Bitacora bitacora, Clock reloj, ZoneId zona) {
        this.repositorio = repositorio;
        this.bitacora = bitacora;
        this.reloj = reloj;
        this.zona = zona;
    }

    @Transactional
    public PropuestaDeMejoraVista reasignar(UUID id, String responsable, LocalDate fechaLimite, String quien) {
        repositorio.propuesta(id).orElseThrow(() -> new RecursoNoEncontradoException("No existe la propuesta " + id));
        String r = AprobarPropuesta.responsableValido(responsable);
        LocalDate f = AprobarPropuesta.fechaValida(fechaLimite, reloj.instant().atZone(zona).toLocalDate());
        if (!repositorio.cambiarTarea(id, r, f, reloj.instant())) {
            throw new OperacionNoPermitidaException("Solo se puede cambiar una tarea aprobada que todavía no se hizo.");
        }
        bitacora.mejoraDecision(quien, id, "TAREA_CAMBIADA");
        return repositorio.propuesta(id).orElseThrow();
    }
}
