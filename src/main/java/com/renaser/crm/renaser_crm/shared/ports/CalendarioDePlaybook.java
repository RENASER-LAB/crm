package com.renaser.crm.renaser_crm.shared.ports;

import java.util.UUID;

/**
 * El calendario de publicaciones de grupo que trae un playbook (spec 044, G1, FR-05). Lo implementa {@code grupos}; lo usa {@code campanas}
 * al crear una campaña desde un modelo. Copia con fechas reales a partir de la fecha del evento y no programa nada: el publicador
 * de la campaña nace apagado.
 */
public interface CalendarioDePlaybook {

    /** @return cuántas publicaciones copió; cero si el modelo no trae calendario o la campaña ya lo tenía (repetirlo no duplica) */
    int copiar(UUID campanaModeloId, UUID campanaId);
}
