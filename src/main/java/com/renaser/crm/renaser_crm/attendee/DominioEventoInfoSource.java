package com.renaser.crm.renaser_crm.attendee;

import com.renaser.crm.renaser_crm.shared.ports.EventoInfoSource;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import com.renaser.crm.renaser_crm.shared.ports.Lugar;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DominioEventoInfoSource implements EventoInfoSource {

    private final EventoRepository eventos;
    private final EventoInfoRepository infos;
    private final CoordenadasDeMaps coordenadas;
    private final DiaEventoRepository dias;
    private final Clock reloj;

    public DominioEventoInfoSource(EventoRepository eventos, EventoInfoRepository infos,
                                   CoordenadasDeMaps coordenadas, DiaEventoRepository dias, Clock reloj) {
        this.eventos = eventos;
        this.infos = infos;
        this.coordenadas = coordenadas;
        this.dias = dias;
        this.reloj = reloj;
    }

    /**
     * Sin un día concreto: el lugar del evento o, si el evento es solo un nombre, el del próximo
     * día con sede propia ({@link LugarDeDia#principal}).
     */
    @Override
    @Transactional(readOnly = true)
    public Optional<InfoEvento> de(UUID eventoId) {
        return eventos.findById(eventoId).map(evento -> {
            Instant ahora = reloj.instant();
            List<DiaEvento> pendientes = dias.findByEventoIdOrderByFechaAsc(eventoId).stream()
                    .filter(d -> d.finEn(evento.getZona()).isAfter(ahora))
                    .toList();
            Lugar lugar = LugarDeDia.principal(evento, pendientes);
            boolean delEvento = lugar.equals(LugarDeDia.delEvento(evento));
            Optional<CoordenadasDeMaps.Coordenadas> punto = punto(lugar, !delEvento || evento.isConfigEnCrm());
            return new InfoEvento(evento.getDescripcion(), lugar.direccion(), enlaceDeMapa(lugar),
                    infos.findByEventoIdOrderByOrdenAsc(eventoId).stream()
                            .map(i -> new Nota(i.getTipo().name(), i.getTexto()))
                            .toList(),
                    punto.map(CoordenadasDeMaps.Coordenadas::lat).orElse(null),
                    punto.map(CoordenadasDeMaps.Coordenadas::lng).orElse(null));
        });
    }

    /**
     * Dónde poner el pin. Primero el enlace de Maps que cargó el equipo, que es el lugar de verdad;
     * después las coordenadas escritas en el CRM. Las de un evento que aún se configura por el vault
     * no: en varias notas son las del centro de Arequipa y mandarían a la gente a la plaza de armas.
     */
    private Optional<CoordenadasDeMaps.Coordenadas> punto(Lugar lugar, boolean coordenadasDelCrm) {
        Optional<CoordenadasDeMaps.Coordenadas> delEnlace = coordenadas.de(lugar.mapsUrl());
        if (delEnlace.isPresent()) {
            return delEnlace;
        }
        if (coordenadasDelCrm && lugar.tieneCoordenadas()) {
            return Optional.of(new CoordenadasDeMaps.Coordenadas(lugar.lat(), lugar.lng()));
        }
        return Optional.empty();
    }

    static String enlaceDeMapa(Evento evento) {
        return enlaceDeMapa(LugarDeDia.delEvento(evento));
    }

    /**
     * El enlace que cargó el equipo o, si solo dejó la dirección, una búsqueda de Google Maps con
     * ella. Así «¿dónde es?» siempre lleva un enlace para llegar cuando hay dirección.
     *
     * <p>No se arma con las coordenadas: en varias notas del vault son las del centro de Arequipa,
     * puestas para operar, y mandarían a la gente a la plaza de armas.
     */
    static String enlaceDeMapa(Lugar lugar) {
        if (lugar.mapsUrl() != null && !lugar.mapsUrl().isBlank()) {
            return lugar.mapsUrl();
        }
        if (lugar.direccion() == null || lugar.direccion().isBlank()) {
            return null;
        }
        String consulta = lugar.sede() == null || lugar.sede().isBlank()
                ? lugar.direccion() : lugar.direccion() + ", " + lugar.sede();
        return "https://www.google.com/maps/search/?api=1&query="
                + URLEncoder.encode(consulta, StandardCharsets.UTF_8);
    }
}
