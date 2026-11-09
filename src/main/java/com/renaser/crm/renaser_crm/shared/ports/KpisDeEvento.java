package com.renaser.crm.renaser_crm.shared.ports;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Las cifras de la pantalla de KPIs de un evento en un período (el embudo y la serie por día). Lo implementa
 * {@code attendee} con {@code KpisService.calcular}: así el reporte con IA y la pantalla de KPIs nunca cuentan distinto.
 */
public interface KpisDeEvento {

    /** @throws com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException si el evento no existe */
    Kpis calcular(UUID eventoId, LocalDate desde, LocalDate hasta);

    /** El embudo del evento (solo cantidades) y un punto por día del período. */
    record Kpis(long interesados, long inscritos, long confirmados, long asistieron, List<Dia> serie) {
        public Kpis {
            serie = List.copyOf(serie);
        }
    }

    record Dia(LocalDate fecha, long inscritos) {
    }
}
