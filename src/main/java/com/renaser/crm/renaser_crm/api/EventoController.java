package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.api.dto.EventoResumen;
import com.renaser.crm.renaser_crm.api.dto.MetricasResponse;
import com.renaser.crm.renaser_crm.attendee.DiaEventoRepository;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.attendee.EventoRepository;
import java.util.List;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Eventos y su panel de métricas. */
@RestController
@RequestMapping("/api/eventos")
public class EventoController {

    private final EventoRepository eventos;
    private final DiaEventoRepository dias;
    private final MetricasService metricas;

    public EventoController(EventoRepository eventos, DiaEventoRepository dias,
                            MetricasService metricas) {
        this.eventos = eventos;
        this.dias = dias;
        this.metricas = metricas;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<EventoResumen> listar() {
        // Solo los publicados: esta lista es la que ve el público en /pase. Un evento en
        // borrador se gestiona en /api/admin/eventos.
        return eventos.findAllByOrderByCreadoEnDesc().stream()
                .filter(Evento::isPublicado)
                .map(evento -> new EventoResumen(evento.getId(), evento.getSlug(),
                        evento.getNombre(), evento.getSede(), evento.getDireccion(),
                        evento.getMapsUrl(), evento.getLat(), evento.getLng(),
                        dias.findByEventoIdOrderByFechaAsc(evento.getId()).stream()
                                .map(d -> new EventoResumen.Dia(d.getId(), d.getFecha(),
                                        d.getInicio(), d.getFin()))
                                .toList()))
                .toList();
    }

    @GetMapping("/{id}/metricas")
    public MetricasResponse metricas(@PathVariable UUID id) {
        return metricas.de(id);
    }
}
