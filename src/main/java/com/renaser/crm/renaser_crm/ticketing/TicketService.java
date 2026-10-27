package com.renaser.crm.renaser_crm.ticketing;

import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.DiaEventoRepository;
import com.renaser.crm.renaser_crm.attendee.EventoRepository;
import com.renaser.crm.renaser_crm.attendee.PoliticaEntrada;
import com.renaser.crm.renaser_crm.consent.SupresionGlobalRepository;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.events.TicketEmitido;
import com.renaser.crm.renaser_crm.shared.ports.TicketSigner;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Emisión de tickets. Un ticket vigente por (asistente, día); el {@code exp} del token es el fin de
 * ese día. Cada emisión publica {@link TicketEmitido} para que P1 programe el envío del QR.
 */
@Service
public class TicketService {

    private static final Logger log = LoggerFactory.getLogger(TicketService.class);
    private static final String ACTOR = "ticketing";

    private final TicketCheckinRepository tickets;
    private final DiaEventoRepository dias;
    private final EventoRepository eventos;
    private final AsistenteRepository asistentes;
    private final SupresionGlobalRepository supresiones;
    private final TicketSigner firmante;
    private final AuditoriaService auditoria;
    private final ApplicationEventPublisher publicador;
    private final PoliticaEntrada politica;
    private final Clock reloj;
    private final ZoneId zonaPorDefecto;

    public TicketService(TicketCheckinRepository tickets, DiaEventoRepository dias,
                         EventoRepository eventos, AsistenteRepository asistentes,
                         SupresionGlobalRepository supresiones, TicketSigner firmante,
                         AuditoriaService auditoria, ApplicationEventPublisher publicador,
                         PoliticaEntrada politica, Clock reloj, ZoneId zonaPorDefecto) {
        this.tickets = tickets;
        this.dias = dias;
        this.eventos = eventos;
        this.asistentes = asistentes;
        this.supresiones = supresiones;
        this.firmante = firmante;
        this.auditoria = auditoria;
        this.publicador = publicador;
        this.politica = politica;
        this.reloj = reloj;
        this.zonaPorDefecto = zonaPorDefecto;
    }

    /** Devuelve el ticket vigente de ese día o emite uno si no hay. Idempotente. */
    @Transactional
    public TicketCheckin emitirSiFalta(UUID asistenteId, UUID diaEventoId) {
        Optional<TicketCheckin> vigente = tickets
                .findFirstByAsistenteIdAndDiaEventoIdAndInvalidadoEnIsNullOrderByEmitidoEnDesc(
                        asistenteId, diaEventoId);
        return vigente.orElseGet(() -> emitir(asistenteId, diaEventoId));
    }

    /**
     * Check-in manual en la puerta: quien está ahí decide, con motivo y usuario auditados, aunque la
     * inscripción sea de pago y no figure el pago (pagó en efectivo, el aviso de la pasarela se demoró).
     * Es el único camino que no pasa por {@link PoliticaEntrada}.
     */
    @Transactional
    public TicketCheckin emitirSiFaltaPorStaff(UUID asistenteId, UUID diaEventoId) {
        return tickets.findFirstByAsistenteIdAndDiaEventoIdAndInvalidadoEnIsNullOrderByEmitidoEnDesc(
                        asistenteId, diaEventoId)
                .orElseGet(() -> emitir(asistenteId, diaEventoId, false, true));
    }

    /** Invalida el ticket vigente de ese día (si lo hay) y emite uno nuevo: {@code reenviar-qr}. */
    @Transactional
    public TicketCheckin reemitir(UUID asistenteId, UUID diaEventoId) {
        invalidarVigentes(asistenteId, diaEventoId);
        return emitir(asistenteId, diaEventoId);
    }

    /**
     * Pedido de reenvío de la propia persona (acción {@code REENVIAR_QR} del agente): reemite sus
     * tickets <b>vigentes</b>, si está inscrita ({@code REGISTRADO} o {@code CONFIRMADO}).
     *
     * <p>No solo a quien confirmó: el ticket se emite al registrarse, y mucha gente nunca pulsa
     * «Confirmo». Quien canceló, pidió la baja o ya entró no recibe una entrada nueva.
     *
     * <p>No emite para días sin ticket: crear una entrada por un mensaje de texto sería saltarse
     * la inscripción.
     *
     * @param diaEventoId opcional: si viene, solo ese día
     * @return los tickets reemitidos; vacío si no había nada que reenviar
     */
    @Transactional
    public List<TicketCheckin> reemitirVigentes(UUID asistenteId, UUID diaEventoId) {
        boolean inscrito = asistentes.findById(asistenteId)
                .map(a -> a.getEstado() == Estado.REGISTRADO || a.getEstado() == Estado.CONFIRMADO)
                .orElse(false);
        if (!inscrito) {
            return List.of();
        }
        Instant ahora = reloj.instant();
        return tickets.findByAsistenteId(asistenteId).stream()
                .filter(t -> !t.estaInvalidado() && t.getExpiraEn().isAfter(ahora))
                .map(TicketCheckin::getDiaEventoId)
                .filter(dia -> diaEventoId == null || dia.equals(diaEventoId))
                .distinct()
                .map(dia -> reemitir(asistenteId, dia))
                .toList();
    }

