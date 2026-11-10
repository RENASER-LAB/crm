package com.renaser.crm.renaser_crm.agentes.aplicacion;

import com.renaser.crm.renaser_crm.agentes.dominio.EstadoDePropuesta;
import com.renaser.crm.renaser_crm.agentes.dominio.ResultadoValidacion;
import com.renaser.crm.renaser_crm.agentes.dominio.Veredicto;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Una propuesta de mejora tal como la ve la bandeja (spec 032).
 *
 * @param tipo       texto crudo: si la IA inventó uno, la propuesta está BLOQUEADA y aquí se ve cuál fue
 * @param datoCifra  nulo si la IA no dio dato (bloqueada)
 */
public record PropuestaDeMejoraVista(UUID id, UUID tareaId, UUID propuestaId, UUID marcaId, String marca,
                                     LocalDate semanaDesde, LocalDate semanaHasta, String tipo, String cambio,
                                     String datoCifra, BigDecimal datoValor, String cifraObjetivo,
                                     String resultadoEsperado, boolean pocaEvidencia, ResultadoValidacion validacion,
                                     String regla, String detalle, EstadoDePropuesta estado, String responsable,
                                     LocalDate fechaLimite, String decididaPor, Instant decididaEn, Instant hechaEn,
                                     BigDecimal lineaBaseValor, LocalDate lineaBaseDesde, LocalDate lineaBaseHasta,
                                     List<ResultadoVista> resultados, Instant creadaEn) {

    public record ResultadoVista(int plazoDias, LocalDate medidoEl, Veredicto veredicto, BigDecimal mejoraPct,
                                 BigDecimal valorAntes, BigDecimal valorDespues) {
    }
}
