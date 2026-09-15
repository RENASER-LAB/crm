package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.api.dto.MetricasResponse;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.DiaEventoRepository;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.EventoRepository;
import com.renaser.crm.renaser_crm.attendee.InscripcionDiaRepository;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.ticketing.EscaneoRepository;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Panel del evento.
 *
 * <p>Criterio: {@code confirmados} cuenta a quien llegó a {@code CONFIRMADO} y sigue en la línea
 * buena ({@code CONFIRMADO}, {@code ASISTIO}, {@code RESPONDIO}); {@code NO_SHOW} se cuenta aparte
 * para no inflar la conversión.
 */
@Service
public class MetricasService {

    private static final List<Estado> CONFIRMADOS =
            List.of(Estado.CONFIRMADO, Estado.ASISTIO, Estado.RESPONDIO);

    private final EventoRepository eventos;
    private final DiaEventoRepository dias;
    private final AsistenteRepository asistentes;
    private final InscripcionDiaRepository inscripciones;
    private final EscaneoRepository escaneos;

    public MetricasService(EventoRepository eventos, DiaEventoRepository dias,
                           AsistenteRepository asistentes, InscripcionDiaRepository inscripciones,
                           EscaneoRepository escaneos) {
        this.eventos = eventos;
        this.dias = dias;
        this.asistentes = asistentes;
        this.inscripciones = inscripciones;
        this.escaneos = escaneos;
    }

    @Transactional(readOnly = true)
    public MetricasResponse de(UUID eventoId) {
        if (!eventos.existsById(eventoId)) {
            throw new RecursoNoEncontradoException("No existe el evento " + eventoId);
        }
        List<DiaEvento> diasEvento = dias.findByEventoIdOrderByFechaAsc(eventoId);
        List<UUID> idsDias = diasEvento.stream().map(DiaEvento::getId).toList();

        long escaneados = idsDias.isEmpty() ? 0 : escaneos.contarAsistentesDistintos(idsDias);

        List<MetricasResponse.PorDia> porDia = diasEvento.stream()
                .map(d -> new MetricasResponse.PorDia(d.getId(), d.getFecha(),
                        inscripciones.countByDiaEventoId(d.getId()),
                        escaneos.countByDiaEventoId(d.getId())))
                .toList();

        return new MetricasResponse(
                asistentes.countByEventoId(eventoId),
                asistentes.countByEventoIdAndEstadoIn(eventoId, CONFIRMADOS),
                escaneados,
                asistentes.countByEventoIdAndEstado(eventoId, Estado.NO_SHOW),
                asistentes.countByEventoIdAndEstado(eventoId, Estado.RESPONDIO),
                porDia);
    }
}
