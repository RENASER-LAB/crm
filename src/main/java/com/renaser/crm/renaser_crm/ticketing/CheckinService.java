package com.renaser.crm.renaser_crm.ticketing;

import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.AsistenteService;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.dto.ModoCheckin;
import com.renaser.crm.renaser_crm.shared.dto.ResultadoScan;
import com.renaser.crm.renaser_crm.shared.ports.TicketClaims;
import com.renaser.crm.renaser_crm.shared.ports.TicketSigner;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * Check-in en la puerta. Orden de verificación: firma → {@code exp} → {@code invalidado_en} →
 * insert en {@code escaneo}.
 *
 * <p>La clase <b>no</b> es transaccional a propósito: el insert va aislado en
 * {@link EscaneoRegistrar} para poder atrapar la violación de unicidad sin arrastrar el resto.
 */
@Service
public class CheckinService {

    private static final Logger log = LoggerFactory.getLogger(CheckinService.class);
    private static final String ACTOR = "checkin";
    private static final int MOTIVO_MINIMO = 5;

    private final TicketSigner firmante;
    private final TicketCheckinRepository tickets;
    private final TicketService ticketService;
    private final EscaneoRepository escaneos;
    private final EscaneoRegistrar registrar;
    private final AsistenteRepository asistentes;
    private final AsistenteService asistenteService;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public CheckinService(TicketSigner firmante, TicketCheckinRepository tickets,
                          TicketService ticketService, EscaneoRepository escaneos,
                          EscaneoRegistrar registrar, AsistenteRepository asistentes,
                          AsistenteService asistenteService, AuditoriaService auditoria,
                          Clock reloj) {
        this.firmante = firmante;
        this.tickets = tickets;
        this.ticketService = ticketService;
        this.escaneos = escaneos;
        this.registrar = registrar;
        this.asistentes = asistentes;
        this.asistenteService = asistenteService;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    public ResultadoCheckin escanear(String token, String dispositivoId, Instant escaneadoEn) {
        Optional<TicketClaims> verificado = firmante.verify(token);
        if (verificado.isEmpty()) {
            auditoria.registrarSiempre(ACTOR, Acciones.CHECKIN_RECHAZADO, "TICKET", null,
                    "FIRMA_INVALIDA", "{\"dispositivo\":\"" + texto(dispositivoId) + "\"}");
            return ResultadoCheckin.invalido();
        }
        TicketClaims claims = verificado.get();
        Instant momento = momentoDe(escaneadoEn);
        Optional<TicketCheckin> ticket = tickets.findById(claims.ticketId());

        // Si el día pasó a terminar más tarde, la fila se extendió y manda sobre lo firmado en el QR.
        boolean extendido = ticket.map(t -> t.getExpiraEn().isAfter(momento)).orElse(false);
        if (claims.vencido(momento) && !extendido) {
            auditar(Acciones.CHECKIN_RECHAZADO, claims, "VENCIDO", dispositivoId);
            return new ResultadoCheckin(ResultadoScan.VENCIDO, nombreDe(claims.asistenteId()),
                    claims.diaEventoId(), null);
        }

        if (ticket.isEmpty()) {
            auditar(Acciones.CHECKIN_RECHAZADO, claims, "TICKET_INEXISTENTE", dispositivoId);
            return ResultadoCheckin.invalido();
        }
        if (ticket.get().estaInvalidado()) {
            auditar(Acciones.CHECKIN_RECHAZADO, claims, "TICKET_INVALIDADO", dispositivoId);
            return new ResultadoCheckin(ResultadoScan.INVALIDO, null, claims.diaEventoId(), null);
        }

        return registrarEntrada(claims.ticketId(), claims.asistenteId(), claims.diaEventoId(),
                momento, dispositivoId, ModoCheckin.QR, null, null);
    }

    /** Cola offline del escáner: un resultado por token, en el mismo orden. */
    public List<ResultadoCheckin> escanearLote(List<EntradaLote> entradas) {
        return entradas.stream()
                .map(e -> escanear(e.token(), e.dispositivoId(), e.escaneadoEn()))
                .toList();
    }

    /**
     * Alta manual del staff: exige motivo (≥ {@value #MOTIVO_MINIMO} caracteres) y usuario.
     * Emite o reutiliza el ticket del día para que la misma UNIQUE de {@code escaneo.ticket_id}
     * siga decidiendo los duplicados.
     */
    public ResultadoCheckin manual(UUID asistenteId, UUID diaEventoId, String motivo,
                                   String staffUsuario) {
        if (motivo == null || motivo.trim().length() < MOTIVO_MINIMO) {
            throw new IllegalArgumentException(
                    "El motivo del check-in manual debe tener al menos " + MOTIVO_MINIMO + " caracteres");
        }
        if (staffUsuario == null || staffUsuario.isBlank()) {
            throw new IllegalArgumentException("Falta el usuario del staff");
        }
        // Antes de emitir: sin esta comprobación un id equivocado tecleado en la puerta reventaba
        // contra la clave ajena de ticket_checkin y el staff veía un 500.
        if (asistenteId == null || !asistentes.existsById(asistenteId)) {
            throw new RecursoNoEncontradoException("No existe el asistente " + asistenteId);
        }
        TicketCheckin ticket = ticketService.emitirSiFaltaPorStaff(asistenteId, diaEventoId);
        ResultadoCheckin resultado = registrarEntrada(ticket.getId(), asistenteId, diaEventoId,
                momentoDe(null), null, ModoCheckin.MANUAL, motivo, staffUsuario);
        auditoria.registrarSiempre(ACTOR, Acciones.CHECKIN_MANUAL, "ASISTENTE", asistenteId,
                motivo, "{\"staff\":\"" + texto(staffUsuario) + "\",\"resultado\":\""
                        + resultado.resultado() + "\"}");
        return resultado;
    }

    private ResultadoCheckin registrarEntrada(UUID ticketId, UUID asistenteId, UUID diaEventoId,
                                              Instant momento, String dispositivoId,
                                              ModoCheckin modo, String motivo, String staff) {
        try {
            registrar.registrar(new Escaneo(ticketId, asistenteId, diaEventoId, momento,
                    reloj.instant(), dispositivoId, modo, motivo, staff));
        } catch (DataIntegrityViolationException e) {
            Instant primero = escaneos.findByTicketId(ticketId)
                    .map(Escaneo::getEscaneadoEn)
                    .orElse(momento);
            log.info("Ticket {} ya escaneado a las {}", ticketId, primero);
            auditoria.registrarSiempre(ACTOR, Acciones.CHECKIN_RECHAZADO, "TICKET", ticketId,
                    "YA_ESCANEADO", "{\"primerEscaneo\":\"" + primero + "\"}");
            return new ResultadoCheckin(ResultadoScan.YA_ESCANEADO, nombreDe(asistenteId),
                    diaEventoId, primero);
        }

        asistenteService.marcarAsistio(asistenteId, ACTOR,
                modo == ModoCheckin.MANUAL ? "CHECKIN_MANUAL" : "CHECKIN_QR");
        auditoria.registrarSiempre(ACTOR, Acciones.CHECKIN, "TICKET", ticketId, modo.name(),
                "{\"asistente\":\"" + asistenteId + "\",\"dia\":\"" + diaEventoId + "\"}");
        return new ResultadoCheckin(ResultadoScan.VALIDO, nombreDe(asistenteId), diaEventoId, null);
    }

    /**
     * La hora del escáner manda si es creíble: un token válido a las 11:30 sincronizado a las 13:00
     * (cola offline) no puede volverse {@code VENCIDO} por el retraso.
     */
    private Instant momentoDe(Instant escaneadoEn) {
        Instant ahora = reloj.instant();
        if (escaneadoEn == null || escaneadoEn.isAfter(ahora.plus(5, ChronoUnit.MINUTES))) {
            return ahora;
        }
        return escaneadoEn;
    }

    private String nombreDe(UUID asistenteId) {
        return asistentes.findById(asistenteId).map(Asistente::getNombre).orElse(null);
    }

    private void auditar(String accion, TicketClaims claims, String motivo, String dispositivoId) {
        auditoria.registrarSiempre(ACTOR, accion, "TICKET", claims.ticketId(), motivo,
                "{\"asistente\":\"" + claims.asistenteId() + "\",\"dispositivo\":\""
                        + texto(dispositivoId) + "\"}");
    }

    private String texto(String valor) {
        return valor == null ? "" : valor.replace("\"", "'");
    }

    /** Una entrada de la cola offline. */
    public record EntradaLote(String token, String dispositivoId, Instant escaneadoEn) {
    }
}
