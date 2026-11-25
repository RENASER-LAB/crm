package com.renaser.crm.renaser_crm.citas.aplicacion;

import com.renaser.crm.renaser_crm.citas.dominio.Agenda;
import com.renaser.crm.renaser_crm.citas.dominio.AvisoDeCita;
import com.renaser.crm.renaser_crm.citas.dominio.Cita;
import com.renaser.crm.renaser_crm.citas.dominio.EstadoDeCita;
import com.renaser.crm.renaser_crm.citas.dominio.TipoDeAviso;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Telefonos;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Cancelar una cita y marcar si asistió (spec 040, FR-26 y FR-28). Cancelar deja los avisos pendientes en {@code CANCELADO}; solo si el equipo lo
 * pide con la casilla sale el mensaje de reagendar. «No asistió» envía <b>una sola vez</b> el mensaje de reagendar; nada lo marca solo.
 */
@Service
public class CancelarCita {

    private final RepositorioDeCitas repositorio;
    private final GoogleDeAgenda google;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public CancelarCita(RepositorioDeCitas repositorio, GoogleDeAgenda google, AuditoriaService auditoria, Clock reloj) {
        this.repositorio = repositorio;
        this.google = google;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    @Transactional
    public Cita cancelar(UUID citaId, boolean avisar, String actor) {
        Cita c = agendada(citaId);
        Instant ahora = reloj.instant();
        repositorio.cambiarEstado(c.id(), EstadoDeCita.CANCELADA, ahora);
        repositorio.cancelarPendientes(c.id(), "cita_cancelada");
        google.borrar(agenda(c), c);
        if (avisar) avisoDeReagendar(c, ahora);
        auditoria.registrar(actor, Acciones.CITA_CANCELADA, "cita", c.id(), null, "avisar=" + avisar + "; telefono=" + Telefonos.enmascarar(c.telefono()));
        return repositorio.cita(c.id()).orElseThrow();
    }

    @Transactional
    public Cita marcarAsistencia(UUID citaId, boolean asistio, String actor) {
        Cita c = agendada(citaId);
        Instant ahora = reloj.instant();
        repositorio.cambiarEstado(c.id(), asistio ? EstadoDeCita.ASISTIO : EstadoDeCita.NO_ASISTIO, ahora);
        repositorio.cancelarPendientes(c.id(), asistio ? "cita_atendida" : "no_asistio");
        if (!asistio) avisoDeReagendar(c, ahora);
        auditoria.registrar(actor, Acciones.CITA_ASISTENCIA, "cita", c.id(), null, "asistio=" + asistio + "; telefono="
                + Telefonos.enmascarar(c.telefono()));
        return repositorio.cita(c.id()).orElseThrow();
    }

    /** Único por cita y tipo: marcar dos veces no manda dos mensajes. */
    private void avisoDeReagendar(Cita c, Instant ahora) {
        repositorio.insertarAviso(new AvisoDeCita(Uuid7.nuevo(), c.id(), TipoDeAviso.REAGENDAR, ahora, AvisoDeCita.Estado.PENDIENTE, null, 0, null));
    }

    private Cita agendada(UUID citaId) {
        Cita c = repositorio.cita(citaId).orElseThrow(() -> new RecursoNoEncontradoException("No existe esa cita."));
        if (c.estado() != EstadoDeCita.AGENDADA) throw new RechazoConCodigoException(409, "cita_no_agendada", "Esa cita ya no está agendada.");
        return c;
    }

    private Agenda agenda(Cita c) {
        return repositorio.agenda(c.agendaId()).orElseThrow();
    }
}
