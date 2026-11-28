package com.renaser.crm.renaser_crm.shared.ports;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Lo que el panel A/B de una marca muestra de cada experimento (spec 043, C-03). Lo implementa {@code experimentos}; el coach lo lee para citar
 * los resultados en el informe y para saber qué experimento tiene una ganadora que adoptar.
 */
public interface ExperimentosDeLaMarca {

    /**
     * @param ganadora   0 (A), 1 (B) o nulo si todavía no hay
     * @param veredicto  {@code FALTAN_ENVIOS}, {@code SIN_DIFERENCIA}, {@code GANADORA_A} o {@code GANADORA_B}
     * @param faltan     cuántos medidos le faltan a la variante más corta para llegar al mínimo
     */
    record Resumen(UUID id, UUID marcaId, UUID campanaId, String clave, String flujo, String paso, String varianteA, String varianteB,
                   String estado, Integer ganadora, String veredicto, int faltan, int enviosA, int enviosB, int medidosA, int medidosB,
                   int avanzaronA, int avanzaronB) {
    }

    List<Resumen> deLaMarca(UUID marcaId);

    /** Los de todas las marcas. */
    List<Resumen> todos();

    Optional<Resumen> experimento(UUID id);
}
