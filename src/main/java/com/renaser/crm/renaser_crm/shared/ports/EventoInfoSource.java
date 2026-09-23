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

    /** @param notas en el orden en que el equipo las dejó */
    record InfoEvento(String descripcion, String direccion, String mapsUrl, List<Nota> notas) {

        public InfoEvento {
            notas = notas == null ? List.of() : List.copyOf(notas);
        }
    }

    /** @param tipo {@code UBICACION} o {@code HORARIO}: la consulta a la que responde */
    record Nota(String tipo, String texto) {
    }
}
