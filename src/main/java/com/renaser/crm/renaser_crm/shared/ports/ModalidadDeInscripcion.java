package com.renaser.crm.renaser_crm.shared.ports;

import java.util.UUID;

/**
 * ¿La campaña por la que se inscribió la persona es solo virtual? ({@code campanas} lo implementa; spec 047). En una campaña
 * VIRTUAL no hay puerta: no se programa ni se envía la entrada con QR. PRESENCIAL y MIXTA la conservan.
 *
 * <p>La campaña es la de su atribución. Sin atribución, solo se dice «virtual» si todas las campañas vigentes del evento lo
 * son (como {@code CobroDeCampanas}: sin saber de cuál viene, no se le quita nada a quien venía por la presencial).
 */
public interface ModalidadDeInscripcion {

    boolean esVirtual(UUID asistenteId, UUID eventoId);

    /** Sin el módulo de campañas (o en tests que no lo cargan): nada es virtual. */
    ModalidadDeInscripcion NINGUNA = (asistenteId, eventoId) -> false;
}
