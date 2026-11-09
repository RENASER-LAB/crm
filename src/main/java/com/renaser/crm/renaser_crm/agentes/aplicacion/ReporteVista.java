package com.renaser.crm.renaser_crm.agentes.aplicacion;

import com.renaser.crm.renaser_crm.agentes.dominio.EstadoTarea;
import com.renaser.crm.renaser_crm.agentes.dominio.Regla;
import com.renaser.crm.renaser_crm.agentes.dominio.ResultadoValidacion;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Una tarea con su última propuesta, su validación y su decisión: lo que la consola muestra.
 *
 * @param alcanceNombre el nombre del evento (o del alcance) tal como está hoy
 * @param propuesta     la última; nulo si la tarea todavía no produjo ninguna
 */
public record ReporteVista(UUID id, String alcanceTipo, UUID alcanceId, String alcanceNombre, LocalDate desde,
                           LocalDate hasta, EstadoTarea estado, String motivo, int intentos, Instant creadaEn,
                           Instant actualizadaEn, PropuestaVista propuesta) {

    public record PropuestaVista(UUID id, UUID tareaId, String texto, String proveedor, String modelo, String esfuerzo,
                                 Integer tokensEntrada, Integer tokensSalida, BigDecimal costoUsd, Instant creadaEn,
                                 ValidacionVista validacion, DecisionVista decision) {
    }

    /** @param detalle qué se encontró, sin datos personales */
    public record ValidacionVista(ResultadoValidacion resultado, Regla regla, String detalle) {
    }

    public record DecisionVista(String quien, String accion, Instant decididaEn) {
    }
}
