package com.renaser.crm.renaser_crm.shared.ports;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Qué bienvenida le toca a una persona al confirmarse (specs/019; {@code campanas} lo implementa, {@code scheduling} lo
 * usa): la de la campaña de donde vino o, si no tiene, la de su evento. Vacío = ninguna, todo sigue como antes.
 */
public interface BienvenidaDe {

    Optional<Plan> para(UUID asistenteId, UUID eventoId);

    /** Lo que la agenda necesita para enviar, sin conocer campañas. {@code antesDeLaEntrada}: lo eligió el equipo. */
    record Plan(boolean antesDeLaEntrada, List<Paso> pasos) {
    }

    /**
     * @param tipo              {@code TEXTO}, {@code IMAGEN}, {@code VIDEO} o {@code DOCUMENTO}
     * @param archivoClave      dónde está el archivo en el almacén; {@code null} en un texto
     * @param plantillaRespaldo para la ventana de 24 h cerrada; {@code null} = ese paso no sale fuera de la ventana
     */
    record Paso(int posicion, String tipo, String texto, String archivoClave, String archivoNombre, String archivoMime,
                String plantillaRespaldo) {
    }

    BienvenidaDe NINGUNA = (asistente, evento) -> Optional.empty();
}
