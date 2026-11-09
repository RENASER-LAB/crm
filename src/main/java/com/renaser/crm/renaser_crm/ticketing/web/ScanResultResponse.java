package com.renaser.crm.renaser_crm.ticketing.web;

import com.renaser.crm.renaser_crm.shared.dto.ResultadoScan;
import java.time.Instant;
import java.util.UUID;

/** {@code ScanResult} del OpenAPI. El HTTP es siempre 200; esto es lo que decide la puerta. */
public record ScanResultResponse(String token, ResultadoScan resultado, String nombre,
                                 UUID diaEventoId, Instant primerEscaneo) {
}
