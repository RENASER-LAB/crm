package com.renaser.crm.renaser_crm.intake;

import com.renaser.crm.renaser_crm.shared.dto.Estado;
import java.util.List;
import java.util.UUID;

/**
 * @param creado true ⇒ {@code 201}; false ⇒ ya existía, {@code 200} (idempotente por
 *               teléfono + evento)
 */
public record ResultadoIntake(UUID asistenteId, Estado estado, List<UUID> diasInscritos,
                              boolean creado) {

    public ResultadoIntake {
        diasInscritos = diasInscritos == null ? List.of() : List.copyOf(diasInscritos);
    }
}
