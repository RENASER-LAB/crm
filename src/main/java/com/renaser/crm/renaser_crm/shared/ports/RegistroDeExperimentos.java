package com.renaser.crm.renaser_crm.shared.ports;

import java.time.Instant;
import java.util.UUID;

/**
 * Registrar que a una persona le salió la variante X de un experimento A/B (spec 043, C-02). Lo implementa {@code experimentos}; lo consume el
 * adaptador del bot ({@code conversationclient}). Idempotente: la misma persona en el mismo experimento se guarda una sola vez.
 */
public interface RegistroDeExperimentos {

    record Envio(UUID marcaId, UUID campanaId, String clave, String flujo, String paso, String varianteA, String varianteB,
                 String telefono, int variante, Instant enviadoEn) {
    }

    enum Resultado { REGISTRADO, YA_REGISTRADO }

    /** @throws com.renaser.crm.renaser_crm.shared.RechazoConCodigoException 422 si la variante no es 0 o 1 o falta un dato */
    Resultado registrar(Envio envio);
}
