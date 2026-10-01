package com.renaser.crm.renaser_crm.campanas.aplicacion;

import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.DiaEventoRepository;
import com.renaser.crm.renaser_crm.attendee.LugarDeDia;
import com.renaser.crm.renaser_crm.shared.ports.Lugar;
import java.util.List;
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
        List<DiaEvento> suyos = dias.findByEventoIdOrderByFechaAsc(eventoId);
        // Un evento que es solo un nombre se revisa contra la sede de su primer día con lugar.
        Lugar lugar = LugarDeDia.principal(e, suyos);
        return new DatosEvento(e.getId(), e.getSlug(), e.getNombre(), lugar.sede(), lugar.direccion(), e.getZona(),
                suyos.stream()
                        .map(d -> {
                            Lugar delDia = LugarDeDia.de(d, e);
                            return new DatosEvento.Dia(d.getId(), d.getFecha(), d.getInicio(), d.getFin(),
                                    delDia.sede(), delDia.direccion());
                        })
                        .toList());
    }

    @Transactional(readOnly = true)
    public Evento evento(UUID eventoId) {
        return eventos.findById(eventoId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el evento " + eventoId));
    }
}
