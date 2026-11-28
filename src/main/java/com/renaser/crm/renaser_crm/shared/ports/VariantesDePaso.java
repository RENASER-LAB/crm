package com.renaser.crm.renaser_crm.shared.ports;

import java.util.Optional;
import java.util.UUID;

/**
 * Las redacciones de un paso de texto de la conversación de una campaña (spec 043, C-06): adoptar la ganadora de un A/B es dejar una sola y
 * publicar una versión nueva; deshacerlo es volver a la versión anterior de la conversación. Lo implementa {@code recorridos}.
 */
public interface VariantesDePaso {

    record Aplicada(int versionCreada, int versionPrevia) {
    }

    /** La versión vigente de la conversación de la campaña; vacío si no tiene conversación propia publicada. */
    Optional<Integer> versionVigente(UUID campanaId);

    /**
     * Deja solo la redacción {@code variante} (0 o 1) del paso (índice dentro de los pasos del flujo) y publica.
     *
     * @throws com.renaser.crm.renaser_crm.shared.RechazoConCodigoException 409 si el paso ya no tiene dos redacciones o 404 si no existe
     */
    Aplicada dejarUna(UUID campanaId, String flujo, String paso, int variante, String actor);

    /** Vuelve a la versión {@code version} (mueve el puntero y deja el borrador igual a ella). */
    void volverAVersion(UUID campanaId, int version, String actor);
}
