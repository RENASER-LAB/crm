package com.renaser.crm.renaser_crm.shared.events;

import java.util.List;
import java.util.UUID;

/**
 * Publica {@code conversationclient} · Escucha P1 {@code scheduling}. La persona sumó o quitó días de su
 * inscripción por chat ({@code ELEGIR_DIAS}). {@code confirmado}: ya pagó o confirmó, así que lo agregado
 * necesita su agenda; lo quitado deja de recordarse.
 */
public record DiasDeAsistenteCambiados(UUID asistenteId, boolean confirmado, List<UUID> agregados,
                                       List<UUID> quitados) {

    public DiasDeAsistenteCambiados {
        agregados = agregados == null ? List.of() : List.copyOf(agregados);
        quitados = quitados == null ? List.of() : List.copyOf(quitados);
    }
}
