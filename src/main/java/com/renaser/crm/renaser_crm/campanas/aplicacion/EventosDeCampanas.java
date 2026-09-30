package com.renaser.crm.renaser_crm.campanas.aplicacion;

import com.renaser.crm.renaser_crm.attendee.DiaEventoRepository;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.attendee.EventoRepository;
import com.renaser.crm.renaser_crm.campanas.revision.DatosEvento;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Lo único que {@code campanas} lee de {@code attendee}: el evento y sus días, tal como están ahora. */
@Component
public class EventosDeCampanas {

    private final EventoRepository eventos;
    private final DiaEventoRepository dias;

    public EventosDeCampanas(EventoRepository eventos, DiaEventoRepository dias) {
        this.eventos = eventos;
        this.dias = dias;
    }

    @Transactional(readOnly = true)
    public DatosEvento datos(UUID eventoId) {
        Evento e = evento(eventoId);
        return new DatosEvento(e.getId(), e.getSlug(), e.getNombre(), e.getSede(), e.getDireccion(), e.getZona(),
                dias.findByEventoIdOrderByFechaAsc(eventoId).stream()
                        .map(d -> new DatosEvento.Dia(d.getId(), d.getFecha(), d.getInicio(), d.getFin()))
                        .toList());
    }

    @Transactional(readOnly = true)
    public Evento evento(UUID eventoId) {
        return eventos.findById(eventoId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el evento " + eventoId));
    }
}
