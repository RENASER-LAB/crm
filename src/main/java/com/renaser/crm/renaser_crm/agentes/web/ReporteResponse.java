package com.renaser.crm.renaser_crm.agentes.web;

import com.renaser.crm.renaser_crm.agentes.aplicacion.ReporteVista;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Un reporte para la consola: la tarea y, si ya hay, su última propuesta con la regla del Validador dicha para personas.
 * Ver {@code contracts/openapi-crm.yaml}.
 */
public record ReporteResponse(UUID id, String alcanceTipo, UUID alcanceId, String alcanceNombre, LocalDate desde,
                              LocalDate hasta, String estado, String motivo, int intentos, Instant creadaEn,
                              Instant actualizadaEn, Propuesta propuesta) {

    public record Propuesta(UUID id, String texto, String proveedor, String modelo, String esfuerzo,
                            Integer tokensEntrada, Integer tokensSalida, BigDecimal costoUsd, Instant creadaEn,
                            Validacion validacion, Decision decision) {
    }

    /** @param regla {@code OK} o el código de la regla; {@code reglaTexto} es lo que se le enseña a la persona */
    public record Validacion(String resultado, String regla, String reglaTexto, String detalle) {
    }

    public record Decision(String quien, String accion, Instant decididaEn) {
    }

    static ReporteResponse de(ReporteVista v) {
        var p = v.propuesta();
        Propuesta propuesta = p == null ? null : new Propuesta(p.id(), p.texto(), p.proveedor(), p.modelo(), p.esfuerzo(),
                p.tokensEntrada(), p.tokensSalida(), p.costoUsd(), p.creadaEn(),
                p.validacion() == null ? null : new Validacion(p.validacion().resultado().name(),
                        p.validacion().regla().name(), p.validacion().regla().descripcion(), p.validacion().detalle()),
                p.decision() == null ? null : new Decision(p.decision().quien(), p.decision().accion(),
                        p.decision().decididaEn()));
        return new ReporteResponse(v.id(), v.alcanceTipo(), v.alcanceId(), v.alcanceNombre(), v.desde(), v.hasta(),
                v.estado().name(), v.motivo(), v.intentos(), v.creadaEn(), v.actualizadaEn(), propuesta);
    }
}
