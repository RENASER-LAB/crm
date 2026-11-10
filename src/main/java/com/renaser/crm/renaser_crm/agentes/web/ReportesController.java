package com.renaser.crm.renaser_crm.agentes.web;

import com.renaser.crm.renaser_crm.agentes.aplicacion.ConsultarReportes;
import com.renaser.crm.renaser_crm.agentes.aplicacion.GenerarReporte;
import com.renaser.crm.renaser_crm.agentes.aplicacion.RegistrarDecision;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Reportes con IA para la consola (spec 028). Sin IA en la ruta: pedir un reporte solo deja la tarea en la cola y responde
 * {@code 202}; un trabajo en segundo plano la procesa y la consola la refresca hasta que cambie de estado.
 *
 * <p>Bajo {@code /api/admin} a propósito, como {@code KpisController}: esa ruta ya va en el {@code basic_auth} de Caddy y una
 * ruta nueva fuera de ahí quedaría abierta. Se enciende con {@code RENASER_GESTION_EVENTOS} y con
 * {@code renaser.agentes.habilitado}.
 */
@RestController
@RequestMapping("/api/admin/agentes/reportes")
@ConditionalOnProperty(name = {"renaser.gestion-eventos", "renaser.agentes.habilitado"}, havingValue = "true")
public class ReportesController {

    private static final String ACTOR = "CONSOLA";

    private final GenerarReporte generar;
    private final ConsultarReportes consultar;
    private final RegistrarDecision decisiones;

    public ReportesController(GenerarReporte generar, ConsultarReportes consultar, RegistrarDecision decisiones) {
        this.generar = generar;
        this.consultar = consultar;
        this.decisiones = decisiones;
    }

    /**
     * @param eventoId el reporte de un evento (spec 028); exactamente uno de {@code eventoId} y {@code marcaId}
     * @param marcaId  el reporte de una marca con propuestas (spec 032)
     * @param semana   el lunes de la semana (lunes a domingo, hora de Lima)
     */
    public record PedirReporteRequest(UUID eventoId, UUID marcaId, @NotNull LocalDate semana) {
    }

    public record DecisionRequest(@NotBlank String accion) {
    }

    /** Pedir dos veces el mismo evento y semana devuelve la misma tarea. */
    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ReporteResponse pedir(@Valid @RequestBody PedirReporteRequest pedido) {
        if ((pedido.eventoId() == null) == (pedido.marcaId() == null)) {
            throw new IllegalArgumentException("Manda exactamente uno: eventoId o marcaId.");
        }
        return ReporteResponse.de(pedido.marcaId() != null
                ? generar.pedirDeMarca(pedido.marcaId(), pedido.semana(), ACTOR)
                : generar.pedir(pedido.eventoId(), pedido.semana(), ACTOR));
    }

    /** Los reportes del evento o de la marca, de la semana más reciente a la más antigua. */
    @GetMapping
    public List<ReporteResponse> listar(@RequestParam(required = false) UUID eventoId,
                                        @RequestParam(required = false) UUID marcaId) {
        if ((eventoId == null) == (marcaId == null)) {
            throw new IllegalArgumentException("Manda exactamente uno: eventoId o marcaId.");
        }
        var reportes = marcaId != null ? consultar.delaMarca(marcaId) : consultar.delEvento(eventoId);
        return reportes.stream().map(ReporteResponse::de).toList();
    }

    @GetMapping("/{id}")
    public ReporteResponse detalle(@PathVariable UUID id) {
        return ReporteResponse.de(consultar.detalle(id));
    }

    /** Una propuesta nueva dentro de la misma tarea. */
    @PostMapping("/{id}/regenerar")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ReporteResponse regenerar(@PathVariable UUID id) {
        return ReporteResponse.de(generar.regenerar(id, ACTOR));
    }

    /** {@code APROBADA} o {@code DESCARTADA}. Un texto bloqueado por el Validador solo se puede descartar. */
    @PostMapping("/{id}/decision")
    public ReporteResponse decidir(@PathVariable UUID id, @Valid @RequestBody DecisionRequest decision) {
        return ReporteResponse.de(decisiones.registrar(id, decision.accion(), ACTOR));
    }
}
