package com.renaser.crm.renaser_crm.citas.aplicacion;

import com.renaser.crm.renaser_crm.citas.dominio.Agenda;
import com.renaser.crm.renaser_crm.citas.dominio.Cita;
import com.renaser.crm.renaser_crm.citas.dominio.EstadoDeCita;
import com.renaser.crm.renaser_crm.citas.dominio.OrigenDeCita;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Telefonos;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reagendar (spec 040, FR-25): la cita vieja pasa a {@code REAGENDADA} y sus avisos pendientes a {@code CANCELADO}; nace la nueva con sus
 * propios avisos. Sirve desde una cita agendada y también desde una «No asistió» (el botón del mensaje de reagendar). A un horario ocupado: 409.
 */
@Service
public class ReagendarCita {

    private final RepositorioDeCitas repositorio;
    private final ReservaDeHorario reserva;
    private final GoogleDeAgenda google;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public ReagendarCita(RepositorioDeCitas repositorio, ReservaDeHorario reserva, GoogleDeAgenda google, AuditoriaService auditoria, Clock reloj) {
        this.repositorio = repositorio;
        this.reserva = reserva;
        this.google = google;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    @Transactional
    public Cita reagendar(UUID citaId, Instant nuevoInicio, String clave, OrigenDeCita origen, String actor) {
        if (clave != null) {
            var previa = repositorio.citaPorClave(clave);
            if (previa.isPresent()) {
                Cita c = previa.get();
                if (c.reagendadaDe() != null && c.reagendadaDe().equals(citaId) && c.inicio().equals(nuevoInicio)) return c;
                throw new RechazoConCodigoException(409, "idempotencia_conflicto", "Esa clave ya se usó para otra cita.");
            }
        }
        Cita vieja = repositorio.cita(citaId).orElseThrow(() -> new RecursoNoEncontradoException("No existe esa cita."));
        if (vieja.estado() != EstadoDeCita.AGENDADA && vieja.estado() != EstadoDeCita.NO_ASISTIO) {
            throw new RechazoConCodigoException(409, "cita_no_agendada", "Esa cita ya no se puede reagendar.");
        }
        Agenda agenda = repositorio.agenda(vieja.agendaId()).orElseThrow();
        if (!agenda.activa() || agenda.archivada()) throw new RechazoConCodigoException(409, "agenda_inactiva", "La agenda no está activa.");
        reserva.exigirLibre(agenda, nuevoInicio);
        Instant ahora = reloj.instant();
        repositorio.cambiarEstado(vieja.id(), EstadoDeCita.REAGENDADA, ahora);
        repositorio.cancelarPendientes(vieja.id(), "reagendada");
        google.borrar(agenda, vieja);
        Cita nueva = new Cita(Uuid7.nuevo(), agenda.id(), vieja.telefono(), vieja.nombre(), nuevoInicio,
                nuevoInicio.plus(Duration.ofMinutes(agenda.duracionMin())), EstadoDeCita.AGENDADA, origen, vieja.id(), clave, null, actor,
                ahora, ahora, vieja.pagoPendiente());
        reserva.guardar(nueva);
        reserva.programarAvisos(agenda, nueva);
        google.crear(agenda, nueva);
        auditoria.registrar(actor, Acciones.CITA_REAGENDADA, "cita", nueva.id(), null, "de=" + vieja.id() + "; inicio=" + nuevoInicio
                + "; telefono=" + Telefonos.enmascarar(nueva.telefono()));
        return repositorio.cita(nueva.id()).orElse(nueva);
    }
}
