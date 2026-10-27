package com.renaser.crm.renaser_crm.shared.ports;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Cuántos cupos tiene una campaña y cuánto dura su reserva ({@code campanas} lo implementa; {@code cupos} lo lee), para
 * que el módulo de cupos no toque las tablas de campañas (specs/023).
 */
public interface PoliticaDeCupos {

    Optional<Politica> de(UUID campanaId);

    /** Las campañas vigentes (no archivadas) del evento, en el orden en que se crearon. */
    List<Politica> delEvento(UUID eventoId);

    /**
     * @param cupos       {@code null} = sin límite (todo igual que antes de la spec 023)
     * @param minutosLink cuánto dura la reserva de quien paga con Yape o tarjeta; {@code null} = el valor por defecto
     * @param minutosCip  cuánto dura la de quien paga con código CIP; {@code null} = el valor por defecto
     */
    record Politica(UUID campanaId, UUID eventoId, String nombre, Integer cupos, Integer minutosLink,
                    Integer minutosCip) {
    }
}
