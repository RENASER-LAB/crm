package com.renaser.crm.renaser_crm.shared.ports;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Lo que el equipo cargó en el CRM para que el bot cuente de un evento.
 *
 * <p>Implementa <b>P2</b> ({@code attendee}). Consume <b>P1</b> ({@code agentclient}) al armar el
 * contexto del agente: el agente no consulta la base, se lo lleva Spring.
 */
public interface EventoInfoSource {

    Optional<InfoEvento> de(UUID eventoId);

    /**
     * @param notas en el orden en que el equipo las dejó
     * @param lat   del lugar, para mandar el pin de ubicación; {@code null} si no se conocen
     * @param lng   ídem
     */
    record InfoEvento(String descripcion, String direccion, String mapsUrl, List<Nota> notas,
                      Double lat, Double lng) {

        public InfoEvento {
            notas = notas == null ? List.of() : List.copyOf(notas);
        }

        public InfoEvento(String descripcion, String direccion, String mapsUrl, List<Nota> notas) {
            this(descripcion, direccion, mapsUrl, notas, null, null);
        }

        public boolean tieneCoordenadas() {
            return lat != null && lng != null;
        }
    }

    /** @param tipo {@code UBICACION} o {@code HORARIO}: la consulta a la que responde */
    record Nota(String tipo, String texto) {
    }
}