    /**
     * La entrada de ese día, para mandarla ya: quien se inscribió por WhatsApp la está esperando
     * en el chat. Si tenía una vigente se reemite, igual que un {@code reenviar-qr}.
     */
    @Transactional
    public TicketCheckin entregarYa(UUID asistenteId, UUID diaEventoId) {
        invalidarVigentes(asistenteId, diaEventoId);
        return emitir(asistenteId, diaEventoId, true, false);
    }

    @Transactional
    public TicketCheckin emitir(UUID asistenteId, UUID diaEventoId) {
        return emitir(asistenteId, diaEventoId, false, false);
    }

    /** Todo ticket nace aquí. Sin pago no hay entrada (R0), salvo el check-in manual del staff. */
    private TicketCheckin emitir(UUID asistenteId, UUID diaEventoId, boolean entregarYa, boolean porStaff) {
        if (!porStaff) {
            politica.exigirEntradaPermitida(asistenteId);
        }
        DiaEvento dia = dias.findById(diaEventoId).orElseThrow(
                () -> new RecursoNoEncontradoException("No existe el día " + diaEventoId));
        Instant exp = dia.finEn(zonaDe(dia));
        UUID ticketId = Uuid7.nuevo(reloj);
        String token = firmante.sign(ticketId, asistenteId, diaEventoId, exp);
        TicketCheckin ticket = tickets.save(new TicketCheckin(ticketId, asistenteId, diaEventoId,
                token, reloj.instant(), exp));

        auditoria.registrar(ACTOR, Acciones.TICKET_EMITIDO, "TICKET", ticketId, null,
                "{\"asistente\":\"" + asistenteId + "\",\"dia\":\"" + diaEventoId + "\"}");

        // El ticket siempre se crea —quien está en la puerta tiene que poder entrar— pero a quien
        // pidió la baja no se le anuncia: TicketEmitido es lo que hace que P1 programe el envío del
        // QR por WhatsApp. El gate lo frenaría igual, pero no se le pide a nadie que lo intente.
        if (anunciable(asistenteId)) {
            publicador.publishEvent(new TicketEmitido(asistenteId, diaEventoId, ticketId, entregarYa));
            log.info("Ticket {} emitido para asistente {} día {}", ticketId, asistenteId,
                    diaEventoId);
        } else {
            auditoria.registrar(ACTOR, Acciones.TICKET_NO_ANUNCIADO, "TICKET", ticketId, "BAJA",
                    "{\"asistente\":\"" + asistenteId + "\",\"dia\":\"" + diaEventoId + "\"}");
            log.info("Ticket {} emitido sin anunciar: el asistente {} pidió la baja", ticketId,
                    asistenteId);
        }
        return ticket;
    }

    /**
     * Vuelve a anunciar los tickets vigentes de la persona (specs/021): quien se inscribió sin recibir mensajes y
     * después acepta (ACEPTO) tiene sus entradas, pero la agenda no programó nada. Cada anuncio hace lo de siempre:
     * programa la entrada de ese día (los que ya terminaron los descarta la agenda) y, si el evento lo pide, su
     * recordatorio, ubicación y encuesta.
     */
    @Transactional
    public int anunciarVigentes(UUID asistenteId) {
        if (!anunciable(asistenteId)) {
            return 0;
        }
        Instant ahora = reloj.instant();
        List<TicketCheckin> vigentes = tickets.findByAsistenteId(asistenteId).stream()
                .filter(t -> !t.estaInvalidado() && t.getExpiraEn().isAfter(ahora))
                .toList();
        vigentes.forEach(t -> publicador.publishEvent(
                new TicketEmitido(asistenteId, t.getDiaEventoId(), t.getId(), false)));
        return vigentes.size();
    }

    /** Falso si el asistente está en {@code BAJA} o su teléfono está suprimido globalmente. */
    private boolean anunciable(UUID asistenteId) {
        Optional<Asistente> asistente = asistentes.findById(asistenteId);
        if (asistente.isEmpty()) {
            return false;
        }
        if (asistente.get().getEstado() == Estado.BAJA) {
            return false;
        }
        return !supresiones.existsByTelefonoNormalizado(asistente.get().getTelefonoNormalizado());
    }

    @Transactional
    public void invalidarVigentes(UUID asistenteId, UUID diaEventoId) {
        List<TicketCheckin> previos = tickets.findByAsistenteIdAndDiaEventoId(asistenteId,
                diaEventoId);
        Instant ahora = reloj.instant();
        for (TicketCheckin previo : previos) {
            if (!previo.estaInvalidado()) {
                previo.invalidar(ahora);
                auditoria.registrar(ACTOR, Acciones.TICKET_INVALIDADO, "TICKET", previo.getId(),
                        "REEMISION", "{\"asistente\":\"" + asistenteId + "\"}");
            }
        }
    }

    private ZoneId zonaDe(DiaEvento dia) {
        return eventos.findById(dia.getEventoId())
                .map(e -> e.getZona())
                .orElse(zonaPorDefecto);
    }
}
