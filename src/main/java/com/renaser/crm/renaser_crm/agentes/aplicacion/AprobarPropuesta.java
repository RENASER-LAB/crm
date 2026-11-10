package com.renaser.crm.renaser_crm.agentes.aplicacion;

import com.renaser.crm.renaser_crm.agentes.dominio.EstadoDePropuesta;
import com.renaser.crm.renaser_crm.agentes.dominio.ResultadoValidacion;
import com.renaser.crm.renaser_crm.shared.DatoNoProcesableException;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Aprobar una propuesta (spec 032, FR-007 y D-04). <b>No se ejecuta sola</b>: queda como tarea del equipo, con
 * responsable y fecha. La línea base y la medición empiezan cuando la tarea se marca hecha ({@link MarcarHecha}, D-07).
 * Una propuesta BLOQUEADA por el Validador solo se puede descartar.
 */
@Service
public class AprobarPropuesta {

    private final RepositorioDePropuestas repositorio;
    private final Bitacora bitacora;
    private final Clock reloj;
    private final ZoneId zona;

    public AprobarPropuesta(RepositorioDePropuestas repositorio, Bitacora bitacora, Clock reloj, ZoneId zona) {
        this.repositorio = repositorio;
        this.bitacora = bitacora;
        this.reloj = reloj;
        this.zona = zona;
    }

    /** Lo que sirve para asignar o reasignar: quién y hasta cuándo, ya revisado. */
    static String responsableValido(String responsable) {
        String r = responsable == null ? "" : responsable.strip();
        if (r.length() < 2 || r.length() > 80) {
            throw new DatoNoProcesableException("Indica quién del equipo la hace (de 2 a 80 caracteres).");
        }
        return r;
    }

    static LocalDate fechaValida(LocalDate fecha, LocalDate hoy) {
        if (fecha == null) {
            throw new DatoNoProcesableException("Indica hasta qué fecha.");
        }
        if (fecha.isBefore(hoy)) {
            throw new DatoNoProcesableException("La fecha no puede ser anterior a hoy.");
        }
        return fecha;
    }

    @Transactional
    public PropuestaDeMejoraVista aprobar(UUID id, String responsable, LocalDate fechaLimite, String quien) {
        PropuestaDeMejoraVista p = repositorio.propuesta(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la propuesta " + id));
        if (p.estado() != EstadoDePropuesta.PENDIENTE) {
            throw new OperacionNoPermitidaException("La propuesta ya no está pendiente.");
        }
        if (p.validacion() == ResultadoValidacion.BLOQUEADO) {
            throw new OperacionNoPermitidaException("El Validador bloqueó esta propuesta: solo se puede descartar.");
        }
        LocalDate hoy = reloj.instant().atZone(zona).toLocalDate();
        String quienLaHace = responsableValido(responsable);
        LocalDate fecha = fechaValida(fechaLimite, hoy);

        if (!repositorio.aprobar(id, quien, quienLaHace, fecha, reloj.instant())) {
            throw new OperacionNoPermitidaException("La propuesta ya no está pendiente.");
        }
        bitacora.mejoraDecision(quien, id, "APROBADA");
        return repositorio.propuesta(id).orElseThrow();
    }
}
