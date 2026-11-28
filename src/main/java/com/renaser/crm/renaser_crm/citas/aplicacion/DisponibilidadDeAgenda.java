package com.renaser.crm.renaser_crm.citas.aplicacion;

import com.renaser.crm.renaser_crm.citas.dominio.Agenda;
import com.renaser.crm.renaser_crm.citas.dominio.GrillaDeHorarios;
import com.renaser.crm.renaser_crm.citas.dominio.GrillaDeHorarios.Intervalo;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.NavigableSet;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Los horarios libres de una agenda (spec 040, FR-16 y FR-17): la grilla semanal menos bloqueos, citas agendadas y, con Google conectado, lo
 * ocupado del calendario del responsable. Sin tramos devuelve una lista vacía, no un error.
 */
@Service
public class DisponibilidadDeAgenda {

    public static final int TAMANO_PAGINA = 20;

    /** Un horario libre: el inicio y el fin en UTC (la hora local la arma quien lo muestra con la zona de la agenda). */
    public record Horario(Instant inicio, Instant fin) {
    }

    public record Pagina(List<Horario> items, int pagina, long total, boolean hayMas) {
    }

    private final RepositorioDeCitas repositorio;
    private final GoogleDeAgenda google;
    private final Clock reloj;

    public DisponibilidadDeAgenda(RepositorioDeCitas repositorio, GoogleDeAgenda google, Clock reloj) {
        this.repositorio = repositorio;
        this.google = google;
        this.reloj = reloj;
    }

    /** Todos los libres de la agenda desde ahora, ordenados. */
    @Transactional(readOnly = true)
    public NavigableSet<Instant> libres(Agenda a) {
        Instant ahora = reloj.instant();
        List<Intervalo> ocupados = new ArrayList<>();
        repositorio.agendadasDesde(a.id(), ahora).forEach(c -> ocupados.add(new Intervalo(c.inicio(), c.fin())));
        ocupados.addAll(google.ocupados(a, ahora, ahora.plus(Duration.ofDays(a.diasAdelante() + 1L))));
        return GrillaDeHorarios.libres(a.zonaId(), a.duracionMin(), a.anticipacionHoras(), a.diasAdelante(), repositorio.tramos(a.id()),
                repositorio.bloqueos(a.id()).stream().map(b -> new Intervalo(b.desde(), b.hasta())).toList(), ocupados, ahora);
    }

    @Transactional(readOnly = true)
    public Pagina pagina(UUID agendaId, Instant desde, Instant hasta, int pagina) {
        Agenda a = repositorio.agenda(agendaId).orElseThrow(() -> new RecursoNoEncontradoException("No existe esa agenda."));
        List<Instant> todos = libres(a).stream().filter(i -> (desde == null || !i.isBefore(desde)) && (hasta == null || i.isBefore(hasta))).toList();
        int p = Math.max(pagina, 0);
        int d = Math.min(p * TAMANO_PAGINA, todos.size());
        int f = Math.min(d + TAMANO_PAGINA, todos.size());
        Duration duracion = Duration.ofMinutes(a.duracionMin());
        return new Pagina(todos.subList(d, f).stream().map(i -> new Horario(i, i.plus(duracion))).toList(), p, todos.size(), f < todos.size());
    }

    /** Los siguientes {@code limite} horarios libres después del cursor (epoch en segundos), para el bot. */
    @Transactional(readOnly = true)
    public List<Horario> siguientes(Agenda a, Long despuesEpoch, int limite) {
        Duration duracion = Duration.ofMinutes(a.duracionMin());
        return libres(a).stream().filter(i -> despuesEpoch == null || i.getEpochSecond() > despuesEpoch).limit(limite)
                .map(i -> new Horario(i, i.plus(duracion))).toList();
    }
}
