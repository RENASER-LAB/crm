package com.renaser.crm.renaser_crm.attendee;

import com.renaser.crm.renaser_crm.shared.ports.EventoInfoSource;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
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
                evento.getDireccion(), enlaceDeMapa(evento),
                infos.findByEventoIdOrderByOrdenAsc(eventoId).stream()
                        .map(i -> new Nota(i.getTipo().name(), i.getTexto()))
                        .toList()));
    }

    /**
     * El enlace que cargó el equipo o, si solo dejó la dirección, una búsqueda de Google Maps con
     * ella. Así «¿dónde es?» siempre lleva un enlace para llegar cuando hay dirección.
     *
     * <p>No se arma con las coordenadas: en varias notas del vault son las del centro de Arequipa,
     * puestas para operar, y mandarían a la gente a la plaza de armas.
     */
    static String enlaceDeMapa(Evento evento) {
        if (evento.getMapsUrl() != null && !evento.getMapsUrl().isBlank()) {
            return evento.getMapsUrl();
        }
        if (evento.getDireccion() == null || evento.getDireccion().isBlank()) {
            return null;
        }
        String consulta = evento.getSede() == null || evento.getSede().isBlank()
                ? evento.getDireccion() : evento.getDireccion() + ", " + evento.getSede();
        return "https://www.google.com/maps/search/?api=1&query="
                + URLEncoder.encode(consulta, StandardCharsets.UTF_8);
    }
}
