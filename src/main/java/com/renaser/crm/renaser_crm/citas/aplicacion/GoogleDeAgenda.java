package com.renaser.crm.renaser_crm.citas.aplicacion;

import com.renaser.crm.renaser_crm.citas.dominio.Agenda;
import com.renaser.crm.renaser_crm.citas.dominio.Cita;
import com.renaser.crm.renaser_crm.citas.dominio.GrillaDeHorarios.Intervalo;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Lo que una agenda hace con su Google Calendar (spec 040): descontar lo ocupado, y crear, mover o borrar el evento de cada cita. Una agenda
 * sin Google conectado no hace nada. <b>Un fallo de Google nunca impide agendar</b>: se anota y la cita queda igual (la agenda propia es la base).
 *
 * <p>Crear y borrar el evento corren <b>después del commit</b> de la cita: la llamada a Google (lenta, externa) no sostiene la transacción del
 * horario ni su bloqueo, y si la cita no llega a confirmarse nunca sale un evento.
 */
@Component
public class GoogleDeAgenda {

    private static final Logger log = LoggerFactory.getLogger(GoogleDeAgenda.class);

    private final CalendarioDeResponsable calendario;
    private final CifradoDeGoogle cifrado;
    private final RepositorioDeCitas repositorio;
    private final TransactionTemplate nueva;

    public GoogleDeAgenda(CalendarioDeResponsable calendario, CifradoDeGoogle cifrado, RepositorioDeCitas repositorio,
                          PlatformTransactionManager transacciones) {
        this.calendario = calendario;
        this.cifrado = cifrado;
        this.repositorio = repositorio;
        this.nueva = new TransactionTemplate(transacciones);
        this.nueva.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** Corre la acción cuando la transacción en curso se confirma; sin transacción, de inmediato. Si se revierte, no corre. */
    private void despuesDelCommit(Runnable accion) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            accion.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    nueva.executeWithoutResult(t -> accion.run());
                } catch (RuntimeException e) {
                    log.warn("agenda.google.despues_del_commit_fallo causa={}", e.getMessage());
                }
            }
        });
    }

    private Optional<String> refresco(Agenda agenda) {
        if (!calendario.configurado() || !agenda.conGoogle()) return Optional.empty();
        try {
            return repositorio.refrescoCifrado(agenda.id()).map(c -> cifrado.descifrar(c, agenda.id().toString()));
        } catch (RuntimeException e) {
            log.warn("agenda.google.permiso_ilegible agenda={}", agenda.id());
            return Optional.empty();
        }
    }

    public List<Intervalo> ocupados(Agenda agenda, Instant desde, Instant hasta) {
        Optional<String> refresco = refresco(agenda);
        if (refresco.isEmpty()) return List.of();
        try {
            return calendario.ocupados(refresco.get(), agenda.googleCalendarioId(), desde, hasta);
        } catch (RuntimeException e) {
            log.warn("agenda.google.ocupados_no_disponible agenda={} causa={}", agenda.id(), e.getMessage());
            return List.of();
        }
    }

    private CalendarioDeResponsable.Evento evento(Agenda a, Cita c) {
        String quien = c.nombre() == null || c.nombre().isBlank() ? "Cita" : c.nombre();
        return new CalendarioDeResponsable.Evento(c.id(), a.nombre() + " · " + quien, null, c.inicio(), c.fin(), a.zona(),
                a.enlaceVideollamada());
    }

    public void crear(Agenda agenda, Cita cita) {
        despuesDelCommit(() -> crearAhora(agenda, cita));
    }

    private void crearAhora(Agenda agenda, Cita cita) {
        refresco(agenda).ifPresent(r -> {
            try {
                String id = calendario.crearEvento(r, agenda.googleCalendarioId(), evento(agenda, cita));
                repositorio.guardarGoogleEvento(cita.id(), id);
            } catch (RuntimeException e) {
                log.warn("agenda.google.crear_fallo cita={} causa={}", cita.id(), e.getMessage());
            }
        });
    }

    public void borrar(Agenda agenda, Cita cita) {
        if (cita.googleEventoId() == null) return;
        despuesDelCommit(() -> borrarAhora(agenda, cita));
    }

    private void borrarAhora(Agenda agenda, Cita cita) {
        refresco(agenda).ifPresent(r -> {
            try {
                calendario.borrarEvento(r, agenda.googleCalendarioId(), cita.googleEventoId());
            } catch (RuntimeException e) {
                log.warn("agenda.google.borrar_fallo cita={} causa={}", cita.id(), e.getMessage());
            }
        });
    }
}
