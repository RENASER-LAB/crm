package com.renaser.crm.renaser_crm.attendee;

import com.renaser.crm.renaser_crm.shared.ports.ProximosEventosSource;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * «📅 Próximos eventos» del bot, leído del dominio. Solo lectura y a propósito pequeño: el bot
 * ofrece los eventos, no los gestiona.
 *
 * <p>Un día cuenta como pendiente hasta su hora de fin en la zona del evento, no hasta la
 * medianoche: a las 19:00 de un evento que acabó a las 18:00 ya no se le ofrece a nadie.
 */
@Service
public class DominioProximosEventosSource implements ProximosEventosSource {

    private final EventoRepository eventos;
    private final DiaEventoRepository dias;
    private final Clock reloj;

    public DominioProximosEventosSource(EventoRepository eventos, DiaEventoRepository dias, Clock reloj) {
        this.eventos = eventos;
        this.dias = dias;
        this.reloj = reloj;
    }

    @Override
    @Transactional(readOnly = true)
    public List<EventoProximo> proximos(int maximo) {
        Instant ahora = reloj.instant();
        // Un día de margen hacia atrás: la fecha se compara en la zona de cada evento.
        LocalDate desde = LocalDate.now(reloj).minusDays(1);
        Map<UUID, List<DiaEvento>> porEvento = new LinkedHashMap<>();
        for (DiaEvento dia : dias.findByFechaGreaterThanEqualOrderByFechaAscInicioAsc(desde)) {
            porEvento.computeIfAbsent(dia.getEventoId(), id -> new java.util.ArrayList<>()).add(dia);
        }
        return porEvento.keySet().stream()
                .map(eventos::findById)
                .flatMap(Optional::stream)
                .filter(Evento::isPublicado)
                .map(e -> aProximo(e, dias.findByEventoIdOrderByFechaAsc(e.getId()), ahora))
                .filter(e -> !e.yaPaso())
                .sorted(Comparator.comparing((EventoProximo e) -> e.primerDia().orElseThrow().fecha())
                        .thenComparing(e -> e.primerDia().orElseThrow().inicio()))
                .limit(Math.max(0, maximo))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<EventoProximo> de(UUID eventoId) {
        if (eventoId == null) {
            return Optional.empty();
        }
        return eventos.findById(eventoId)
                .map(e -> aProximo(e, dias.findByEventoIdOrderByFechaAsc(eventoId), reloj.instant()));
    }

    private static EventoProximo aProximo(Evento evento, List<DiaEvento> todos, Instant ahora) {
        List<DiaEvento> porVenir = todos.stream()
                .filter(d -> d.finEn(evento.getZona()).isAfter(ahora))
                .sorted(Comparator.comparing(DiaEvento::getFecha).thenComparing(DiaEvento::getInicio))
                .toList();
        List<Dia> pendientes = porVenir.stream()
                .map(d -> new Dia(d.getFecha(), d.getInicio(), d.getFin()))
                .toList();
        // Sin día concreto: la sede del evento o, si es solo un nombre, la del próximo día con la suya.
        String sede = LugarDeDia.principal(evento, porVenir).sede();
        LocalDate ultimo = todos.stream().map(DiaEvento::getFecha).max(Comparator.naturalOrder()).orElse(null);
        return new EventoProximo(evento.getId(), evento.getSlug(), evento.getNombre(), sede,
                evento.isInscripcionWhatsapp(), pendientes, ultimo, evento.isRespuestaIa());
    }
}
