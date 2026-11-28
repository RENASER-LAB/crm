package com.renaser.crm.renaser_crm.coach.aplicacion;

import com.renaser.crm.renaser_crm.coach.dominio.Cambio;
import com.renaser.crm.renaser_crm.coach.dominio.TipoDeCambio;
import java.util.UUID;

/**
 * Aplica y deshace un tipo de cambio (spec 043, FR-21 y FR-25). Una estrategia por tipo: agregar un tipo es agregar una clase, sin tocar las demás.
 * Aplicar crea siempre una versión nueva y revertir restaura la previa como otra versión nueva: nada se borra.
 */
interface AplicadorDeCambio {

    /**
     * @param objetivo el documento creado, si el cambio creó uno (nulo si no cambia el objetivo)
     * @param versionPrevia a lo que se vuelve al revertir (nulo si no había nada antes)
     */
    record Aplicado(Integer versionCreada, Integer versionPrevia, String objetivo) {
    }

    TipoDeCambio tipo();

    /** @throws com.renaser.crm.renaser_crm.shared.RechazoConCodigoException 409 si la versión base ya no es la vigente: no se aplica nada */
    Aplicado aplicar(UUID marcaId, Cambio cambio, String actor);

    /** La versión vigente de lo que el cambio tocó: revertir solo se permite si sigue siendo la que el cambio creó (nadie editó después). */
    java.util.Optional<Integer> versionVigente(UUID marcaId, Cambio cambio);

    void revertir(UUID marcaId, Cambio cambio, String actor);
}
