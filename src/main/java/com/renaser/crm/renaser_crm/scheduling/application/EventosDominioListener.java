package com.renaser.crm.renaser_crm.scheduling.application;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import com.renaser.crm.renaser_crm.shared.events.AsistenteConfirmado;
import com.renaser.crm.renaser_crm.shared.events.AsistenteEstadoCambiado;
import com.renaser.crm.renaser_crm.shared.events.AsistenteRegistrado;
import com.renaser.crm.renaser_crm.shared.events.DiaConfirmado;
import com.renaser.crm.renaser_crm.shared.events.DiasDeAsistenteCambiados;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.events.HorarioDeDiaCambiado;
import com.renaser.crm.renaser_crm.shared.events.PlantillasDeEventoCambiadas;
import com.renaser.crm.renaser_crm.shared.events.TicketEmitido;

/**
 * Lo que P1 escucha de P2. Cuatro eventos, cuatro reacciones de agenda.
 *
 * <p>{@code AFTER_COMMIT} como manda {@code contracts/events.md}: no se programa nada sobre
 * una transacción de P2 que todavía podría deshacerse. {@code fallbackExecution = true} para
 * que los eventos publicados fuera de transacción —los de un harness de pruebas, por ejemplo—
 * también lleguen.
 */
@Component
public class EventosDominioListener {

    private static final Logger log = LoggerFactory.getLogger(EventosDominioListener.class);

    private final AgendaService agenda;
    private final AgendaBienvenida bienvenida;
    private final AgendaLecciones lecciones;

    public EventosDominioListener(AgendaService agenda, AgendaBienvenida bienvenida, AgendaLecciones lecciones) {
        this.agenda = agenda;
        this.bienvenida = bienvenida;
        this.lecciones = lecciones;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void alRegistrarse(AsistenteRegistrado evento) {
        log.info("schedule.evento tipo=AsistenteRegistrado asistenteId={} enElChat={}",
                evento.asistenteId(), evento.enElChat());
        if (!evento.enElChat()) {
            agenda.programarConfirmacion(evento.asistenteId());
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void alConfirmar(AsistenteConfirmado evento) {
        log.info("schedule.evento tipo=AsistenteConfirmado asistenteId={} dias={}",
                evento.asistenteId(), evento.diaEventoIds() == null ? 0 : evento.diaEventoIds().size());
        agenda.programarParaDias(evento.asistenteId(), evento.diaEventoIds());
        bienvenida.alConfirmar(evento.asistenteId(), evento.diaEventoIds());
        // Spec 044: las lecciones de la campaña, si las tiene encendidas. Sin ellas, no hace nada.
        lecciones.alConfirmar(evento.asistenteId(), evento.diaEventoIds());
    }

    /** Sumó o quitó días por chat: lo quitado deja de recordarse y, si ya está confirmado, lo sumado se programa. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void alCambiarDias(DiasDeAsistenteCambiados evento) {
        log.info("schedule.evento tipo=DiasDeAsistenteCambiados asistenteId={} agregados={} quitados={}",
                evento.asistenteId(), evento.agregados().size(), evento.quitados().size());
        agenda.cancelarDeDias(evento.asistenteId(), evento.quitados(), "dia_quitado");
        if (evento.confirmado()) {
            agenda.programarParaDias(evento.asistenteId(), evento.agregados());
        }
    }

    /** «Confirmo» en la entrada de un día: ese día se recuerda aunque el resto siga sin confirmar. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void alConfirmarDia(DiaConfirmado evento) {
        log.info("schedule.evento tipo=DiaConfirmado asistenteId={} diaEventoId={}",
                evento.asistenteId(), evento.diaEventoId());
        agenda.programarParaDias(evento.asistenteId(), List.of(evento.diaEventoId()));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void alCambiarHorario(HorarioDeDiaCambiado evento) {
        log.info("schedule.evento tipo=HorarioDeDiaCambiado diaEventoId={}", evento.diaEventoId());
        agenda.moverDia(evento);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void alCambiarPlantillas(PlantillasDeEventoCambiadas evento) {
        log.info("schedule.evento tipo=PlantillasDeEventoCambiadas eventoId={}", evento.eventoId());
        agenda.renombrarPlantillas(evento);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void alEmitirTicket(TicketEmitido evento) {
        log.info("schedule.evento tipo=TicketEmitido asistenteId={} diaEventoId={}",
                evento.asistenteId(), evento.diaEventoId());
        agenda.programarQr(evento.asistenteId(), evento.diaEventoId(), evento.ticketId(), evento.entregarYa());
        if (!evento.entregarYa()) {
            // «Sin recibir mensajes» que pagó: solo su entrada (specs/021, D4). Para el resto, no hace nada.
            agenda.programarEntregaPagada(evento.asistenteId(), evento.diaEventoId(), evento.ticketId());
        }
        agenda.programarConEntrada(evento.asistenteId(), evento.diaEventoId());
        bienvenida.alEmitirEntrada(evento.asistenteId(), evento.diaEventoId());
    }

    /**
     * Sólo {@code CANCELADO} y {@code BAJA} cancelan la agenda, exactamente como dice el
     * contrato. {@code NO_SHOW} no cancela nada aquí: lo que evita mandarle la encuesta a quien
     * no fue es la regla de supresión al despertar, no un borrado masivo.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void alCambiarEstado(AsistenteEstadoCambiado evento) {
        if (evento.a() == Estado.CANCELADO || evento.a() == Estado.BAJA) {
            agenda.cancelarPendientes(evento.asistenteId(), "estado=" + evento.a());
        }
    }
}
