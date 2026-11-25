package com.renaser.crm.renaser_crm.citas.aplicacion;

import com.renaser.crm.renaser_crm.citas.dominio.Agenda;
import com.renaser.crm.renaser_crm.citas.dominio.Cita;
import com.renaser.crm.renaser_crm.citas.dominio.EstadoDeCita;
import com.renaser.crm.renaser_crm.citas.dominio.ModoDeCobro;
import com.renaser.crm.renaser_crm.citas.dominio.OrigenDeCita;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.TelefonoInvalidoException;
import com.renaser.crm.renaser_crm.shared.TelefonoNormalizador;
import com.renaser.crm.renaser_crm.shared.Telefonos;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.EtapaDeOportunidad;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Agendar una cita (spec 040, FR-18 a FR-21 y FR-27): un horario libre queda {@code AGENDADA}; dos pedidos a la vez por el mismo horario, uno
 * gana y el otro recibe {@code 409 horario_ocupado}; reintentar con la misma {@code Idempotency-Key} devuelve la misma cita; una persona no tiene
 * dos citas futuras en la misma agenda ({@code 409 ya_tiene_cita}). Programa los avisos y, si la agenda está ligada a un evento, marca la etapa «Cita».
 */
@Service
public class AgendarCita {

    /** El pedido: {@code clave} es la {@code Idempotency-Key} (opcional). */
    public record Pedido(UUID agendaId, String telefono, String nombre, Instant inicio, String clave, OrigenDeCita origen, String actor) {
    }

    private final RepositorioDeCitas repositorio;
    private final ReservaDeHorario reserva;
    private final GoogleDeAgenda google;
    private final EtapaDeOportunidad etapas;
    private final TelefonoNormalizador telefonos;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public AgendarCita(RepositorioDeCitas repositorio, ReservaDeHorario reserva, GoogleDeAgenda google, EtapaDeOportunidad etapas,
                       TelefonoNormalizador telefonos, AuditoriaService auditoria, Clock reloj) {
        this.repositorio = repositorio;
        this.reserva = reserva;
        this.google = google;
        this.etapas = etapas;
        this.telefonos = telefonos;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    @Transactional
    public Cita agendar(Pedido p) {
        String telefono;
        try {
            telefono = telefonos.normalizar(p.telefono());
        } catch (TelefonoInvalidoException e) {
            throw new RechazoConCodigoException(422, "telefono_invalido", "El teléfono no es válido.");
        }
        String nombre = p.nombre() == null || p.nombre().isBlank() ? null : p.nombre().strip();
        if (nombre != null && nombre.length() > 120) nombre = nombre.substring(0, 120);
        if (p.clave() != null) {
            var previa = repositorio.citaPorClave(p.clave());
            if (previa.isPresent()) {
                Cita c = previa.get();
                if (c.agendaId().equals(p.agendaId()) && c.telefono().equals(telefono) && c.inicio().equals(p.inicio())) return c;
                throw new RechazoConCodigoException(409, "idempotencia_conflicto", "Esa clave ya se usó para otra cita.");
            }
        }
        Agenda agenda = repositorio.agenda(p.agendaId()).orElseThrow(() -> new RecursoNoEncontradoException("No existe esa agenda."));
        if (!agenda.activa() || agenda.archivada()) {
            throw new RechazoConCodigoException(409, "agenda_inactiva", "La agenda no está activa.");
        }
        Instant ahora = reloj.instant();
        var existente = repositorio.futuraAgendada(agenda.id(), telefono, ahora);
        if (existente.isPresent()) {
            throw new RechazoConCodigoException(409, "ya_tiene_cita", "La persona ya tiene una cita agendada (" + existente.get().id()
                    + "): la salida es reagendar.");
        }
        reserva.exigirLibre(agenda, p.inicio());
        Cita cita = new Cita(Uuid7.nuevo(), agenda.id(), telefono, nombre, p.inicio(), p.inicio().plus(Duration.ofMinutes(agenda.duracionMin())),
                EstadoDeCita.AGENDADA, p.origen(), null, p.clave(), null, p.actor(), ahora, ahora, agenda.cobroModo() != ModoDeCobro.SIN_COBRO);
        reserva.guardar(cita);
        reserva.programarAvisos(agenda, cita);
        google.crear(agenda, cita);
        marcarEtapa(agenda, telefono, p.actor());
        auditoria.registrar(p.actor(), Acciones.CITA_AGENDADA, "cita", cita.id(), null, "agenda=" + agenda.id() + "; inicio=" + cita.inicio()
                + "; origen=" + p.origen() + "; telefono=" + Telefonos.enmascarar(telefono));
        return repositorio.cita(cita.id()).orElse(cita);
    }

    private void marcarEtapa(Agenda agenda, String telefono, String actor) {
        if (agenda.eventoId() == null) return;
        // La cita anterior de la misma persona en esta agenda: un «Perdido» puesto después de ella se respeta.
        Instant previa = repositorio.dePersona(telefono).stream().filter(c -> c.agendaId().equals(agenda.id())
                && c.estado() != EstadoDeCita.AGENDADA).map(Cita::creadaEn).max(java.util.Comparator.naturalOrder()).orElse(null);
        etapas.marcarCita(telefono, agenda.eventoId(), actor == null ? "AGENDA" : actor, previa);
    }

    /** ¿La etapa «Cita» se marca para esta agenda? Sin evento ligado, no (y el detalle de la cita lo dice). */
    public static boolean marcaEtapa(Agenda agenda) {
        return agenda.eventoId() != null;
    }

    /** Solo para leer: citas de una persona. */
    @Transactional(readOnly = true)
    public List<Cita> deLaPersona(String telefono) {
        return repositorio.dePersona(telefono);
    }
}
