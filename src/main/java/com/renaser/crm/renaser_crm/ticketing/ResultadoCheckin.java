package com.renaser.crm.renaser_crm.ticketing;

import com.renaser.crm.renaser_crm.shared.dto.ResultadoScan;
import java.time.Instant;
import java.util.UUID;

/**
 * Lo que ve el staff en la puerta.
 *
 * @param primerEscaneo solo en {@code YA_ESCANEADO}: cuándo entró la primera vez
 */
public record ResultadoCheckin(ResultadoScan resultado, String nombre, UUID diaEventoId,
                               Instant primerEscaneo) {

    public static ResultadoCheckin invalido() {
        return new ResultadoCheckin(ResultadoScan.INVALIDO, null, null, null);
    }
}
