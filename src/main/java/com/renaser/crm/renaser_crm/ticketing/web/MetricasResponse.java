package com.renaser.crm.renaser_crm.ticketing.web;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** {@code Metricas} del OpenAPI. */
public record MetricasResponse(long registrados, long confirmados, long escaneados, long noShow,
                               long respondieron, List<PorDia> porDia) {

    public record PorDia(UUID diaEventoId, LocalDate fecha, long inscritos, long escaneados) {
    }
}
