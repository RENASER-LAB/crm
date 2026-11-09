package com.renaser.crm.renaser_crm.ticketing.web;

import java.time.Instant;

/**
 * Entrada de {@code /api/checkin/scan} y {@code /api/checkin/scan/lote}.
 *
 * <p><b>Sin anotaciones de validación a propósito.</b> El contrato congela que estos dos endpoints
 * responden <b>siempre 200</b> con el resultado en el cuerpo: un {@code @NotBlank} sobre el token
 * convertiría una entrada corrupta de la cola offline en un {@code 400}, y para el escáner de P3 un
 * código distinto de 200 significa "no hablé con el servidor" ⇒ reintentaría para siempre. Un token
 * vacío o basura es {@code INVALIDO}, no un error de transporte.
 */
public record ScanRequest(String token, String dispositivoId, Instant escaneadoEn) {
}
