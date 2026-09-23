package com.renaser.crm.renaser_crm.attendee;

import com.renaser.crm.renaser_crm.shared.ports.EventoInfoSource;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DominioEventoInfoSource implements EventoInfoSource {

    private final EventoRepository eventos;
    private final EventoInfoRepository infos;

    public DominioEventoInfoSource(EventoRepository eventos, EventoInfoRepository infos) {
        this.eventos = eventos;
        this.infos = infos;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<InfoEvento> de(UUID eventoId) {
        return eventos.findById(eventoId).map(evento -> new InfoEvento(evento.getDescripcion(),
                evento.getDireccion(), evento.getMapsUrl(),
                infos.findByEventoIdOrderByOrdenAsc(eventoId).stream()
                        .map(i -> new Nota(i.getTipo().name(), i.getTexto()))
                        .toList()));
    }
}
